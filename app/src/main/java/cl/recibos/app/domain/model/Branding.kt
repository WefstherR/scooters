package cl.recibos.app.domain.model

import cl.recibos.app.domain.util.WebAddress

/**
 * Marca del vendedor que acompaña al comprobante: segunda hoja del PDF y franja final del PNG.
 * El código QR se genera en el teléfono a partir de [website].
 */
data class Branding(
    val name: String = "",
    val tagline: String = "",
    val website: String = "",
    val callToAction: String = "",
) {
    /** Dirección completa que abre el QR, o null si no hay una web válida. */
    val url: String? get() = WebAddress.toUrl(website)

    val isVisible: Boolean get() = url != null

    fun trimmed() = Branding(name.trim(), tagline.trim(), website.trim(), callToAction.trim())

    companion object {
        const val MAX_NAME = 30
        const val MAX_TAGLINE = 80
        const val MAX_WEBSITE = 120
        const val MAX_CTA = 60

        /** Valores iniciales; todos se editan en Configuración. */
        val DEFAULT = Branding(
            name = "VELTRI",
            tagline = "Tu scooter eléctrico, simple de comprar.",
            website = "www.veltri.cl",
            callToAction = "Puedes ver más modelos aquí.",
        )
    }
}
