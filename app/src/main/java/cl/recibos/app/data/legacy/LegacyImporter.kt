package cl.recibos.app.data.legacy

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.local.Migrations
import cl.recibos.app.data.local.toDomain
import cl.recibos.app.data.repository.ReceiptRepository
import cl.recibos.app.data.repository.SellerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

data class ImportResult(val issued: Int, val drafts: Int)

/**
 * Trae los datos de la app «Recibos» anterior, que por su firma no puede actualizarse. Recibe el
 * .tar creado con adb (ver README): base de datos, logos y datos del vendedor. Trabaja sobre una
 * copia, así que la app anterior y el archivo quedan intactos.
 */
class LegacyImporter(
    private val context: Context,
    private val receipts: ReceiptRepository,
    private val seller: SellerRepository,
) {
    suspend fun import(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: error("No se pudo abrir el archivo.")
        input.use { import(it) }
    }

    suspend fun import(input: InputStream): ImportResult = withContext(Dispatchers.IO) {
        val work = File(context.cacheDir, "app-anterior").apply { deleteRecursively(); mkdirs() }
        try {
            extract(input, work)
            val database = File(work, DB)
            require(database.exists()) { "El archivo no contiene los comprobantes de la app anterior." }
            val logos = copyLogos(work)
            val result = importReceipts(database, logos)
            importSeller(work, logos)
            result
        } finally {
            work.deleteRecursively()
        }
    }

    /** Extrae solo los archivos conocidos, con nombres fijos: una ruta extraña nunca sale de [work]. */
    private fun extract(input: InputStream, work: File) = TarReader.read(input, MAX_FILE) { path, content ->
        val clean = path.removePrefix("./")
        val name = clean.substringAfterLast('/')
        val target = when {
            // El índice -shm no se copia: SQLite lo reconstruye a partir del -wal.
            clean == "databases/$DB" || clean == "databases/$DB-wal" -> name
            clean == "files/datastore/$SELLER" -> SELLER
            clean == "files/logos/$name" && LOGO_NAME.matches(name) -> "logos/$name"
            else -> null
        }
        if (target != null) File(work, target).apply { parentFile?.mkdirs() }.writeBytes(content)
    }

    /** Copia los logos al almacenamiento de esta app. Devuelve nombre → ruta nueva. */
    private fun copyLogos(work: File): Map<String, String> {
        val destination = File(context.filesDir, "logos").apply { mkdirs() }
        return File(work, "logos").listFiles().orEmpty().associate { logo ->
            val copy = File(destination, logo.name)
            if (!copy.exists()) logo.copyTo(copy)
            logo.name to copy.absolutePath
        }
    }

    private suspend fun importReceipts(database: File, logos: Map<String, String>): ImportResult {
        // Room aplica las migraciones, así que sirve cualquier versión anterior de la app.
        val old = Room.databaseBuilder(context, AppDatabase::class.java, database.absolutePath)
            .addMigrations(*Migrations.ALL)
            .build()
        val (all, counter) = try {
            old.receiptDao().getAll().map { it.toDomain() } to (old.receiptDao().getCounter(ReceiptRepository.COUNTER_NAME) ?: 0)
        } finally {
            old.close()
        }
        val (drafts, issued) = all.partition { it.isDraft }
        val added = receipts.import(
            issued.map { it.copy(seller = it.seller.copy(logoPath = relocate(it.seller.logoPath, logos))) },
        )
        // Si se importa dos veces, los borradores no se duplican.
        val newDrafts = if (added > 0 || issued.isEmpty()) drafts else emptyList()
        newDrafts.forEach { receipts.saveDraft(it.copy(id = 0)) }
        receipts.raiseNumberingTo(counter)
        return ImportResult(added, newDrafts.size)
    }

    private suspend fun importSeller(work: File, logos: Map<String, String>) {
        val file = File(work, SELLER)
        if (!file.exists() || seller.current().isConfigured) return
        val job = Job()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        try {
            val profile = SellerRepository(store).current()
            seller.save(profile.copy(logoPath = relocate(profile.logoPath, logos)))
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun relocate(path: String?, logos: Map<String, String>): String? = path?.let { logos[File(it).name] }

    private companion object {
        const val DB = AppDatabase.DB_NAME
        const val SELLER = "seller.preferences_pb"
        const val MAX_FILE = 200L * 1024 * 1024
        val LOGO_NAME = Regex("logo_\\d+\\.png")
    }
}
