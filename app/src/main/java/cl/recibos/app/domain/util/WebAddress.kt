package cl.recibos.app.domain.util

import java.net.IDN

/** Direcciones web escritas a mano: "veltri.cl" → "https://veltri.cl". */
object WebAddress {
    private val pattern = Regex(
        "^(https?://)?((?:[\\p{L}\\p{N}](?:[\\p{L}\\p{N}-]*[\\p{L}\\p{N}])?\\.)+\\p{L}{2,})(:\\d{1,5})?([/?#]\\S*)?$",
        RegexOption.IGNORE_CASE,
    )

    /** URL completa lista para el QR, o null si el texto no es una dirección web. */
    fun toUrl(input: String): String? {
        val match = pattern.matchEntire(input.trim()) ?: return null
        val (scheme, host, port, path) = match.destructured
        val asciiHost = runCatching { IDN.toASCII(host.lowercase()) }.getOrNull() ?: return null
        return scheme.lowercase().ifEmpty { "https://" } + asciiHost + port + path
    }

    /** Versión corta para leer: sin "https://" ni barra final. */
    fun display(input: String): String =
        input.trim().replace(Regex("^https?://", RegexOption.IGNORE_CASE), "").trimEnd('/')
}
