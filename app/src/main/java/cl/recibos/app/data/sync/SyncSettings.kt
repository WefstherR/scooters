package cl.recibos.app.data.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.SecureRandom
import java.util.UUID

data class SyncConfig(
    /** Dirección /exec de la hoja conectada; vacía = sin conexión. */
    val endpoint: String = "",
    val key: String = "",
    /** Identifica esta instalación para que dos teléfonos no se pisen los números. */
    val installId: String = "",
    val sheetUrl: String = "",
    val lastSyncAt: Long? = null,
    val lastError: String? = null,
) {
    val isConnected: Boolean get() = endpoint.isNotEmpty()
}

class SyncSettings(private val store: DataStore<Preferences>) {

    val config: Flow<SyncConfig> = store.data.map(::read)

    /** Configuración con clave e identificador ya creados. */
    suspend fun current(): SyncConfig = read(
        store.edit { p ->
            if (p[KEY].isNullOrEmpty()) p[KEY] = newKey()
            if (p[INSTALL].isNullOrEmpty()) p[INSTALL] = UUID.randomUUID().toString()
        },
    )

    suspend fun connect(endpoint: String, key: String, sheetUrl: String) {
        store.edit { p ->
            p[ENDPOINT] = endpoint
            p[KEY] = key
            p[SHEET] = sheetUrl
            p.remove(LAST_SYNC)
            p.remove(ERROR)
        }
    }

    suspend fun disconnect() {
        store.edit { p -> listOf(ENDPOINT, SHEET, ERROR).forEach { p.remove(it) }; p.remove(LAST_SYNC) }
    }

    suspend fun recordSuccess(now: Long) {
        store.edit { p -> p[LAST_SYNC] = now; p.remove(ERROR) }
    }

    suspend fun recordError(message: String) {
        store.edit { p -> p[ERROR] = message }
    }

    private fun read(p: Preferences) = SyncConfig(
        endpoint = p[ENDPOINT].orEmpty(),
        key = p[KEY].orEmpty(),
        installId = p[INSTALL].orEmpty(),
        sheetUrl = p[SHEET].orEmpty(),
        lastSyncAt = p[LAST_SYNC],
        lastError = p[ERROR],
    )

    companion object {
        private val ENDPOINT = stringPreferencesKey("sync_endpoint")
        private val KEY = stringPreferencesKey("sync_key")
        private val INSTALL = stringPreferencesKey("sync_install")
        private val SHEET = stringPreferencesKey("sync_sheet")
        private val LAST_SYNC = longPreferencesKey("sync_last")
        private val ERROR = stringPreferencesKey("sync_error")

        // Sin letras ni números que se confundan (0/O, 1/I/L).
        private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

        /** 20 caracteres al azar en grupos de 5: "K7QF2-…". */
        fun newKey(random: SecureRandom = SecureRandom()): String =
            (1..20).map { ALPHABET[random.nextInt(ALPHABET.length)] }.chunked(5).joinToString("-") { it.joinToString("") }
    }
}
