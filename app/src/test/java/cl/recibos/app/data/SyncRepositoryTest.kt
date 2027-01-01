package cl.recibos.app.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.repository.CatalogRepository
import cl.recibos.app.data.repository.ReceiptRepository
import cl.recibos.app.data.sync.ConnectResult
import cl.recibos.app.data.sync.SheetClient
import cl.recibos.app.data.sync.SyncException
import cl.recibos.app.data.sync.SyncRepository
import cl.recibos.app.data.sync.SyncSettings
import cl.recibos.app.domain.model.Branding
import cl.recibos.app.domain.model.ClientInfo
import cl.recibos.app.domain.model.PaymentMethod
import cl.recibos.app.domain.model.PaymentPart
import cl.recibos.app.domain.model.PaymentStatus
import cl.recibos.app.domain.model.Receipt
import cl.recibos.app.domain.model.ReceiptItem
import cl.recibos.app.domain.model.SellerSnapshot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.net.URL
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SyncRepositoryTest {

    @get:Rule val folder = TemporaryFolder()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = FakeSheetServer(KEY)
    private val phones = mutableListOf<Phone>()
    private val phone by lazy { Phone() }

    /** Un teléfono con su propia base de datos y configuración. */
    private inner class Phone {
        val db = AppDatabase.inMemory(context)
        var scheduled = 0
        val receipts: ReceiptRepository = ReceiptRepository(db, onIssuedChanged = { sync.onReceiptsChanged() })
        val catalog = CatalogRepository(db)
        private val file = File(folder.root, "sync${phones.size}.preferences_pb")
        val sync: SyncRepository = SyncRepository(
            db, SyncSettings(PreferenceDataStoreFactory.create { file }), receipts, schedule = { scheduled++ },
            clientFor = { object : SheetClient(it) { override fun isTrusted(url: URL) = url.host == "localhost" } },
        )

        init { phones += this }

        suspend fun issue(client: String = "Ana Pérez", status: PaymentStatus = PaymentStatus.PAID): Receipt {
            val draft = Receipt(
                dateTime = LocalDateTime.of(2026, 12, 30, 18, 5),
                status = status,
                client = ClientInfo(client, "+56 9 1234 5678", "ana@correo.cl", "12.345.678-5"),
                items = listOf(
                    ReceiptItem("Scooter \"E5\"", "=SUMA(1;1)", 1, 400_000, "VLT-E5"),
                    ReceiptItem("Casco", "", 2, 20_000),
                ),
                discount = 10_000,
                payments = listOf(PaymentPart(PaymentMethod.TRANSFER, 230_000, "OP-9"), PaymentPart(PaymentMethod.CASH, 200_000)),
            )
            return receipts.issue(receipts.saveDraft(draft), SellerSnapshot("VELTRI", branding = Branding("VELTRI", "", "www.veltri.cl", "Mira más")))
        }
    }

    @After fun tearDown() {
        phones.forEach { it.db.close() }
        server.close()
    }

    @Test fun `al conectar envia lo emitido y luego solo los cambios`() = runBlocking {
        val first = phone.issue()
        phone.issue("Luis", PaymentStatus.PENDING)
        assertEquals("Sin hoja conectada no se programa nada", 0, phone.scheduled)

        assertEquals(ConnectResult.Connected, phone.sync.connect(server.url, KEY))
        assertEquals(1, phone.scheduled)
        phone.sync.push()
        assertEquals(listOf(1, 2), server.rows.keys.toList())
        assertEquals(0, phone.sync.status.first().pending)
        assertNotNull(phone.sync.status.first().config.lastSyncAt)
        savePayload("guardar")

        phone.receipts.void(first.id)
        assertEquals(2, phone.scheduled)
        phone.sync.push()
        val sent = server.requests.last().getJSONArray("guardar")
        assertEquals(1, sent.length())
        assertEquals("Anulado", sent.getJSONObject(0).getJSONObject("fila").getString("estado"))
    }

    @Test fun `borrar y rehacer quita la fila y luego la repone`() = runBlocking {
        val receipt = phone.issue()
        phone.sync.connect(server.url, KEY)
        phone.sync.push()
        val draft = phone.receipts.deleteAndRedo(receipt.id)
        phone.sync.push()
        assertTrue(server.rows.isEmpty())
        phone.receipts.issue(draft, SellerSnapshot("VELTRI"))
        phone.sync.push()
        assertEquals(setOf(1), server.rows.keys)
    }

    @Test fun `otro telefono recupera los comprobantes identicos y toma la hoja`() = runBlocking {
        val originals = List(5) { phone.issue("Cliente $it") }
        phone.receipts.void(originals[1].id)
        phone.sync.connect(server.url, KEY)
        phone.sync.push()

        val other = Phone()
        assertEquals(ConnectResult.HasBackup(5), other.sync.connect(server.url, KEY))
        assertFalse(other.sync.status.first().config.isConnected)
        assertEquals(5, other.sync.restoreAndConnect(server.url, KEY))
        (1..5).forEach { number ->
            assertEquals(phone.receipts.getByNumber(number)!!.copy(id = 0), other.receipts.getByNumber(number)!!.copy(id = 0))
        }
        assertEquals(6, other.receipts.nextNumber())
        assertEquals(2, other.catalog.products.first().size)
        other.sync.push()
        assertEquals("Recuperar otra vez no duplica", 0, other.sync.restoreAndConnect(server.url, KEY))

        // El teléfono anterior ya no puede pisar los números del nuevo.
        phone.issue()
        expectError("otro teléfono", retryable = false) { phone.sync.push() }
        assertNotNull(phone.sync.status.first().config.lastError)
        assertEquals(1, phone.sync.status.first().pending)
    }

    @Test fun `no mezcla comprobantes distintos con el mismo numero`() = runBlocking {
        phone.issue()
        phone.sync.connect(server.url, KEY)
        phone.sync.push()
        val other = Phone()
        Thread.sleep(5)
        other.issue("Otra persona")
        try {
            other.sync.restoreAndConnect(server.url, KEY)
            fail("Debió rechazarlo")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("N.º 0001"))
        }
        assertEquals("Otra persona", other.receipts.getByNumber(1)!!.client.name)
        assertFalse(other.sync.status.first().config.isConnected)
    }

    @Test fun `un cambio hecho durante el envio sigue pendiente`() = runBlocking {
        val receipt = phone.issue(status = PaymentStatus.PENDING)
        phone.sync.connect(server.url, KEY)
        var changed = false
        server.onSave = {
            if (!changed) {
                changed = true
                runBlocking { phone.receipts.markAsPaid(receipt.id) }
            }
        }
        phone.sync.push()
        assertEquals(2, server.requests.count { it.getString("accion") == "guardar" })
        assertTrue(server.rows.getValue(1).contains("PAID"))
    }

    @Test fun `explica los problemas de conexion`() = runBlocking {
        expectError("clave") { phone.sync.connect(server.url, "OTRA") }
        server.override = "302 Found\r\nLocation: https://accounts.google.com/signin"
        expectError("Cualquier persona") { phone.sync.connect(server.url, KEY) }
        server.override = "200 OK"
        expectError("Cualquier persona") { phone.sync.connect(server.url, KEY) }
        server.override = "302 Found\r\nLocation: https://ejemplo.com/"
        expectError("Cualquier persona") { phone.sync.connect(server.url, KEY) }
        server.override = "503 Service Unavailable"
        expectError("reintentará", retryable = true) { phone.sync.connect(server.url, KEY) }
        server.override = null

        phone.issue()
        phone.sync.connect(server.url, KEY)
        server.close()
        expectError("reintentará", retryable = true) { phone.sync.push() }
        assertEquals(1, phone.sync.status.first().pending)
        assertNull("Un corte de internet no es una alarma", phone.sync.status.first().config.lastError)
    }

    @Test fun `valida la direccion pegada`() {
        assertNull(SheetClient.endpointError("https://script.google.com/macros/s/AKfy-c_b1/exec"))
        assertNull(SheetClient.endpointError("https://script.google.com/a/macros/veltri.cl/s/AKfy-c_b1/exec"))
        assertTrue(SheetClient.endpointError("https://script.google.com/macros/s/AKfy/dev")!!.contains("/exec"))
        assertTrue(SheetClient.endpointError("https://docs.google.com/spreadsheets/d/1/edit")!!.contains("hoja"))
        assertNotNull(SheetClient.endpointError("http://script.google.com/macros/s/AKfy/exec"))
        assertNotNull(SheetClient.endpointError("https://script.google.com.malo.cl/macros/s/AKfy/exec"))
    }

    private suspend fun expectError(text: String, retryable: Boolean = false, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: SyncException) {
            assertTrue(e.message, e.message!!.contains(text))
            assertEquals(retryable, e.retryable)
            return
        }
        fail("Se esperaba un error con «$text»")
    }

    /** Deja los pedidos reales para probar con ellos el código de la hoja (google-sheets.test.js). */
    private fun savePayload(name: String) = File("build/sync-samples/$name.json").run {
        parentFile?.mkdirs()
        writeText(JSONArray(server.requests.toList()).toString(2))
    }

    private companion object {
        const val KEY = "ABCDE-FGHJK"
    }
}
