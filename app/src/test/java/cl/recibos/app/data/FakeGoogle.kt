package cl.recibos.app.data

import cl.recibos.app.data.sync.GoogleHosts
import org.json.JSONArray
import org.json.JSONObject
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread

/** Imita lo que la app usa de Google Drive y Sheets, con sus mismas reglas y límites. */
class FakeGoogle : AutoCloseable {
    class Tab(val title: String, var maxRows: Int, val hidden: Boolean) {
        /** Solo el valor de cada celda, como texto o número. */
        val rows = sortedMapOf<Int, MutableMap<Int, Any>>()
        fun column(index: Int) = rows.filterKeys { it > 0 }.values.mapNotNull { it[index] }
        fun lastRow() = rows.filterValues { it.isNotEmpty() }.keys.maxOrNull() ?: -1
    }

    private val server = ServerSocket(0)
    private val root = "http://localhost:${server.localPort}"
    val hosts = GoogleHosts("$root/drive", "$root/sheets")

    /** Archivos de la cuenta: id → pestañas por sheetId. */
    val books = linkedMapOf<String, MutableMap<Int, Tab>>()
    val requests = CopyOnWriteArrayList<Pair<String, JSONObject>>()
    val validTokens = mutableSetOf("token")

    /** Respuesta forzada: código y cuerpo. */
    @Volatile var override: Pair<Int, String>? = null
    /** Se ejecuta tras leer el registro, para simular a otro teléfono escribiendo al mismo tiempo. */
    @Volatile var afterRead: () -> Unit = {}

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { socket.use(::handle) } }
            }
        }
    }

    val main get() = books.values.first().getValue(1001)
    val log get() = books.values.first().getValue(1002)

    private fun handle(socket: Socket) {
        val input = socket.getInputStream().buffered()
        fun line() = buildString { while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) append(c.toChar()) } }
        val (method, target) = line().split(' ')
        val headers = generateSequence { line().ifEmpty { null } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val raw = when {
            "content-length" in headers -> ByteArray(headers.getValue("content-length").toInt()).also { var n = 0; while (n < it.size) n += input.read(it, n, it.size - n) }
            headers["transfer-encoding"] == "chunked" -> {
                var all = ByteArray(0)
                while (true) {
                    val size = line().toInt(16)
                    val chunk = ByteArray(size).also { var n = 0; while (n < size) n += input.read(it, n, size - n) }
                    line()
                    if (size == 0) break
                    all += chunk
                }
                all
            }
            else -> ByteArray(0)
        }
        val body = if (raw.isEmpty()) null else JSONObject(GZIPInputStream(raw.inputStream()).readBytes().decodeToString())
        val token = headers["authorization"]?.removePrefix("Bearer ")
        val (code, text) = override ?: when {
            token !in validTokens -> 401 to "{}"
            else -> runCatching { 200 to answer(method, target, body).toString() }
                .getOrElse { 400 to JSONObject().put("error", JSONObject().put("message", it.toString())).toString() }
        }
        val bytes = text.toByteArray()
        socket.getOutputStream().apply {
            write("HTTP/1.1 $code X\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }

    private fun answer(method: String, target: String, body: JSONObject?): JSONObject {
        val path = target.substringBefore('?')
        val query = URLDecoder.decode(target.substringAfter('?', ""), "UTF-8")
        if (body != null) requests += path to body
        val id = path.removePrefix("/sheets/").substringBefore('/').substringBefore(':')
        return when {
            path == "/drive/about" -> JSONObject().put("user", JSONObject().put("emailAddress", "tienda@ejemplo.cl"))
            path == "/drive/files" && method == "GET" -> {
                check("appProperties has { key='recibos' and value='1' } and trashed=false" in query) { query }
                JSONObject().put("files", JSONArray(books.keys.take(1).map { JSONObject().put("id", it) }))
            }
            path == "/drive/files" -> {
                check(body!!.getJSONObject("appProperties").getString("recibos") == "1")
                val new = "hoja${books.size + 1}"
                books[new] = mutableMapOf(0 to Tab("Hoja 1", 1000, false))
                JSONObject().put("id", new)
            }
            path.endsWith("/values:batchGetByDataFilter") -> synchronized(this) { read(books.getValue(id), body!!) }.also { afterRead() }
            path.endsWith(":batchUpdate") -> synchronized(this) { update(books.getValue(id), body!!) }
            else -> JSONObject().put(
                "sheets",
                JSONArray(
                    books.getValue(id).map { (sheetId, tab) ->
                        val properties = JSONObject().put("gridProperties", JSONObject().put("rowCount", tab.maxRows))
                        // Google omite los valores en cero.
                        if (sheetId != 0) properties.put("sheetId", sheetId)
                        JSONObject().put("properties", properties)
                    },
                ),
            )
        }
    }

    private fun read(book: Map<Int, Tab>, body: JSONObject): JSONObject {
        val range = body.getJSONArray("dataFilters").getJSONObject(0).getJSONObject("gridRange")
        val tab = book.getValue(range.getInt("sheetId"))
        val rows = (range.getInt("startRowIndex")..tab.lastRow()).map { r ->
            val cells = tab.rows[r].orEmpty()
            JSONArray((0..(cells.keys.maxOrNull() ?: -1)).map { cells[it] ?: "" })
        }
        val values = JSONObject().put("majorDimension", "ROWS")
        if (rows.isNotEmpty()) values.put("values", JSONArray(rows))
        return JSONObject().put("valueRanges", JSONArray().put(JSONObject().put("valueRange", values)))
    }

    private fun update(book: MutableMap<Int, Tab>, body: JSONObject): JSONObject {
        for (request in body.getJSONArray("requests").objects()) {
            val name = request.keys().next()
            val r = request.getJSONObject(name)
            when (name) {
                "addSheet" -> r.getJSONObject("properties").let { p ->
                    check(p.getInt("sheetId") !in book && book.values.none { it.title == p.getString("title") })
                    book[p.getInt("sheetId")] = Tab(p.getString("title"), p.getJSONObject("gridProperties").getInt("rowCount"), p.getBoolean("hidden"))
                }
                "deleteSheet" -> {
                    book.remove(r.getInt("sheetId"))
                    check(book.values.any { !it.hidden }) { "No se puede quedar sin pestañas visibles" }
                }
                "appendDimension" -> book.getValue(r.getInt("sheetId")).maxRows += r.getInt("length")
                "appendCells" -> {
                    val tab = book.getValue(r.getInt("sheetId"))
                    val first = tab.lastRow() + 1
                    r.getJSONArray("rows").objects().forEachIndexed { i, row -> tab.rows[first + i] = cells(row) }
                }
                "updateCells" -> {
                    val start = r.optJSONObject("start")
                    val range = r.optJSONObject("range")
                    val tab = book.getValue((start ?: range)!!.getInt("sheetId"))
                    val first = start?.getInt("rowIndex") ?: range!!.getInt("startRowIndex")
                    val rows = r.getJSONArray("rows").objects()
                    check(first + rows.size <= tab.maxRows) { "Fuera de la hoja" }
                    if (range != null) tab.rows.keys.filter { it >= first }.forEach { row ->
                        tab.rows.getValue(row).keys.removeAll { it < range.getInt("endColumnIndex") }
                    }
                    rows.forEachIndexed { i, row -> tab.rows.getOrPut(first + i) { mutableMapOf() }.putAll(cells(row)) }
                }
                else -> error("Pedido desconocido: $name")
            }
        }
        return JSONObject()
    }

    private fun cells(row: JSONObject): MutableMap<Int, Any> = row.getJSONArray("values").objects().withIndex()
        .mapNotNull { (i, cell) ->
            val value = cell.optJSONObject("userEnteredValue") ?: return@mapNotNull null
            val text = value.opt("stringValue")?.also { check((it as String).length <= 50_000) }
            i to (text ?: value.get("numberValue"))
        }.toMap(mutableMapOf())

    private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

    override fun close() = server.close()
}
