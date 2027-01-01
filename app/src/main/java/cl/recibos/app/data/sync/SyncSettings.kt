package cl.recibos.app.data.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class SyncStatus(
    /** Cuenta de Google conectada; vacía = sin conexión. */
    val account: String = "",
    val sheetUrl: String = "",
    val lastSyncAt: Long? = null,
    /** Hay cambios de este teléfono que aún no llegan a Google. */
    val hasPending: Boolean = false,
    /** Algo que el usuario debe resolver; los cortes de internet no cuentan. */
    val problem: String? = null,
) {
    val isConnected: Boolean get() = account.isNotEmpty()
}

class SyncSettings(private val store: DataStore<Preferences>) {

    val status: Flow<SyncStatus> = store.data.map { p ->
        SyncStatus(
            account = p[ACCOUNT].orEmpty(),
            sheetUrl = p[SHEET].orEmpty(),
            lastSyncAt = p[LAST_SYNC],
            hasPending = (p[CHANGES] ?: 0) != (p[SENT] ?: 0),
            problem = p[PROBLEM],
        )
    }

    suspend fun current(): SyncStatus = status.first()

    suspend fun connect(account: String) {
        store.edit { p -> p.clearSync(); p[ACCOUNT] = account }
    }

    suspend fun disconnect() {
        store.edit { p -> p.clearSync() }
    }

    /** Cuenta los cambios locales: los que ocurran durante un envío quedan pendientes para el siguiente. */
    suspend fun countChange() {
        store.edit { p -> p[CHANGES] = (p[CHANGES] ?: 0) + 1 }
    }

    suspend fun changes(): Long = store.data.first()[CHANGES] ?: 0

    suspend fun recordSuccess(sheetUrl: String, now: Long, sentChanges: Long, problem: String?) {
        store.edit { p ->
            p[SHEET] = sheetUrl
            p[LAST_SYNC] = now
            p[SENT] = sentChanges
            if (problem == null) p.remove(PROBLEM) else p[PROBLEM] = problem
        }
    }

    suspend fun recordProblem(message: String) {
        store.edit { p -> p[PROBLEM] = message }
    }

    /** Últimos datos de vendedor enviados, para no repetirlos en cada envío. */
    suspend fun sentSeller(): String? = store.data.first()[SELLER]

    suspend fun recordSeller(json: String) {
        store.edit { p -> p[SELLER] = json }
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.clearSync() {
        listOf(ACCOUNT, SHEET, PROBLEM, SELLER).forEach { remove(it) }
        listOf(LAST_SYNC, CHANGES, SENT).forEach { remove(it) }
    }

    private companion object {
        val ACCOUNT = stringPreferencesKey("google_account")
        val SHEET = stringPreferencesKey("google_sheet")
        val LAST_SYNC = longPreferencesKey("google_last_sync")
        val CHANGES = longPreferencesKey("google_changes")
        val SENT = longPreferencesKey("google_sent")
        val PROBLEM = stringPreferencesKey("google_problem")
        val SELLER = stringPreferencesKey("google_seller")
    }
}
