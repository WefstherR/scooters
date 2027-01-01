package cl.recibos.app.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.recibos.app.data.legacy.ImportResult
import cl.recibos.app.data.legacy.LegacyImporter
import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.repository.ReceiptRepository
import cl.recibos.app.data.repository.SellerRepository
import cl.recibos.app.domain.model.SellerProfile
import cl.recibos.app.domain.model.SellerSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** Traslado desde cada versión anterior, con un .tar real que contiene sus archivos. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LegacyImporterTest {

    @get:Rule val folder = TemporaryFolder()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = AppDatabase.inMemory(context)
    private val receipts = ReceiptRepository(db)
    private val seller = SellerRepository(PreferenceDataStoreFactory.create { File(folder.root, "nueva.preferences_pb") })
    private val importer = LegacyImporter(context, receipts, seller)

    @After fun tearDown() = db.close()

    @Test fun `trae los datos de la version 1`() = checkImport(1)
    @Test fun `trae los datos de la version 2`() = checkImport(2)
    @Test fun `trae los datos de la version 3`() = checkImport(3)

    private fun checkImport(version: Int) = runBlocking {
        val tar = oldAppArchive(version)
        assertEquals(ImportResult(issued = 1, drafts = 1), tar.inputStream().use { importer.import(it) })

        val receipt = receipts.getByNumber(1)!!
        assertEquals("Ana", receipt.client.name)
        assertEquals(215_000, receipt.totals.total)
        val logo = File(receipt.seller.logoPath!!)
        assertEquals(File(context.filesDir, "logos"), logo.parentFile)
        assertEquals("logo", logo.readText())
        assertEquals("Tienda", seller.current().name)
        assertEquals(logo.absolutePath, seller.current().logoPath)
        // El contador antiguo iba en 7 (hubo números posteriores borrados): la numeración continúa.
        assertEquals(8, receipts.nextNumber())

        assertEquals(ImportResult(0, 0), tar.inputStream().use { importer.import(it) })
        assertFalse(File(context.cacheDir, "app-anterior").exists())
    }

    @Test fun `no importa nada si el numero ya es de otro comprobante`() = runBlocking {
        val tar = oldAppArchive(3)
        tar.inputStream().use { importer.import(it) }
        val redo = receipts.deleteAndRedo(receipts.getByNumber(1)!!.id)
        receipts.issue(redo, SellerSnapshot("Otra"))
        try {
            tar.inputStream().use { importer.import(it) }
            fail("Debió rechazarlo")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("N.º 0001"))
        }
        assertEquals("Otra", receipts.getByNumber(1)!!.seller.name)
    }

    @Test fun `rechaza un archivo cualquiera`() = runBlocking {
        try {
            ByteArray(2_000) { 7 }.inputStream().use { importer.import(it) }
            fail("Debió rechazarlo")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("copia válida"))
        }
    }

    private suspend fun oldAppArchive(version: Int): File {
        val root = folder.newFolder("antigua")
        val logo = File(root, "files/logos/logo_123.png").apply { parentFile!!.mkdirs(); writeText("logo") }
        val oldLogoPath = "/data/user/0/cl.recibos.app/files/logos/${logo.name}"
        File(root, "databases").mkdirs()
        OldDatabase.create(File(root, "databases/recibos.db"), version, logoPath = oldLogoPath, draft = true, counter = 7)
        File(root, "files/datastore").mkdirs()
        val job = Job()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            File(root, "files/datastore/seller.preferences_pb")
        }
        SellerRepository(store).save(SellerProfile(name = "Tienda", logoPath = oldLogoPath))
        job.cancelAndJoin()
        val tar = File(folder.root, "recibos-anterior.tar")
        val exit = ProcessBuilder("tar", "cf", tar.path, "databases", "files").directory(root).start().waitFor()
        assertEquals(0, exit)
        return tar
    }
}
