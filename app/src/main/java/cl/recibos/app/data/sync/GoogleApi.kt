package cl.recibos.app.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPOutputStream

/** Google rechazó el permiso temporal; hay que pedir otro. */
class ExpiredTokenException : Exception()

/** Direcciones de Google; se cambian solo en las pruebas. */
data class GoogleHosts(
    val drive: String = "https://www.googleapis.com/drive/v3",
    val sheets: String = "https://sheets.googleapis.com/v4/spreadsheets",
)

/** Llamadas a las API de Drive y Sheets. */
class GoogleApi(private val token: String, private val hosts: GoogleHosts = GoogleHosts()) {

    suspend fun drive(path: String, body: JSONObject? = null): JSONObject = call("${hosts.drive}/$path", body)

    suspend fun sheets(path: String, body: JSONObject? = null): JSONObject = call("${hosts.sheets}/$path", body)

    /** GET si no hay [body]; POST si lo hay. */
    private suspend fun call(url: String, body: JSONObject?): JSONObject = withContext(Dispatchers.IO) {
        val (code, text) = try {
            exchange(url, body)
        } catch (_: IOException) {
            throw SyncException("Sin conexión con Google. Se reintentará solo.", retryable = true)
        }
        when {
            code == 200 -> try {
                JSONObject(text)
            } catch (_: JSONException) {
                throw SyncException("Google no respondió bien. Se reintentará solo.", retryable = true)
            }
            code == 401 -> throw ExpiredTokenException()
            code == 429 || code >= 500 || "ateLimitExceeded" in text ->
                throw SyncException("Google no respondió. Se reintentará solo.", retryable = true)
            "SERVICE_DISABLED" in text || "accessNotConfigured" in text ->
                throw SyncException("Falta activar Google Drive API y Google Sheets API en tu proyecto de Google Cloud.")
            "storageQuotaExceeded" in text -> throw SyncException("Tu Google Drive está lleno.")
            else -> {
                val detail = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrDefault("")
                throw SyncException("Google respondió con el error $code. $detail".trim())
            }
        }
    }

    private fun exchange(url: String, body: JSONObject?): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Content-Encoding", "gzip")
                GZIPOutputStream(connection.outputStream).use { it.write(body.toString().toByteArray()) }
            }
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            return code to stream?.use { it.readBytes().decodeToString() }.orEmpty()
        } finally {
            connection.disconnect()
        }
    }
}
