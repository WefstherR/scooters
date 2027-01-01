package cl.recibos.app.data.sync

import cl.recibos.app.data.local.toLocalDateTime
import cl.recibos.app.domain.model.PaymentMethod
import cl.recibos.app.domain.model.Receipt
import cl.recibos.app.domain.util.ReceiptNumber
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Una línea del registro. Nunca se modifica: cada cambio agrega otra y la más reciente manda. */
data class LogEntry(
    val kind: String,
    val number: Int = 0,
    val issuedAt: Long = 0,
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
    val json: String = "",
) {
    companion object {
        const val RECEIPT = "Comprobante"
        const val SELLER = "Vendedor"
    }
}

/**
 * La hoja de cálculo en el Drive del usuario, con dos pestañas:
 *  - «Comprobantes»: vista para leer, que se reescribe completa en cada cambio.
 *  - «Registro» (oculta): todos los cambios de todos los teléfonos. Solo se le agregan filas, así
 *    que dos teléfonos que envían a la vez nunca se pisan.
 */
class SheetBook(private val api: GoogleApi) {

    suspend fun accountEmail(): String = api.drive("about?fields=user(emailAddress)").getJSONObject("user").getString("emailAddress")

    /** La hoja creada por la app en cualquier teléfono, o una nueva si no existe. */
    suspend fun findOrCreate(): String {
        val query = "appProperties has { key='$MARK' and value='1' } and trashed=false"
        val found = api.drive("files?orderBy=createdTime&pageSize=1&fields=files(id)&q=" + URLEncoder.encode(query, "UTF-8"))
            .getJSONArray("files")
        if (found.length() > 0) return found.getJSONObject(0).getString("id")
        return api.drive(
            "files?fields=id",
            JSONObject().put("name", "Recibos").put("mimeType", "application/vnd.google-apps.spreadsheet")
                .put("appProperties", JSONObject().put(MARK, "1")),
        ).getString("id")
    }

    /** Estado de la pestaña «Comprobantes»: cuántas filas tiene y si se acaba de crear. */
    data class MainSheet(val rows: Int, val isNew: Boolean)

    /** Crea las pestañas que falten. Se reconocen por id, así que el usuario puede renombrarlas. */
    suspend fun prepare(book: String): MainSheet {
        val sheets = api.sheets("$book?fields=sheets.properties").optJSONArray("sheets") ?: JSONArray()
        val rows = (0 until sheets.length()).associate { i ->
            val properties = sheets.getJSONObject(i).getJSONObject("properties")
            properties.optInt("sheetId") to properties.optJSONObject("gridProperties")?.optInt("rowCount")
        }
        val missing = mutableListOf<JSONObject>()
        if (MAIN !in rows) missing += newSheet(MAIN, "Comprobantes", COLUMNS.map { it.title }, hidden = false)
        if (LOG !in rows) missing += newSheet(LOG, "Registro (no editar)", LOG_COLUMNS, hidden = true)
        // Pestaña vacía con que Google crea todo archivo.
        if (MAIN !in rows && LOG !in rows && 0 in rows) missing += JSONObject().put("deleteSheet", JSONObject().put("sheetId", 0))
        if (missing.isNotEmpty()) update(book, missing)
        return MainSheet(rows[MAIN] ?: NEW_ROWS, isNew = MAIN !in rows)
    }

    suspend fun readLog(book: String): List<LogEntry> {
        val range = JSONObject().put("sheetId", LOG).put("startRowIndex", 1).put("startColumnIndex", 0).put("endColumnIndex", LOG_COLUMNS.size)
        val response = api.sheets(
            "$book/values:batchGetByDataFilter",
            JSONObject().put("majorDimension", "ROWS").put("valueRenderOption", "UNFORMATTED_VALUE")
                .put("dataFilters", JSONArray().put(JSONObject().put("gridRange", range))),
        )
        val values = response.optJSONArray("valueRanges")?.optJSONObject(0)?.optJSONObject("valueRange")?.optJSONArray("values") ?: return emptyList()
        return (0 until values.length()).map { i ->
            val row = values.getJSONArray(i)
            LogEntry(
                kind = row.optString(0),
                number = row.optString(1).toIntOrNull() ?: 0,
                issuedAt = row.optString(2).toLongOrNull() ?: 0,
                updatedAt = row.optString(3).toLongOrNull() ?: 0,
                deleted = row.optString(4).isNotEmpty(),
                json = row.optString(5),
            )
        }
    }

    /** Agrega [entries] al registro y deja la vista igual a [receipts], todo en una sola operación. */
    suspend fun write(book: String, entries: List<LogEntry>, receipts: List<Receipt>, mainRows: Int) {
        val requests = mutableListOf<JSONObject>()
        if (entries.isNotEmpty()) {
            val rows = entries.map { e ->
                row(
                    listOf(
                        text(e.kind), text(e.number.toString()), text(e.issuedAt.toString()), text(e.updatedAt.toString()),
                        text(if (e.deleted) "borrado" else ""), text(e.json),
                    ),
                )
            }
            requests += JSONObject().put("appendCells", JSONObject().put("sheetId", LOG).put("rows", JSONArray(rows)).put("fields", "userEnteredValue"))
        }
        val extra = receipts.size + 1 - mainRows
        if (extra > 0) {
            requests += JSONObject().put("appendDimension", JSONObject().put("sheetId", MAIN).put("dimension", "ROWS").put("length", extra))
        }
        // Sin fila final: lo que sobre de una versión anterior más larga queda en blanco.
        val range = JSONObject().put("sheetId", MAIN).put("startRowIndex", 1).put("startColumnIndex", 0).put("endColumnIndex", COLUMNS.size)
        val rows = receipts.sortedBy { it.number }.map { receipt -> row(COLUMNS.map { it.cell(receipt) }) }
        requests += JSONObject().put(
            "updateCells",
            JSONObject().put("range", range).put("rows", JSONArray(rows)).put("fields", "userEnteredValue,userEnteredFormat.numberFormat"),
        )
        update(book, requests)
    }

    private suspend fun update(book: String, requests: List<JSONObject>) {
        api.sheets("$book:batchUpdate", JSONObject().put("requests", JSONArray(requests)))
    }

    private fun newSheet(id: Int, title: String, columns: List<String>, hidden: Boolean): List<JSONObject> {
        val grid = JSONObject().put("rowCount", NEW_ROWS).put("columnCount", columns.size).put("frozenRowCount", 1)
        val properties = JSONObject().put("sheetId", id).put("title", title).put("hidden", hidden).put("gridProperties", grid)
        val header = columns.map { title ->
            text(title).put("userEnteredFormat", JSONObject().put("textFormat", JSONObject().put("bold", true)))
        }
        val start = JSONObject().put("sheetId", id).put("rowIndex", 0).put("columnIndex", 0)
        return listOf(
            JSONObject().put("addSheet", JSONObject().put("properties", properties)),
            JSONObject().put(
                "updateCells",
                JSONObject().put("start", start).put("rows", JSONArray().put(row(header))).put("fields", "userEnteredValue,userEnteredFormat.textFormat"),
            ),
        )
    }

    private class Column(val title: String, val cell: (Receipt) -> JSONObject)

    companion object {
        const val MAIN = 1001
        const val LOG = 1002
        private const val MARK = "recibos"
        private const val NEW_ROWS = 200
        private val LOG_COLUMNS = listOf("Tipo", "N.º", "Emitido", "Actualizado", "Borrado", "Datos")

        fun url(book: String) = "https://docs.google.com/spreadsheets/d/$book/edit"

        private fun paid(receipt: Receipt, method: PaymentMethod) =
            receipt.resolvedPayments.filter { it.method == method }.sumOf { it.amount }

        private val COLUMNS = listOf(
            Column("N.º") { text(ReceiptNumber.format(it.number ?: 0)) },
            Column("Fecha") { date(it.dateTime) },
            Column("Estado") { text(it.status.label) },
            Column("Cliente") { text(it.client.name) },
            Column("RUT") { text(it.client.rut) },
            Column("Teléfono") { text(it.client.phone) },
            Column("Correo") { text(it.client.email) },
            Column("Productos") { r -> text(r.items.joinToString("; ") { if (it.quantity == 1) it.name else "${it.quantity} × ${it.name}" }) },
            Column("SKU") { r -> text(r.items.map { it.sku }.filter { it.isNotBlank() }.joinToString("; ")) },
            Column("Unidades") { r -> number(r.items.sumOf { it.quantity }, "0") },
            Column("Subtotal") { money(it.totals.subtotal) },
            Column("Descuento") { money(it.totals.discount) },
            Column("Total") { money(it.totals.total) },
            Column("Forma de pago") { text(it.paymentSummary) },
            Column("Efectivo") { money(paid(it, PaymentMethod.CASH)) },
            Column("Transferencia") { money(paid(it, PaymentMethod.TRANSFER)) },
            Column("Link de pago") { money(paid(it, PaymentMethod.PAYMENT_LINK)) },
            Column("N.º operación") { r -> text(r.payments.map { it.reference }.filter { it.isNotBlank() }.joinToString("; ")) },
            Column("Actualizado") { date(it.updatedAt.toLocalDateTime()) },
        )

        private fun row(cells: List<JSONObject>) = JSONObject().put("values", JSONArray(cells))

        /** `stringValue` siempre es texto literal: "=…" o "+56…" nunca se interpretan como fórmulas. */
        private fun text(value: String): JSONObject =
            if (value.isEmpty()) JSONObject() else JSONObject().put("userEnteredValue", JSONObject().put("stringValue", value))

        private fun number(value: Number, pattern: String, type: String = "NUMBER") = JSONObject()
            .put("userEnteredValue", JSONObject().put("numberValue", value))
            .put("userEnteredFormat", JSONObject().put("numberFormat", JSONObject().put("type", type).put("pattern", pattern)))

        private fun money(value: Long) = number(value, "\"$\"#,##0")

        /** Las hojas guardan las fechas como días transcurridos desde el 30-12-1899. */
        private fun date(value: LocalDateTime) =
            number(ChronoUnit.SECONDS.between(EPOCH, value) / 86_400.0, "dd/mm/yyyy hh:mm", "DATE_TIME")

        private val EPOCH = LocalDateTime.of(1899, 12, 30, 0, 0)
    }
}
