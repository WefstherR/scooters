package cl.recibos.app.data

import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject
import java.io.File

/** Crea la base de datos de una versión anterior con su esquema exacto (app/schemas/.../N.json) y una venta. */
object OldDatabase {
    fun create(file: File, version: Int, logoPath: String? = null, draft: Boolean = false, counter: Int? = null) {
        val schema = JSONObject(File("schemas/cl.recibos.app.data.local.AppDatabase/$version.json").readText())
            .getJSONObject("database")
        val sqlite = SQLiteDatabase.openOrCreateDatabase(file, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            sqlite.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                sqlite.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) sqlite.execSQL(setup.getString(i))
        sqlite.execSQL(
            "INSERT INTO receipts (id, number, is_draft, date_time, status, client_name, client_phone, client_email, " +
                "discount, subtotal, total, payment_method, payment_reference, seller_name, seller_phone, seller_email, " +
                "seller_thanks, seller_logo_path, accent, created_at, updated_at, issued_at, status_changed_at) " +
                "VALUES (1, 1, 0, 0, 'PAID', 'Ana', '', '', 0, 215000, 215000, 'TRANSFER', 'OP-1', 'Tienda', '', '', '', ?, " +
                "'GRAPHITE', 0, 0, 0, 0)",
            arrayOf(logoPath),
        )
        sqlite.execSQL("INSERT INTO receipt_items (receipt_id, position, name, description, quantity, unit_price) VALUES (1, 0, 'Scooter', '', 1, 215000)")
        if (version >= 2) {
            sqlite.execSQL("INSERT INTO receipt_payments (receipt_id, position, method, amount, reference) VALUES (1, 0, 'TRANSFER', 215000, 'OP-1')")
        }
        if (draft) {
            sqlite.execSQL(
                "INSERT INTO receipts SELECT ${columns(sqlite).joinToString { if (it == "id") "2" else if (it == "number") "NULL" else if (it == "is_draft") "1" else it }} FROM receipts",
            )
        }
        if (counter != null) sqlite.execSQL("INSERT OR REPLACE INTO counters (name, value) VALUES ('receipt_number', $counter)")
        sqlite.version = version
        sqlite.close()
    }

    private fun columns(db: SQLiteDatabase): List<String> =
        db.rawQuery("SELECT * FROM receipts LIMIT 0", null).use { it.columnNames.toList() }
}
