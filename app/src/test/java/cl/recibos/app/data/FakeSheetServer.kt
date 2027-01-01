package cl.recibos.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Imita la hoja publicada, incluida la redirección con que Google contesta cada POST. */
class FakeSheetServer(private val key: String) : AutoCloseable {
    private val server = ServerSocket(0)
    val url = "http://localhost:${server.localPort}/exec"
    val requests = CopyOnWriteArrayList<JSONObject>()
    val rows = sortedMapOf<Int, String>()
    var linkedTo: String? = null

    /** Si no es null, se envía en lugar de la respuesta normal: línea de estado y cabeceras extra. */
    @Volatile var override: String? = null
    var onSave: () -> Unit = {}
    private var answer = ""

    init {
        thread(isDaemon = true) { while (!server.isClosed) runCatching { server.accept().use(::handle) } }
    }

    private fun handle(socket: Socket) {
        val input = socket.getInputStream().buffered()
        fun line() = buildString { while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) append(c.toChar()) } }
        val request = line()
        var length = 0
        while (true) {
            val header = line()
            if (header.isEmpty()) break
            if (header.startsWith("Content-Length:", ignoreCase = true)) length = header.substringAfter(':').trim().toInt()
        }
        val body = ByteArray(length).also { var n = 0; while (n < length) n += input.read(it, n, length - n) }.decodeToString()
        val forced = override
        val (status, text) = when {
            forced != null -> forced to "<html>Google</html>"
            request.startsWith("POST") -> {
                answer = answer(JSONObject(body)).toString()
                "302 Found\r\nLocation: /echo" to ""
            }
            request.startsWith("GET /echo") -> "200 OK" to answer
            else -> "405 Method Not Allowed" to ""
        }
        val bytes = text.toByteArray()
        socket.getOutputStream().apply {
            write("HTTP/1.1 $status\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }

    private fun answer(request: JSONObject): JSONObject {
        requests += request
        fun fail(error: String) = JSONObject().put("ok", false).put("error", error)
        if (request.getString("clave") != key) return fail("clave")
        val linked = linkedTo == request.getString("instalacion")
        val ok = JSONObject().put("ok", true)
        return when (request.getString("accion")) {
            "estado" -> ok.put("comprobantes", rows.size).put("vinculada", linked).put("hoja", "https://docs.google.com/hoja")
            "vincular" -> ok.also { linkedTo = request.getString("instalacion") }
            "leer" -> ok.put("total", rows.size).put("respaldos", JSONArray(rows.values.drop(request.getInt("desde")).take(2)))
            "guardar" -> {
                if (!linked) return fail("otra_instalacion")
                val save = request.getJSONArray("guardar")
                for (i in 0 until save.length()) {
                    val item = save.getJSONObject(i)
                    rows[item.getJSONObject("fila").getInt("numero")] = item.getString("respaldo")
                }
                val delete = request.getJSONArray("borrar")
                for (i in 0 until delete.length()) rows.remove(delete.getInt(i))
                onSave()
                ok
            }
            else -> fail("script")
        }
    }

    override fun close() = server.close()
}
