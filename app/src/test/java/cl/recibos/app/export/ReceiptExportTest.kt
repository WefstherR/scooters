package cl.recibos.app.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.recibos.app.domain.model.Branding
import cl.recibos.app.domain.model.ClientInfo
import cl.recibos.app.domain.model.PaymentMethod
import cl.recibos.app.domain.model.PaymentPart
import cl.recibos.app.domain.model.PaymentStatus
import cl.recibos.app.domain.model.Receipt
import cl.recibos.app.domain.model.ReceiptAccent
import cl.recibos.app.domain.model.ReceiptItem
import cl.recibos.app.domain.model.SellerSnapshot
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
/**
 * Pruebas de exportación en el computador. La generación de PDF usa el motor nativo de Android,
 * que Robolectric no implementa; esas pruebas están en androidTest/ReceiptPdfInstrumentedTest.
 */
class ReceiptExportTest {

    private val exporter = ReceiptExporter(ApplicationProvider.getApplicationContext())

    private fun sample(status: PaymentStatus = PaymentStatus.PAID, items: Int = 1, discount: Long = 0) = Receipt(
        number = 1,
        isDraft = false,
        dateTime = LocalDateTime.of(2026, 11, 23, 15, 42),
        status = status,
        client = ClientInfo(name = "Camila Rojas", rut = "12.345.678-5"),
        items = List(items) { i ->
            if (i == 0) ReceiptItem("Scooter eléctrico", "Modelo E9", 1, 215_000)
            else ReceiptItem("Accesorio $i", "Casco · talla M", 2, 12_990)
        },
        discount = discount,
        payments = listOf(PaymentPart(PaymentMethod.TRANSFER, reference = "OP-48213")),
        seller = SellerSnapshot(
            name = "Movilidad Sur",
            phone = "+56 9 8765 4321",
            email = "ventas@movilidadsur.cl",
            thanksMessage = "¡Gracias por tu compra!",
            accent = ReceiptAccent.NAVY,
        ),
    )

    @Test fun `nombre de archivo segun numero y fecha`() {
        assertEquals("RECIBO-0001-20261123.pdf", exporter.fileName(sample(), ExportFormat.PDF))
        assertEquals("RECIBO-0001-20261123.png", exporter.fileName(sample(), ExportFormat.PNG))
    }

    @Test fun `genera PNG de alta resolucion`() {
        val out = ByteArrayOutputStream()
        exporter.write(sample(), ExportFormat.PNG, out)
        val bytes = out.toByteArray()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        assertEquals(ReceiptRenderer.PNG_WIDTH_PX, bounds.outWidth)
        assertTrue("alto adaptado al contenido", bounds.outHeight > 1000)
        saveSample("muestra-pagado.png", bytes)
    }

    @Test fun `la imagen crece con la cantidad de productos`() {
        fun height(r: Receipt): Int {
            val out = ByteArrayOutputStream()
            exporter.write(r, ExportFormat.PNG, out)
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(out.toByteArray(), 0, out.size(), opts)
            return opts.outHeight
        }
        assertTrue(height(sample(items = 6)) > height(sample(items = 1)))
    }

    @Test fun `PDF con muchos productos se divide en paginas sin cortar filas`() {
        val renderer = ReceiptRenderer()
        val layout = renderer.layout(sample(items = 30))
        val pages = renderer.paginate(layout)
        assertTrue(pages.size > 1)
        assertEquals(layout.blocks.size, pages.sumOf { it.size })
        // Ninguna página excede el alto útil de A5.
        val usable = ReceiptRenderer.PAGE_HEIGHT - 2 * ReceiptRenderer.MARGIN - ReceiptRenderer.PAGE_FOOTER
        pages.forEach { page -> assertTrue(page.sumOf { it.height.toDouble() } <= usable) }
    }

    @Test fun `muestras de pendiente y anulado`() {
        listOf(PaymentStatus.PENDING to "muestra-pendiente.png", PaymentStatus.VOID to "muestra-anulado.png").forEach { (status, name) ->
            val out = ByteArrayOutputStream()
            exporter.write(sample(status = status, items = 3, discount = 10_000), ExportFormat.PNG, out)
            assertTrue(out.size() > 0)
            saveSample(name, out.toByteArray())
        }
    }

    @Test fun `exportar a cache para compartir no depende del registro`() = runBlocking {
        val file = exporter.exportToCache(sample(), ExportFormat.PNG)
        assertTrue(file.exists() && file.length() > 0)
        assertEquals("RECIBO-0001-20261123.png", file.name)
        // Exportar de nuevo reemplaza el archivo, no crea duplicados.
        val again = exporter.exportToCache(sample(), ExportFormat.PNG)
        assertEquals(file.absolutePath, again.absolutePath)
        assertEquals(1, file.parentFile!!.listFiles()!!.count { it.name.startsWith("RECIBO-0001") && it.extension == "png" })
    }

    @Test fun `muestra con pago dividido en dos medios`() {
        val split = sample(items = 1).copy(
            payments = listOf(
                PaymentPart(PaymentMethod.TRANSFER, 150_000, "OP-48213"),
                PaymentPart(PaymentMethod.CASH, 65_000),
            ),
        )
        val renderer = ReceiptRenderer()
        val single = renderer.layout(sample()).contentHeight
        assertTrue("el detalle de pago agrega filas", renderer.layout(split).contentHeight > single)
        val out = ByteArrayOutputStream()
        exporter.write(split, ExportFormat.PNG, out)
        saveSample("muestra-pago-dividido.png", out.toByteArray())
    }

    private val branding = Branding.DEFAULT

    /** El caso difícil: títulos, descripciones y SKU al máximo que permite el formulario. */
    private fun longSample(items: Int) = sample(discount = 10_000).copy(
        client = ClientInfo(name = "María Fernanda de los Ángeles Valenzuela Etcheverry", rut = "12.345.678-5"),
        items = List(items) {
            ReceiptItem(
                name = "Scooter Eléctrico con Asiento y Bolso Alto Rendimiento 45km/h Doble Suspensión Hidráulica Ruedas Todoterreno 10 pulgadas".take(120),
                description = "Color negro mate, batería 48V 15Ah, incluye cargador, bolso delantero, candado y manual en español".take(120),
                quantity = 1,
                unitPrice = 389_990,
                sku = "VLT-EM4-45KMH-ASIENTO-BOLSO-NEGRO-2026XL",
            )
        },
        payments = listOf(
            PaymentPart(PaymentMethod.TRANSFER, 200_000, "OP-48213-99812"),
            PaymentPart(PaymentMethod.CASH, 100_000),
            PaymentPart(PaymentMethod.PAYMENT_LINK, 389_990L * items - 310_000, "MP-1188273645"),
        ),
    ).let { it.copy(seller = it.seller.copy(branding = branding)) }

    private fun png(receipt: Receipt): ByteArray =
        ByteArrayOutputStream().also { exporter.write(receipt, ExportFormat.PNG, it) }.toByteArray()

    private fun decodeQr(bitmap: Bitmap): String {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
    }

    @Test fun `titulos y sku largos caben en una sola hoja`() {
        val renderer = ReceiptRenderer()
        (1..3).forEach { count ->
            val layout = renderer.layout(longSample(count))
            assertEquals("$count productos con textos largos", 1, renderer.paginate(layout).size)
            assertTrue(layout.contentHeight <= ReceiptRenderer.FIRST_PAGE_HEIGHT)
        }
        saveSample("muestra-textos-largos-1.png", png(longSample(1)))
        saveSample("muestra-textos-largos-3.png", png(longSample(3)))
    }

    @Test fun `un comprobante corto no se compacta`() {
        val renderer = ReceiptRenderer()
        val one = renderer.layout(sample()).contentHeight
        val two = renderer.layout(sample(items = 2)).contentHeight
        assertTrue("caben holgados en la hoja", one < two && two <= ReceiptRenderer.FIRST_PAGE_HEIGHT)
    }

    @Test fun `el QR de la imagen y de la hoja abre la web configurada`() {
        val receipt = sample().let { it.copy(seller = it.seller.copy(branding = branding)) }
        val bytes = png(receipt)
        saveSample("muestra-con-web.png", bytes)
        assertEquals("https://www.veltri.cl", decodeQr(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)))

        val sheet = ReceiptRenderer(BrandSheet.create(ApplicationProvider.getApplicationContext())).renderBrandSheet(branding, 1260)
        assertEquals("https://www.veltri.cl", decodeQr(sheet))
        saveSample("muestra-hoja-web.png", ByteArrayOutputStream().also { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
    }

    @Test fun `la hoja soporta textos al maximo y una web larga`() {
        val extreme = Branding(
            name = "M".repeat(Branding.MAX_NAME),
            tagline = "Movilidad eléctrica para toda la familia con despacho y servicio técnico propio".take(Branding.MAX_TAGLINE),
            website = "www.mitienda.cl/" + "categoria-de-scooters/".repeat(4),
            callToAction = "Revisa todos nuestros modelos, accesorios y repuestos aquí.".take(Branding.MAX_CTA),
        )
        val sheet = ReceiptRenderer(BrandSheet.create(ApplicationProvider.getApplicationContext())).renderBrandSheet(extreme, 1260)
        assertEquals(extreme.url, decodeQr(sheet))
        // Nada se sale de los márgenes: los bordes de la hoja conservan el color de fondo.
        val background = sheet.getPixel(0, 0)
        for (y in 0 until sheet.height) {
            assertEquals(background, sheet.getPixel(40, y))
            assertEquals(background, sheet.getPixel(sheet.width - 40, y))
        }
        saveSample("muestra-hoja-web-extrema.png", ByteArrayOutputStream().also { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
    }

    @Test fun `sin web, con web invalida o anulado no hay hoja de marca`() {
        val renderer = ReceiptRenderer()
        fun with(b: Branding, status: PaymentStatus = PaymentStatus.PAID) =
            renderer.layout(sample(status).let { it.copy(seller = it.seller.copy(branding = b)) }).branding
        assertNull(with(Branding()))
        assertNull(with(branding.copy(website = "veltri")))
        assertNull(with(branding, PaymentStatus.VOID))
        assertEquals(branding, with(branding))
    }

    /** Guarda muestras visuales en app/build/receipt-samples para revisarlas a mano. */
    private fun saveSample(name: String, bytes: ByteArray) {
        val dir = File("build/receipt-samples").apply { mkdirs() }
        File(dir, name).writeBytes(bytes)
    }
}
