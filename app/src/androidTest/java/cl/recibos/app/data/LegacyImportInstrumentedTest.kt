package cl.recibos.app.data

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cl.recibos.app.RecibosApp
import cl.recibos.app.data.legacy.LegacyImporter
import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.repository.ReceiptRepository
import cl.recibos.app.data.repository.SellerRepository
import cl.recibos.app.domain.model.PaymentMethod
import cl.recibos.app.domain.model.PaymentPart
import cl.recibos.app.domain.model.Receipt
import cl.recibos.app.domain.model.ReceiptItem
import cl.recibos.app.domain.model.SellerProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDateTime

/** Ejecuta en un Android real el mismo `run-as … tar` de las instrucciones y lee su resultado. */
@RunWith(AndroidJUnit4::class)
class LegacyImportInstrumentedTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun leeElArchivoQueGeneraAndroid() = runBlocking {
        val source = (context as RecibosApp).container
        source.seller.save(SellerProfile(name = "Movilidad Sur"))
        val draft = Receipt(
            dateTime = LocalDateTime.of(2026, 12, 30, 18, 5),
            items = listOf(ReceiptItem("Scooter", "", 1, 240_000)),
            payments = listOf(PaymentPart(PaymentMethod.TRANSFER)),
        )
        val issued = source.receipts.issue(source.receipts.saveDraft(draft), source.seller.current().toSnapshot())

        val output = InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("run-as ${context.packageName} tar cf - databases files")
        val db = AppDatabase.inMemory(context)
        try {
            val receipts = ReceiptRepository(db)
            val file = File(context.cacheDir, "destino-${System.nanoTime()}.preferences_pb")
            val seller = SellerRepository(PreferenceDataStoreFactory.create { file })
            ParcelFileDescriptor.AutoCloseInputStream(output).use { LegacyImporter(context, receipts, seller).import(it) }
            assertEquals(issued.copy(id = 0), receipts.getByNumber(issued.number!!)!!.copy(id = 0))
            assertEquals("Movilidad Sur", seller.current().name)
        } finally {
            db.close()
        }
    }
}
