package cl.recibos.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Migraciones de la base de datos: conservan todos los comprobantes existentes. */
object Migrations {

    /**
     * v1 → v2: RUT del cliente, número reservado (borrar y rehacer) y tabla de medios de pago.
     * Cada comprobante existente pasa a tener un único medio de pago por el total.
     */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `receipts` ADD COLUMN `client_rut` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `receipts` ADD COLUMN `reserved_number` INTEGER")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `receipt_payments` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `receipt_id` INTEGER NOT NULL, " +
                    "`position` INTEGER NOT NULL, `method` TEXT NOT NULL, `amount` INTEGER NOT NULL, " +
                    "`reference` TEXT NOT NULL, FOREIGN KEY(`receipt_id`) REFERENCES `receipts`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_receipt_payments_receipt_id` ON `receipt_payments` (`receipt_id`)")
            db.execSQL(
                "INSERT INTO `receipt_payments` (`receipt_id`, `position`, `method`, `amount`, `reference`) " +
                    "SELECT `id`, 0, `payment_method`, `total`, `payment_reference` FROM `receipts`",
            )
        }
    }

    /** v2 → v3: SKU del producto y hoja de marca (web, frase y llamado). */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `receipt_items` ADD COLUMN `sku` TEXT NOT NULL DEFAULT ''")
            listOf("brand_name", "brand_tagline", "brand_website", "brand_cta").forEach { column ->
                db.execSQL("ALTER TABLE `receipts` ADD COLUMN `$column` TEXT NOT NULL DEFAULT ''")
            }
        }
    }

    /**
     * v3 → v4: productos y clientes guardados (se llenan con lo ya emitido, usando el dato más
     * reciente de cada uno) y cola de envío a Google Sheets.
     */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `saved_products` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT NOT NULL, `description` TEXT NOT NULL, `sku` TEXT NOT NULL, " +
                    "`unit_price` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `saved_clients` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT NOT NULL, `phone` TEXT NOT NULL, `email` TEXT NOT NULL, `rut` TEXT NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `sync_pending` (`number` INTEGER NOT NULL, `revision` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`number`))",
            )
            db.execSQL(
                "INSERT INTO `saved_products` (`name`, `description`, `sku`, `unit_price`, `updated_at`) " +
                    "SELECT i.`name`, i.`description`, i.`sku`, i.`unit_price`, MAX(r.`updated_at`) " +
                    "FROM `receipt_items` i JOIN `receipts` r ON r.`id` = i.`receipt_id` " +
                    "WHERE r.`is_draft` = 0 AND i.`name` != '' " +
                    "GROUP BY CASE WHEN i.`sku` != '' THEN 's' || lower(i.`sku`) ELSE 'n' || lower(i.`name`) END",
            )
            db.execSQL(
                "INSERT INTO `saved_clients` (`name`, `phone`, `email`, `rut`, `updated_at`) " +
                    "SELECT `client_name`, `client_phone`, `client_email`, `client_rut`, MAX(`updated_at`) " +
                    "FROM `receipts` WHERE `is_draft` = 0 AND `client_name` != '' " +
                    "GROUP BY CASE WHEN `client_rut` != '' THEN 'r' || `client_rut` ELSE 'n' || lower(`client_name`) END",
            )
        }
    }

    /** v4 → v5: la sincronización con la cuenta de Google solo necesita recordar los borrados. */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP TABLE IF EXISTS `sync_pending`")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `sync_deleted` (`number` INTEGER NOT NULL, `issued_at` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`number`, `issued_at`))",
            )
        }
    }

    val ALL = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
}
