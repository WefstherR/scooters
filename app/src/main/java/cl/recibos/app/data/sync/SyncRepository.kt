package cl.recibos.app.data.sync

import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.repository.ReceiptRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

data class SyncStatus(val config: SyncConfig = SyncConfig(), val pending: Int = 0)

sealed interface ConnectResult {
    data object Connected : ConnectResult

    /** La hoja tiene comprobantes de otra instalación: se pueden recuperar en este teléfono. */
    data class HasBackup(val count: Int) : ConnectResult
}

/** Copia automática de los comprobantes emitidos hacia la hoja de Google del usuario. */
class SyncRepository(
    db: AppDatabase,
    private val settings: SyncSettings,
    private val receipts: ReceiptRepository,
    private val schedule: () -> Unit,
    private val clientFor: (String) -> SheetClient = ::SheetClient,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.syncDao()
    private val pushing = Mutex()

    val status: Flow<SyncStatus> = combine(settings.config, dao.observeCount(), ::SyncStatus)

    suspend fun config(): SyncConfig = settings.current()

    /** Comprueba la hoja y la conecta. Si tiene un respaldo ajeno, no toca nada y lo informa. */
    suspend fun connect(endpoint: String, key: String): ConnectResult {
        val state = request(endpoint, key, "estado")
        val count = state.optInt("comprobantes")
        if (count > 0 && !state.optBoolean("vinculada")) return ConnectResult.HasBackup(count)
        link(endpoint, key, state.optString("hoja"))
        return ConnectResult.Connected
    }

    /** Trae los comprobantes de la hoja a este teléfono y la conecta. Devuelve cuántos recuperó. */
    suspend fun restoreAndConnect(endpoint: String, key: String): Int {
        val sheetUrl = request(endpoint, key, "estado").optString("hoja")
        val backups = mutableListOf<JSONObject>()
        do {
            val page = request(endpoint, key, "leer") { put("desde", backups.size) }
            val texts = page.getJSONArray("respaldos")
            for (i in 0 until texts.length()) backups += JSONObject(texts.getString(i))
        } while (texts.length() > 0 && backups.size < page.getInt("total"))
        val restored = receipts.import(backups.map(ReceiptJson::restore))
        link(endpoint, key, sheetUrl)
        return restored
    }

    private suspend fun link(endpoint: String, key: String, sheetUrl: String) {
        request(endpoint, key, "vincular")
        settings.connect(endpoint, key, sheetUrl)
        dao.markAllPending()
        schedule()
    }

    suspend fun disconnect() = settings.disconnect()

    fun syncNow() = schedule()

    /** Al abrir la app: reintenta lo que haya quedado pendiente. */
    suspend fun resume() {
        if (dao.pending(1).isNotEmpty()) onReceiptsChanged()
    }

    /** Programa el envío si hay una hoja conectada. */
    suspend fun onReceiptsChanged() {
        if (settings.current().isConnected) schedule()
    }

    /** Envía todo lo pendiente en tandas. Repetir un envío es inofensivo: cada número ocupa una sola fila. */
    suspend fun push() = pushing.withLock {
        val config = settings.current()
        if (!config.isConnected) return@withLock
        try {
            while (true) {
                val batch = dao.pending(BATCH)
                if (batch.isEmpty()) break
                val save = JSONArray()
                val delete = JSONArray()
                batch.forEach { pending ->
                    val receipt = receipts.getByNumber(pending.number)
                    if (receipt == null) {
                        delete.put(pending.number)
                    } else {
                        save.put(
                            JSONObject().put("fila", ReceiptJson.row(receipt))
                                .put("respaldo", ReceiptJson.backup(receipt).toString()),
                        )
                    }
                }
                request(config.endpoint, config.key, "guardar") { put("guardar", save).put("borrar", delete) }
                batch.forEach { dao.clear(it.number, it.revision) }
            }
            settings.recordSuccess(clock())
        } catch (e: SyncException) {
            // Un corte de internet se reintenta solo: no hace falta alarmar.
            if (!e.retryable) settings.recordError(e.message.orEmpty())
            throw e
        }
    }

    private suspend fun request(endpoint: String, key: String, action: String, extra: JSONObject.() -> Unit = {}): JSONObject =
        clientFor(endpoint).call(
            JSONObject().put("clave", key).put("instalacion", settings.current().installId).put("accion", action).apply(extra),
        )

    private companion object {
        const val BATCH = 40
    }
}
