package cl.recibos.app.domain.model

/** Producto guardado para rellenar el formulario con un toque. */
data class SavedProduct(
    val id: Long = 0,
    val name: String,
    val description: String = "",
    val sku: String = "",
    val unitPrice: Long = 0,
)

/** Cliente guardado para rellenar el formulario con un toque. */
data class SavedClient(
    val id: Long = 0,
    val info: ClientInfo,
)
