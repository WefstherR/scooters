package cl.recibos.app.data.repository

import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.local.SavedClientEntity
import cl.recibos.app.data.local.SavedProductEntity
import cl.recibos.app.domain.model.ClientInfo
import cl.recibos.app.domain.model.Receipt
import cl.recibos.app.domain.model.SavedClient
import cl.recibos.app.domain.model.SavedProduct
import cl.recibos.app.domain.util.TextMatch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Productos y clientes frecuentes. Se guardan solos al emitir y también se editan a mano. */
class CatalogRepository(
    db: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.catalogDao()

    val products: Flow<List<SavedProduct>> = dao.observeProducts().map { list ->
        list.map { SavedProduct(it.id, it.name, it.description, it.sku, it.unitPrice) }
    }

    val clients: Flow<List<SavedClient>> = dao.observeClients().map { list ->
        list.map { SavedClient(it.id, ClientInfo(it.name, it.phone, it.email, it.rut)) }
    }

    suspend fun save(product: SavedProduct) = dao.saveProduct(
        SavedProductEntity(
            product.id, product.name.trim(), product.description.trim(), product.sku.trim(), product.unitPrice, clock(),
        ),
    )

    suspend fun save(client: SavedClient) = dao.saveClient(
        with(client.info) { SavedClientEntity(client.id, name.trim(), phone.trim(), email.trim(), rut.trim(), clock()) },
    )

    suspend fun deleteProduct(id: Long) = dao.deleteProduct(id)
    suspend fun deleteClient(id: Long) = dao.deleteClient(id)

    /** Guarda lo usado en un comprobante; si ya existía, lo actualiza sin perder datos anteriores. */
    suspend fun remember(receipt: Receipt) {
        receipt.items.filter { it.name.isNotBlank() }.forEach { item ->
            val known = dao.products()
            val match = if (item.sku.isNotBlank()) {
                known.firstOrNull { TextMatch.same(it.sku, item.sku) }
                    ?: known.firstOrNull { it.sku.isBlank() && TextMatch.same(it.name, item.name) }
            } else {
                known.firstOrNull { TextMatch.same(it.name, item.name) }
            }
            save(
                SavedProduct(
                    id = match?.id ?: 0,
                    name = item.name,
                    description = item.description.ifBlank { match?.description.orEmpty() },
                    sku = item.sku.ifBlank { match?.sku.orEmpty() },
                    unitPrice = item.unitPrice,
                ),
            )
        }
        val client = receipt.client
        if (client.name.isBlank()) return
        val known = dao.clients()
        val match = known.firstOrNull { client.rut.isNotBlank() && it.rut == client.rut.trim() }
            ?: known.firstOrNull { TextMatch.same(it.name, client.name) && (it.rut.isBlank() || client.rut.isBlank()) }
        save(
            SavedClient(
                id = match?.id ?: 0,
                info = ClientInfo(
                    name = client.name,
                    phone = client.phone.ifBlank { match?.phone.orEmpty() },
                    email = client.email.ifBlank { match?.email.orEmpty() },
                    rut = client.rut.ifBlank { match?.rut.orEmpty() },
                ),
            ),
        )
    }
}
