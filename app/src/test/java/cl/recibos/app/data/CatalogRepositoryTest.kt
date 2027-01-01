package cl.recibos.app.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.repository.CatalogRepository
import cl.recibos.app.domain.model.ClientInfo
import cl.recibos.app.domain.model.Receipt
import cl.recibos.app.domain.model.ReceiptItem
import cl.recibos.app.domain.util.TextMatch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CatalogRepositoryTest {

    private val db = AppDatabase.inMemory(ApplicationProvider.getApplicationContext())
    private var now = 0L
    private val catalog = CatalogRepository(db) { ++now }

    @After fun tearDown() = db.close()

    private suspend fun sell(item: ReceiptItem, client: ClientInfo = ClientInfo()) =
        catalog.remember(Receipt(dateTime = LocalDateTime.of(2026, 12, 1, 10, 0), items = listOf(item), client = client))

    @Test fun `el mismo producto se actualiza sin perder datos`() = runBlocking {
        sell(ReceiptItem("Scooter Eléctrico", "45 km/h", 1, 300_000))
        sell(ReceiptItem("scooter electrico", "", 1, 280_000, "VLT-1"))
        val product = catalog.products.first().single()
        assertEquals("45 km/h", product.description)
        assertEquals("VLT-1", product.sku)
        assertEquals(280_000, product.unitPrice)
    }

    @Test fun `mismo nombre con otro SKU es otro producto`() = runBlocking {
        sell(ReceiptItem("Scooter", "", 1, 1, "A"))
        sell(ReceiptItem("Scooter", "", 1, 2, "B"))
        assertEquals(listOf("B", "A"), catalog.products.first().map { it.sku })
    }

    @Test fun `los clientes se reconocen por RUT o nombre`() = runBlocking {
        val item = ReceiptItem("Casco", "", 1, 1)
        sell(item, ClientInfo("Ana Pérez", "+56 9 1", "", ""))
        sell(item, ClientInfo("ana perez", "", "ana@correo.cl", "12.345.678-5"))
        sell(item, ClientInfo("Ana P. Soto", "", "", "12.345.678-5"))
        sell(item, ClientInfo("Ana P. Soto", "", "", "11.111.111-1"))
        sell(item)
        val clients = catalog.clients.first()
        assertEquals(2, clients.size)
        assertEquals(ClientInfo("Ana P. Soto", "+56 9 1", "ana@correo.cl", "12.345.678-5"), clients.last().info)
    }

    @Test fun `busca por palabras sin tildes`() {
        assertTrue(TextMatch.matches("electrico e5", "Scooter Eléctrico E5MAX"))
        assertFalse(TextMatch.matches("electrico m2", "Scooter Eléctrico E5MAX"))
    }
}
