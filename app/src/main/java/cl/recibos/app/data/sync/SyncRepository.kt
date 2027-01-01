package cl.recibos.app.data.sync

import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.repository.ReceiptRepository
import cl.recibos.app.data.repository.RemoteReceipt
import cl.recibos.app.data.repository.SellerRepository
import cl.recibos.app.domain.util.ReceiptNumber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Mantiene iguales los comprobantes de todos los teléfonos conectados a la misma cuenta de Google.
 * Cada sincronización trae lo nuevo de la hoja, lo combina (gana el cambio más reciente) y envía lo propio.
 */
class SyncRepository(
    db: AppDatabase,
    private val settings: SyncSettings,
    private val receipts: ReceiptRepository,
    private val seller: SellerRepository,
    private val tokens: GoogleTokens,
    private val scope: CoroutineScope,
    private val schedule: () -> Unit,
    private val hosts: GoogleHosts = GoogleHosts(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.syncDao()
    private val syncing = Mutex()

    val status: Flow<SyncStatus> = settings.status

    /** Conecta la cuenta que entregó [token] y sincroniza. Devuelve cuántos comprobantes llegaron de Google. */
    suspend fun connect(token: String): Int {
        val account = try {
            SheetBook(GoogleApi(token, hosts)).accountEmail()
        } catch (_: ExpiredTokenException) {
            throw SyncException("Google rechazó el permiso. Intenta conectar otra vez.")
        }
        settings.connect(account)
        return sync()
    }

    suspend fun disconnect() = settings.disconnect()

    /** Programa una sincronización en segundo plano, si hay una cuenta conectada. */
    suspend fun request() {
        if (settings.current().isConnected) schedule()
    }

    suspend fun onReceiptsChanged() {
        settings.countChange()
        request()
    }

    /**
     * Antes de emitir: trae los números usados en otros teléfonos. Espera poco y nunca falla, para
     * que emitir siga funcionando sin internet.
     */
    suspend fun refreshNumbers() {
        if (!settings.current().isConnected) return
        val attempt = scope.async { runCatching { sync() } }
        withTimeoutOrNull(NUMBERS_TIMEOUT) { attempt.await() }
    }

    /** Sincroniza ahora. Devuelve cuántos comprobantes nuevos llegaron. */
    suspend fun sync(): Int = syncing.withLock {
        val account = settings.current().account
        if (account.isEmpty()) return@withLock 0
        try {
            val token = tokens.token(account)
            try {
                run(token)
            } catch (_: ExpiredTokenException) {
                tokens.invalidate(token)
                try {
                    run(tokens.token(account))
                } catch (_: ExpiredTokenException) {
                    throw SyncException("Google pide que vuelvas a entrar con tu cuenta.")
                }
            }
        } catch (e: SyncException) {
            if (!e.retryable) settings.recordProblem(e.message.orEmpty())
            throw e
        }
    }

    private suspend fun run(token: String): Int {
        val changes = settings.changes()
        val book = SheetBook(GoogleApi(token, hosts))
        val id = book.findOrCreate()
        val main = book.prepare(id)
        val log = book.readLog(id)

        val remote = latest(log.filter { it.kind == LogEntry.RECEIPT && it.number > 0 })
        val merged = receipts.applyRemote(
            remote.values.mapNotNull { entry ->
                val receipt = if (entry.deleted) null else runCatching { ReceiptJson.restore(JSONObject(entry.json)) }.getOrNull() ?: return@mapNotNull null
                RemoteReceipt(entry.number, entry.issuedAt, receipt)
            },
        )

        val deleted = dao.deleted()
        val local = receipts.issued()
        val entries = deleted.filter { remote[it.number to it.issuedAt]?.deleted != true }
            .map { LogEntry(LogEntry.RECEIPT, it.number, it.issuedAt, clock(), deleted = true) } +
            local.filter { receipt ->
                val known = remote[receipt.number to receipt.emittedAt]
                known == null || (!known.deleted && receipt.updatedAt > known.updatedAt)
            }.map { LogEntry(LogEntry.RECEIPT, it.number!!, it.emittedAt, it.updatedAt, json = ReceiptJson.backup(it).toString()) } +
            sellerEntries(log)

        // Se escribe aunque no haya novedades propias si llegaron ajenas: así la vista siempre queda completa.
        if (entries.isNotEmpty() || merged.changed || main.isNew) book.write(id, entries, local, main.rows)
        deleted.forEach { dao.clearDeleted(it.number, it.issuedAt) }
        entries.lastOrNull { it.kind == LogEntry.SELLER }?.let { settings.recordSeller(it.json) }
        settings.recordSuccess(SheetBook.url(id), clock(), changes, merged.conflicts.takeIf { it.isNotEmpty() }?.let(::explainConflicts))
        return merged.added
    }

    /** Estado final de cada comprobante. Un borrado es definitivo, aunque otro teléfono lo cambie después. */
    private fun latest(entries: List<LogEntry>): Map<Pair<Int, Long>, LogEntry> =
        entries.groupBy { it.number to it.issuedAt }
            .mapValues { (_, versions) -> versions.firstOrNull { it.deleted } ?: versions.maxBy { it.updatedAt } }

    /** Un teléfono recién instalado toma los datos del vendedor de la hoja; los demás envían sus cambios. */
    private suspend fun sellerEntries(log: List<LogEntry>): List<LogEntry> {
        val profile = seller.current()
        val saved = log.lastOrNull { it.kind == LogEntry.SELLER }?.json
        if (!profile.isConfigured) {
            val restored = saved?.let { runCatching { ReceiptJson.restoreSeller(JSONObject(it)) }.getOrNull() } ?: return emptyList()
            seller.save(restored.copy(logoPath = profile.logoPath))
            settings.recordSeller(ReceiptJson.seller(seller.current()).toString())
            return emptyList()
        }
        val json = ReceiptJson.seller(profile).toString()
        return if (json == settings.sentSeller() || json == saved) emptyList() else listOf(LogEntry(LogEntry.SELLER, updatedAt = clock(), json = json))
    }

    private fun explainConflicts(numbers: List<Int>): String {
        val list = numbers.sorted().joinToString { ReceiptNumber.format(it) }
        return "Dos teléfonos emitieron sin conexión con el mismo número ($list). En uno solo de ellos, abre ese " +
            "comprobante, usa «Borrar y rehacer», sincroniza y vuelve a emitirlo: tomará un número libre."
    }

    private companion object {
        const val NUMBERS_TIMEOUT = 6_000L
    }
}
