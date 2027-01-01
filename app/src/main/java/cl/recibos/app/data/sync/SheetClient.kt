package cl.recibos.app.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Error explicado para el usuario. Si [retryable], se vuelve a intentar solo más tarde. */
class SyncException(message: String, val retryable: Boolean = false) : Exception(message)

/** Habla con el Apps Script publicado en la hoja del usuario. */
open class SheetClient(private val endpoint: String) {

    /** Envía [body] y devuelve la respuesta del script, o lanza [SyncException]. */
    suspend fun call(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val (code, text) = try {
            exchange(body.toString().toByteArray())
        } catch (e: IOException) {
            throw SyncException("Sin conexión con Google. Se reintentará solo.", retryable = true)
        }
        if (code == 429 || code >= 500) throw SyncException("Google no respondió. Se reintentará solo.", retryable = true)
        if (code == 404) throw SyncException("No se encontró la aplicación web. Revisa que la dirección esté completa.")
        if (code != 200) throw SyncException(ACCESS_MESSAGE)
        val json = try {
            JSONObject(text)
        } catch (_: JSONException) {
            throw SyncException(ACCESS_MESSAGE)
        }
        if (json.optBoolean("ok")) return@withContext json
        throw when (json.optString("error")) {
            "clave" -> SyncException("La clave no coincide con la del código pegado en la hoja.")
            "otra_instalacion" -> SyncException("La hoja ahora está conectada a otro teléfono. Vuelve a conectarla desde aquí.")
            else -> SyncException("La hoja respondió con un error: ${json.optString("mensaje")}")
        }
    }

    /**
     * Google contesta el POST con una redirección hacia otro dominio, que debe leerse con GET.
     * Se sigue a mano para no enviar los datos fuera de Google.
     */
    private fun exchange(body: ByteArray): Pair<Int, String> {
        var connection = open(URL(endpoint))
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connection.setFixedLengthStreamingMode(body.size)
        connection.outputStream.use { it.write(body) }
        repeat(MAX_REDIRECTS) {
            val code = connection.responseCode
            if (code !in 300..399) return code to read(connection, code)
            val next = URL(connection.url, connection.getHeaderField("Location") ?: throw SyncException(ACCESS_MESSAGE))
            connection.disconnect()
            // Pide iniciar sesión: la aplicación web no quedó abierta a «Cualquier persona».
            if (next.host == "accounts.google.com" || !isTrusted(next)) throw SyncException(ACCESS_MESSAGE)
            connection = open(next)
        }
        throw SyncException(ACCESS_MESSAGE)
    }

    private fun open(url: URL) = (url.openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 15_000
        readTimeout = 60_000
    }

    private fun read(connection: HttpURLConnection, code: Int): String = try {
        (if (code < 400) connection.inputStream else connection.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
    } finally {
        connection.disconnect()
    }

    protected open fun isTrusted(url: URL): Boolean =
        url.protocol == "https" && (url.host.endsWith(".google.com") || url.host.endsWith(".googleusercontent.com"))

    companion object {
        private const val MAX_REDIRECTS = 5
        const val ACCESS_MESSAGE =
            "La hoja no aceptó la conexión. En Apps Script, publica como «Aplicación web», " +
                "ejecutar como «Yo» y acceso para «Cualquier persona»."

        private val deployment = Regex("^https://script\\.google\\.com/(a/macros/[^/\\s]+|macros)/s/[\\w-]+/exec$")

        /** Explica qué está mal en la dirección pegada, o null si es correcta. */
        fun endpointError(url: String): String? = when {
            deployment.matches(url) -> null
            url.endsWith("/dev") -> "Esa es la dirección de prueba (/dev). Copia la que termina en /exec."
            "docs.google.com/spreadsheets" in url -> "Esa es la dirección de la hoja. Copia la «URL de la aplicación web», termina en /exec."
            else -> "Copia la «URL de la aplicación web»: empieza con https://script.google.com y termina en /exec."
        }
    }
}
