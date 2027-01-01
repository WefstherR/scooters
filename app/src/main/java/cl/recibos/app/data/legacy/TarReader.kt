package cl.recibos.app.data.legacy

import java.io.EOFException
import java.io.InputStream

/** Lector mínimo de archivos .tar (formato ustar, el que genera Android). */
internal object TarReader {
    private const val BLOCK = 512

    /** Recorre los archivos normales; [onFile] recibe su ruta y su contenido completo. */
    fun read(input: InputStream, maxFileSize: Long, onFile: (path: String, content: ByteArray) -> Unit) {
        val header = ByteArray(BLOCK)
        while (readFully(input, header)) {
            if (header.all { it == 0.toByte() }) return
            require(text(header, 257, 5) == "ustar") { "El archivo no es una copia válida de la app anterior." }
            val size = text(header, 124, 12).trim().ifEmpty { "0" }.toLongOrNull(8) ?: error("El archivo está dañado.")
            require(size in 0..maxFileSize) { "El archivo es demasiado grande." }
            val content = ByteArray(size.toInt())
            if (size > 0 && !readFully(input, content)) throw EOFException("El archivo está incompleto.")
            val padding = ((BLOCK - size % BLOCK) % BLOCK).toInt()
            if (padding > 0) readFully(input, ByteArray(padding))
            val type = header[156].toInt().toChar()
            if (type == '0' || type == '\u0000') {
                val prefix = text(header, 345, 155)
                val name = text(header, 0, 100)
                onFile(if (prefix.isEmpty()) name else "$prefix/$name", content)
            }
        }
    }

    private fun text(bytes: ByteArray, offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && bytes[end] != 0.toByte()) end++
        return bytes.decodeToString(offset, end)
    }

    /** Llena [buffer]; false si no quedaba nada por leer. */
    private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var read = 0
        while (read < buffer.size) {
            val n = input.read(buffer, read, buffer.size - read)
            if (n < 0) {
                if (read == 0) return false
                throw EOFException("El archivo está incompleto.")
            }
            read += n
        }
        return true
    }
}
