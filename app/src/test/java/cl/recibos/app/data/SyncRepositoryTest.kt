package cl.recibos.app.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.repository.CatalogRepository
import cl.recibos.app.data.repository.ReceiptRepository
import cl.recibos.app.data.repository.SellerRepository
import cl.recibos.app.data.sync.GoogleTokens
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
import cl.recibos.app.domain.model.SellerProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SyncRepositoryTest {

    @get:Rule val folder = TemporaryFolder()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val google = FakeGoogle()
    private val phones = mutableListOf<Phone>()
    private var now = 1_800_000_000_000

    /** Un teléfono con su propia base de datos y configuración, y un reloj común que siempre avanza. */
    private inner class Phone(name: String = "") : GoogleTokens {
        val db = AppDatabase.inMemory(context)
        var scheduled = 0
        var token = "token"
        private val file = File(folder.root, "telefono${phones.size}.preferences_pb")
        private val store = PreferenceDataStoreFactory.create { file }
        val seller = SellerRepository(store)
        val receipts: ReceiptRepository = ReceiptRepository(db, clock = { ++now }, onIssuedChanged = { sync.onReceiptsChanged() })
        val sync: SyncRepository = SyncRepository(
            db, SyncSettings(store), receipts, seller, this, CoroutineScope(Dispatchers.IO),
            schedule = { scheduled++ }, hosts = google.hosts, clock = { ++now },
        )

        init {
            phones += this
            if (name.isNotEmpty()) runBlocking { seller.save(SellerProfile(name = name, branding = Branding("VELTRI", "", "www.veltri.cl", "Mira más"))) }
        }

        override suspend fun token(account: String): String = token.also { assertEquals("tienda@ejemplo.cl", account) }
        override suspend fun invalidate(token: String) { this.token = "token" }

        suspend fun status() = sync.status.first()
        suspend fun clients() = receipts.issued().sortedBy { it.number }.map { it.number to it.client.name }

        suspend fun issue(client: String = "Ana Pérez", status: PaymentStatus = PaymentStatus.PAID): Receipt {
            val draft = Receipt(
                dateTime = LocalDateTime.of(2026, 12, 30, 18, 0),
                status = status,
                client = ClientInfo(client, "+56 9 1234 5678", "ana@correo.cl", "12.345.678-5"),
                items = listOf(
                    ReceiptItem("Scooter \"E5\"", "=SUMA(1;1)", 1, 400_000, "VLT-E5"),
                    ReceiptItem("Casco", "", 2, 20_000),
                ),
                discount = 10_000,
                payments = listOf(PaymentPart(PaymentMethod.TRANSFER, 230_000, "OP-9"), PaymentPart(PaymentMethod.CASH, 200_000)),
            )
            return receipts.issue(receipts.saveDraft(draft), seller.current().toSnapshot())
        }
    }

    @After fun tearDown() {
        phones.forEach { it.db.close() }
        google.close()
    }

    @Test fun `al conectar crea la hoja con todo lo emitido`() = runBlocking {
        val phone = Phone("Tienda")
        phone.issue()
        phone.issue("Luis", PaymentStatus.PENDING)
        assertEquals("Sin cuenta no se programa nada", 0, phone.scheduled)

        assertEquals(0, phone.sync.connect("token"))
        assertEquals("tienda@ejemplo.cl", phone.status().account)
        assertEquals("https://docs.google.com/spreadsheets/d/hoja1/edit", phone.status().sheetUrl)
        assertEquals(setOf(1001, 1002), google.books.values.single().keys)
        assertTrue(google.log.hidden)

        val header = google.main.rows.getValue(0)
        val row = google.main.rows.getValue(1)
        fun cell(title: String) = row[header.entries.first { it.value == title }.key]
        assertEquals("0001", cell("N.º"))
        // 30-12-2026 a las 18:00 en el formato de fechas de las hojas de cálculo.
        assertEquals(46386.75, (cell("Fecha") as Number).toDouble(), 1e-9)
        assertEquals("+56 9 1234 5678", cell("Teléfono"))
        assertEquals("Scooter \"E5\"; 2 × Casco", cell("Productos"))
        assertEquals(3, cell("Unidades"))
        assertEquals(430_000, cell("Total"))
        assertEquals(230_000, cell("Transferencia"))
        assertEquals(200_000, cell("Efectivo"))
        assertEquals("OP-9", cell("N.º operación"))
        assertEquals(listOf("Ana Pérez", "Luis"), google.main.column(3))
        savePayloads()
    }

    @Test fun `solo envia cuando hay novedades`() = runBlocking {
        val phone = Phone("Tienda")
        val receipt = phone.issue()
        phone.sync.connect("token")
        assertFalse(phone.status().hasPending)
        val size = google.log.rows.size
        phone.sync.sync()
        assertEquals(size, google.log.rows.size)

        phone.receipts.void(receipt.id)
        assertEquals(1, phone.scheduled)
        assertTrue(phone.status().hasPending)
        phone.sync.sync()
        assertFalse(phone.status().hasPending)
        assertEquals(size + 1, google.log.rows.size)
        assertEquals(listOf("Anulado"), google.main.column(2))
    }

    @Test fun `un telefono nuevo recibe todo al entrar con la misma cuenta`() = runBlocking {
        val first = Phone("Tienda")
        repeat(3) { first.issue("Cliente $it") }
        first.sync.connect("token")

        val second = Phone()
        assertEquals(3, second.sync.connect("token"))
        assertEquals(1, google.books.size)
        (1..3).forEach { assertEquals(first.receipts.getByNumber(it)!!.copy(id = 0), second.receipts.getByNumber(it)!!.copy(id = 0)) }
        assertEquals(first.seller.current(), second.seller.current())
        assertEquals(2, CatalogRepository(second.db).products.first().size)
        assertEquals(4, second.receipts.nextNumber())
    }

    @Test fun `los cambios viajan en ambos sentidos`() = runBlocking {
        val a = Phone("Tienda")
        val b = Phone()
        val one = a.issue("Uno", PaymentStatus.PENDING)
        a.sync.connect("token")
        b.sync.connect("token")

        // B cobra el N.º 1 y emite el 2; A anula nada y solo sincroniza.
        b.receipts.markAsPaid(b.receipts.getByNumber(1)!!.id)
        b.issue("Dos")
        b.sync.sync()
        assertEquals(1, a.sync.sync())
        assertEquals(PaymentStatus.PAID, a.receipts.get(one.id)!!.status)
        assertEquals(listOf(1 to "Uno", 2 to "Dos"), a.clients())

        // A borra y rehace el N.º 2.
        val redo = a.receipts.deleteAndRedo(a.receipts.getByNumber(2)!!.id)
        a.sync.sync()
        b.sync.sync()
        assertEquals(listOf(1 to "Uno"), b.clients())
        a.receipts.saveDraft(a.receipts.get(redo)!!.copy(client = ClientInfo("Dos corregido")))
        a.receipts.issue(redo, a.seller.current().toSnapshot())
        a.sync.sync()
        b.sync.sync()
        assertEquals(listOf(1 to "Uno", 2 to "Dos corregido"), b.clients())
        assertEquals(listOf("Uno", "Dos corregido"), google.main.column(3))
    }

    @Test fun `antes de emitir trae los numeros usados en otro telefono`() = runBlocking {
        val a = Phone("Tienda")
        val b = Phone("Tienda")
        a.sync.connect("token")
        b.sync.connect("token")
        a.issue("En A")
        a.sync.sync()
        b.sync.refreshNumbers()
        assertEquals(2, b.issue("En B").number)

        google.close()
        b.sync.refreshNumbers()
        assertEquals("Sin internet se emite igual", 3, b.issue("Sin conexión").number)
    }

    @Test fun `el mismo numero emitido sin conexion se avisa y se resuelve rehaciendo uno`() = runBlocking {
        val a = Phone("Tienda")
        val b = Phone("Tienda")
        a.sync.connect("token")
        b.sync.connect("token")
        a.issue("En A")
        b.issue("En B")
        a.sync.sync()
        b.sync.sync()
        a.sync.sync()
        assertEquals(listOf(1 to "En A"), a.clients())
        assertEquals(listOf(1 to "En B"), b.clients())
        assertTrue(a.status().problem!!.contains("0001"))
        assertTrue(b.status().problem!!.contains("Borrar y rehacer"))

        val redo = b.receipts.deleteAndRedo(b.receipts.getByNumber(1)!!.id)
        b.sync.refreshNumbers()
        assertEquals(2, b.receipts.issue(redo, b.seller.current().toSnapshot()).number)
        b.sync.sync()
        a.sync.sync()
        val expected = listOf(1 to "En A", 2 to "En B")
        assertEquals(expected, a.clients())
        assertEquals(expected, b.clients())
        assertNull(a.status().problem)
        assertNull(b.status().problem)
    }

    @Test fun `dos telefonos que envian a la vez no se pisan`() = runBlocking {
        val a = Phone("Tienda")
        val b = Phone("Tienda")
        a.issue("Uno")
        a.sync.connect("token")
        b.sync.connect("token")
        b.issue("Dos")
        a.receipts.void(a.receipts.getByNumber(1)!!.id)
        google.afterRead = {
            google.afterRead = {}
            runBlocking { b.sync.sync() }
        }
        a.sync.sync()
        a.sync.sync()
        b.sync.sync()
        assertEquals(a.receipts.issued().map { it.copy(id = 0) }, b.receipts.issued().map { it.copy(id = 0) })
        assertEquals(listOf("Uno", "Dos"), google.main.column(3))
        assertEquals("Anulado", google.main.column(2).first())
    }

    @Test fun `la vista crece y repone lo que el usuario borre`() = runBlocking {
        val phone = Phone("Tienda")
        repeat(205) { phone.issue("Cliente $it") }
        phone.sync.connect("token")
        assertEquals(205, google.main.column(0).size)
        google.books.values.first().remove(1001)
        phone.sync.sync()
        assertEquals(205, google.main.column(0).size)
        // Si borra el archivo completo, se crea otro con todo.
        google.books.clear()
        phone.sync.sync()
        assertEquals(205, google.main.column(0).size)
    }

    @Test fun `explica los problemas y distingue los pasajeros`() = runBlocking {
        val phone = Phone("Tienda")
        phone.issue()
        phone.sync.connect("token")
        phone.token = "vencido"
        phone.sync.sync()
        assertEquals("Renueva solo el permiso vencido", "token", phone.token)

        google.override = 503 to ""
        expectError("reintentará", retryable = true) { phone.sync.sync() }
        google.override = 403 to """{"error":{"status":"PERMISSION_DENIED","details":[{"reason":"SERVICE_DISABLED"}]}}"""
        expectError("Google Sheets API") { phone.sync.sync() }
        assertTrue(phone.status().problem!!.contains("Google Sheets API"))
        google.override = null
        phone.sync.sync()
        assertNull(phone.status().problem)

        google.close()
        expectError("Sin conexión", retryable = true) { phone.sync.sync() }
        assertNull("Un corte de internet no es una alarma", phone.status().problem)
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

    /** Deja los pedidos enviados para compararlos con la documentación oficial de las API. */
    private fun savePayloads() = File("build/sync-samples/google.json").run {
        parentFile?.mkdirs()
        writeText(JSONArray(google.requests.map { (path, body) -> JSONObject().put("path", path).put("body", body) }).toString(2))
    }
}
