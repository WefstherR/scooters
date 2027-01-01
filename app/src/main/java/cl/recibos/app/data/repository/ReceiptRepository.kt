package cl.recibos.app.data.repository

import androidx.room.withTransaction
import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.local.CounterEntity
import cl.recibos.app.data.local.SyncDeletedEntity
import cl.recibos.app.data.local.itemEntities
import cl.recibos.app.data.local.paymentEntities
import cl.recibos.app.data.local.toDomain
import cl.recibos.app.data.local.toEntity
import cl.recibos.app.data.local.toEpochMillis
import cl.recibos.app.domain.model.PaymentStatus
import cl.recibos.app.domain.model.Receipt
import cl.recibos.app.domain.model.SellerSnapshot
import cl.recibos.app.domain.util.ReceiptNumber
import cl.recibos.app.domain.util.ReceiptValidator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.LocalDateTime

/** Estado de un comprobante en otro teléfono; sin [receipt] significa que fue borrado. */
data class RemoteReceipt(val number: Int, val issuedAt: Long, val receipt: Receipt?)

data class RemoteMerge(val added: Int, val changed: Boolean, val conflicts: List<Int>)

class ReceiptRepository(
    private val db: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
    private val today: () -> LocalDate = LocalDate::now,
    private val catalog: CatalogRepository = CatalogRepository(db),
    /** Aviso tras emitir, cambiar o borrar un comprobante emitido (para copiarlo a Google Sheets). */
    private val onIssuedChanged: suspend () -> Unit = {},
) {
    private val dao = db.receiptDao()
    private val syncDao = db.syncDao()

    fun observe(filter: ReceiptFilter): Flow<List<Receipt>> {
        val trimmed = filter.query.trim()
        val number = ReceiptNumber.parseQuery(trimmed)?.takeIf { trimmed.any(Char::isDigit) }
        val (from, to) = filter.date.range(today())
        return dao.observeFiltered(
            query = trimmed,
            number = number,
            from = from?.atStartOfDay()?.toEpochMillis(),
            to = to?.atStartOfDay()?.toEpochMillis(),
            method = filter.method?.name,
        ).map { list -> list.map { it.toDomain() } }
    }

    fun observeById(id: Long): Flow<Receipt?> = dao.observeById(id).map { it?.toDomain() }

    suspend fun get(id: Long): Receipt? = dao.getById(id)?.toDomain()

    suspend fun issued(): List<Receipt> = dao.getAll().map { it.toDomain() }.filter { !it.isDraft }

    suspend fun getByNumber(number: Int): Receipt? = dao.getByNumber(number)?.toDomain()

    /** Número que recibirá el próximo comprobante emitido (solo informativo). */
    suspend fun nextNumber(): Int = currentCounter() + 1

    /** Guarda o actualiza un borrador. Devuelve su id. */
    suspend fun saveDraft(receipt: Receipt): Long = db.withTransaction {
        val now = clock()
        if (receipt.id == 0L) {
            val id = dao.insertReceipt(
                receipt.copy(isDraft = true, number = null, createdAt = now, updatedAt = now).toEntity(),
            )
            dao.insertItems(receipt.itemEntities(id))
            dao.insertPayments(receipt.paymentEntities(id))
            id
        } else {
            val existing = dao.getById(receipt.id) ?: error("El borrador ya no existe.")
            check(existing.receipt.isDraft) { "Un comprobante emitido no puede editarse." }
            dao.updateReceipt(
                receipt.copy(
                    isDraft = true,
                    number = null,
                    reservedNumber = existing.receipt.reservedNumber,
                    createdAt = existing.receipt.createdAt,
                    updatedAt = now,
                )
                    .toEntity(),
            )
            dao.deleteItems(receipt.id)
            dao.insertItems(receipt.itemEntities(receipt.id))
            dao.deletePayments(receipt.id)
            dao.insertPayments(receipt.paymentEntities(receipt.id))
            receipt.id
        }
    }

    /**
     * Emite un borrador: le asigna el siguiente número correlativo y congela los datos del
     * vendedor. Todo ocurre en una transacción, por lo que los números nunca se repiten ni
     * se reutilizan (tampoco los de comprobantes anulados).
     */
    suspend fun issue(draftId: Long, seller: SellerSnapshot): Receipt = changing {
        val draft = dao.getById(draftId)?.toDomain() ?: error("El borrador ya no existe.")
        check(draft.isDraft) { "Este comprobante ya fue emitido." }
        check(draft.status != PaymentStatus.VOID) { "No se puede emitir un comprobante anulado." }
        val validation = ReceiptValidator.validate(draft)
        check(validation.isValid) { validation.firstMessage ?: "Datos incompletos." }

        val counter = currentCounter()
        // Un borrador que rehace un comprobante borrado recupera su número, si sigue libre.
        val number = draft.reservedNumber?.takeIf { it > 0 && dao.countWithNumber(it) == 0 } ?: (counter + 1)
        dao.setCounter(CounterEntity(COUNTER_NAME, maxOf(counter, number)))
        val now = clock()
        val issued = draft.copy(
            number = number,
            reservedNumber = null,
            isDraft = false,
            seller = seller,
            issuedAt = now,
            updatedAt = now,
            statusChangedAt = now,
        )
        dao.updateReceipt(issued.toEntity())
        dao.deletePayments(issued.id)
        dao.insertPayments(issued.paymentEntities(issued.id))
        catalog.remember(issued)
        issued
    }

    /** Confirmación manual del vendedor de que recibió el pago de un comprobante pendiente. */
    suspend fun markAsPaid(id: Long) = changeStatus(id, PaymentStatus.PAID) {
        check(it.status == PaymentStatus.PENDING) { "Solo un comprobante pendiente puede marcarse como pagado." }
    }

    /** Anula un comprobante emitido. Se conserva en el historial con su número. */
    suspend fun void(id: Long) = changeStatus(id, PaymentStatus.VOID) {
        check(it.status != PaymentStatus.VOID) { "El comprobante ya está anulado." }
    }

    /**
     * Elimina un borrador. Si reservaba el último número emitido, ese número vuelve a quedar
     * disponible para el próximo comprobante.
     */
    suspend fun deleteDraft(id: Long): Boolean = db.withTransaction {
        val draft = dao.getById(id)?.receipt ?: return@withTransaction false
        if (!draft.isDraft) return@withTransaction false
        dao.deleteDraft(id)
        releaseIfLast(draft.reservedNumber)
        true
    }

    /**
     * Borra un comprobante emitido y crea un borrador con sus mismos datos que, al emitirse,
     * recupera el mismo número. Sirve para corregir un comprobante sin saltarse la numeración.
     * Devuelve el id del nuevo borrador.
     */
    suspend fun deleteAndRedo(id: Long): Long = changing {
        val receipt = dao.getById(id)?.toDomain() ?: error("El comprobante ya no existe.")
        check(!receipt.isDraft) { "Un borrador se edita directamente." }
        val number = checkNotNull(receipt.number)
        dao.deleteReceipt(id)
        syncDao.markDeleted(SyncDeletedEntity(number, receipt.emittedAt))
        saveDraft(
            Receipt(
                dateTime = receipt.dateTime,
                status = if (receipt.status == PaymentStatus.VOID) PaymentStatus.PAID else receipt.status,
                client = receipt.client,
                items = receipt.items,
                discount = receipt.discount,
                payments = receipt.payments,
                reservedNumber = number,
            ),
        )
    }

    private suspend fun releaseIfLast(number: Int?) {
        if (number == null) return
        val counter = dao.getCounter(COUNTER_NAME) ?: return
        val max = dao.maxNumber() ?: 0
        if (number == counter && max < number) dao.setCounter(CounterEntity(COUNTER_NAME, max))
    }

    /** Crea un nuevo borrador a partir de un comprobante existente, con fecha actual. */
    suspend fun duplicateAsDraft(id: Long, now: LocalDateTime = LocalDateTime.now()): Long {
        val source = get(id) ?: error("El comprobante ya no existe.")
        val status = if (source.status == PaymentStatus.VOID) PaymentStatus.PAID else source.status
        return saveDraft(
            Receipt(
                dateTime = now,
                status = status,
                client = source.client,
                items = source.items,
                discount = source.discount,
                payments = source.payments,
            ),
        )
    }

    private suspend fun changeStatus(id: Long, status: PaymentStatus, guard: (Receipt) -> Unit) {
        changing {
            val receipt = dao.getById(id)?.toDomain() ?: error("El comprobante ya no existe.")
            check(!receipt.isDraft) { "Primero debes emitir el comprobante." }
            guard(receipt)
            val now = clock()
            dao.updateReceipt(receipt.copy(status = status, statusChangedAt = now, updatedAt = now).toEntity())
        }
    }

    /**
     * Agrega comprobantes recuperados de un respaldo, con sus números originales. Los que ya están
     * en el teléfono se omiten; si un número pertenece a otro comprobante, no se importa nada.
     */
    suspend fun import(backups: List<Receipt>): Int = changing {
        val missing = backups.filter { backup ->
            val existing = dao.getByNumber(checkNotNull(backup.number))?.receipt
            check(existing == null || existing.issuedAt == backup.issuedAt) {
                "Esta app ya tiene otro comprobante con el N.º ${ReceiptNumber.format(backup.number)}. " +
                    "Para no mezclarlos, no se importó nada."
            }
            existing == null
        }
        missing.sortedBy { it.updatedAt }.forEach { receipt ->
            insertIssued(receipt)
        }
        missing.size
    }

    /**
     * Aplica el estado que tienen los comprobantes en los otros teléfonos. Gana el cambio más reciente.
     * Si dos teléfonos emitieron el mismo número, conserva el propio y lo informa como conflicto.
     */
    suspend fun applyRemote(remote: List<RemoteReceipt>): RemoteMerge = db.withTransaction {
        val deletedHere = syncDao.deleted().map { it.number to it.issuedAt }.toSet()
        var added = 0
        var changed = false
        val conflicts = mutableListOf<Int>()
        // Primero los borrados: liberan números que otro comprobante puede estar ocupando.
        remote.sortedWith(compareBy({ it.receipt != null }, { it.receipt?.updatedAt })).forEach { item ->
            val local = dao.getByNumber(item.number)?.toDomain()
            val isSame = local != null && local.emittedAt == item.issuedAt
            val incoming = item.receipt
            when {
                incoming == null -> if (isSame) {
                    dao.deleteReceipt(local!!.id)
                    changed = true
                }
                (item.number to item.issuedAt) in deletedHere -> Unit
                local == null -> {
                    insertIssued(incoming)
                    added++
                    changed = true
                }
                !isSame -> conflicts += item.number
                incoming.updatedAt > local.updatedAt -> {
                    // Lo único que cambia tras emitir es el estado; el logo existe solo en cada teléfono.
                    dao.updateReceipt(
                        local.copy(status = incoming.status, statusChangedAt = incoming.statusChangedAt, updatedAt = incoming.updatedAt).toEntity(),
                    )
                    changed = true
                }
            }
        }
        RemoteMerge(added, changed, conflicts)
    }

    private suspend fun insertIssued(receipt: Receipt) {
        val id = dao.insertReceipt(receipt.copy(id = 0).toEntity())
        dao.insertItems(receipt.itemEntities(id))
        dao.insertPayments(receipt.paymentEntities(id))
        catalog.remember(receipt)
    }

    /** Hace que el próximo comprobante use al menos el número siguiente a [last]. Nunca retrocede. */
    suspend fun raiseNumberingTo(last: Int) = db.withTransaction {
        if (last > currentCounter()) dao.setCounter(CounterEntity(COUNTER_NAME, last))
    }

    /** Transacción que modifica comprobantes emitidos; avisa solo si terminó bien. */
    private suspend fun <T> changing(block: suspend () -> T): T {
        val result = db.withTransaction { block() }
        onIssuedChanged()
        return result
    }

    private suspend fun currentCounter(): Int {
        // El contador se mantiene aunque se borren filas; maxNumber es una red de seguridad.
        val counter = dao.getCounter(COUNTER_NAME) ?: 0
        val max = dao.maxNumber() ?: 0
        return maxOf(counter, max)
    }

    companion object {
        const val COUNTER_NAME = "receipt_number"
    }
}
