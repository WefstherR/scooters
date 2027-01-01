package cl.recibos.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.recibos.app.data.repository.DateFilter
import cl.recibos.app.data.repository.PeriodUnit
import cl.recibos.app.data.sync.SyncSettings
import cl.recibos.app.domain.model.PaymentMethod
import cl.recibos.app.domain.model.PaymentPart
import cl.recibos.app.domain.model.Receipt
import cl.recibos.app.domain.model.ReceiptItem
import cl.recibos.app.domain.model.SellerProfile
import cl.recibos.app.ui.catalog.CatalogScreen
import cl.recibos.app.ui.data.DataScreen
import cl.recibos.app.ui.editor.EditorScreen
import cl.recibos.app.ui.home.HomeScreen
import cl.recibos.app.ui.settings.SettingsScreen
import cl.recibos.app.ui.sync.SyncScreen
import cl.recibos.app.ui.theme.RecibosTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/** Usa las pantallas principales con datos reales y deja capturas en app/build/screens. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w400dp-h1900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val container get() = (rule.activity.application as RecibosApp).container

    @Test fun `el inicio filtra por mes y permite retroceder`() {
        val now = LocalDate.now().atTime(12, 0)
        runBlocking {
            container.seller.save(SellerProfile(name = "Movilidad Sur"))
            issue("Scooter Eléctrico E5MAX", now)
            issue("Scooter Eléctrico M2", now.minusMonths(1))
        }
        show { HomeScreen(container, {}, {}, {}) }
        waitForText("Scooter Eléctrico M2")
        rule.onNodeWithText("Mes").performClick()
        rule.waitUntil(5_000) { !exists("Scooter Eléctrico M2") }
        rule.onNodeWithText("Scooter Eléctrico E5MAX").assertIsDisplayed()
        capture("inicio-mes")

        rule.onNodeWithContentDescription("Período anterior").performClick()
        waitForText("Scooter Eléctrico M2")
        val previous = DateFilter.Period(PeriodUnit.MONTH, now.toLocalDate()).shift(-1).label
        rule.onNodeWithText(previous, substring = true, ignoreCase = false).assertIsDisplayed()
        rule.onNodeWithText("Hoy").performClick()
        waitForText("Scooter Eléctrico E5MAX")
    }

    @Test fun `la web del QR se configura a mano`() {
        runBlocking { container.seller.save(SellerProfile(name = "Movilidad Sur")) }
        show { SettingsScreen(container, onBack = {}) }
        waitForText("Página web")
        rule.waitUntil(5_000) { existsDescription("Vista previa de la hoja con tu web y su código QR") }
        capture("configuracion")

        rule.onNodeWithText("www.veltri.cl").performTextReplacement("mitienda.cl/ofertas")
        waitForText("El QR abrirá https://mitienda.cl/ofertas")
        rule.onNodeWithText("Guardar").performClick()
        rule.waitUntil(5_000) { runBlocking { container.seller.current().branding.website } == "mitienda.cl/ofertas" }
        assertEquals("https://mitienda.cl/ofertas", runBlocking { container.seller.current().toSnapshot().branding.url })
    }

    @Test fun `el formulario acepta SKU`() {
        show { EditorScreen(container, receiptId = 0L, onBack = {}, onPreview = {}, onOpenSettings = {}) }
        waitForText("SKU (opcional)")
        rule.onNodeWithText("Nombre del producto").performTextInput("Scooter Eléctrico con Asiento y Bolso Alto Rendimiento 45km/h")
        rule.onNodeWithText("SKU (opcional)").performTextInput("VLT-EM4")
        rule.onNodeWithText("VLT-EM4").assertIsDisplayed()
        capture("formulario")
    }

    @Test fun `un producto guardado se completa con un toque`() {
        runBlocking { issue("Scooter Eléctrico E5MAX", LocalDateTime.now()) }
        show { EditorScreen(container, receiptId = 0L, onBack = {}, onPreview = {}, onOpenSettings = {}) }
        waitForText("Elegir guardado")
        rule.onNodeWithText("Nombre del producto").performTextInput("electrico e5")
        waitForText("Scooter Eléctrico E5MAX")
        capture("formulario-sugerencia")
        rule.onNodeWithText("Scooter Eléctrico E5MAX").performClick()
        waitForText("240.000")
        rule.onNodeWithText("Scooter Eléctrico E5MAX").assertIsDisplayed()
    }

    @Test fun `lo emitido queda en la lista de guardados`() {
        runBlocking { issue("Scooter Eléctrico E5MAX", LocalDateTime.now()) }
        show { CatalogScreen(container, onBack = {}) }
        waitForText("Scooter Eléctrico E5MAX")
        rule.onNodeWithText("$240.000").assertIsDisplayed()
        capture("guardados")
    }

    @Test fun `el menu de Google muestra como conectar y el estado`() {
        show { SyncScreen(container, onBack = {}) }
        waitForText("Conectar con Google")
        capture("google-conectar")
        runBlocking {
            val settings = SyncSettings(container.appContext.sellerDataStore)
            settings.connect("tienda@ejemplo.cl")
            settings.recordSuccess("https://docs.google.com/spreadsheets/d/1/edit", System.currentTimeMillis(), 0, null)
        }
        waitForText("✓ Todo sincronizado")
        capture("google-conectado")
        rule.onNodeWithText("Abrir la hoja").assertIsDisplayed()
        runBlocking { container.sync.disconnect() }
        waitForText("Conectar con Google")
    }

    @Test fun `el traslado esta en su propia pantalla`() {
        show { DataScreen(container, onBack = {}) }
        waitForText("Elegir archivo")
        rule.onNodeWithText("Continuar desde").performTextInput("25")
        rule.onNodeWithText("Aplicar").performClick()
        waitForText("Próximo comprobante: N.º 0025")
        capture("traslado")
    }

    private suspend fun issue(product: String, date: LocalDateTime) {
        val draft = Receipt(
            dateTime = date,
            items = listOf(ReceiptItem(product, "", 1, 240_000)),
            payments = listOf(PaymentPart(PaymentMethod.TRANSFER)),
        )
        container.receipts.issue(container.receipts.saveDraft(draft), container.seller.current().toSnapshot())
    }

    private fun show(content: @Composable () -> Unit) =
        rule.activityRule.scenario.onActivity { it.setContent { RecibosTheme { content() } } }

    private fun exists(text: String) = runCatching { rule.onNodeWithText(text).assertExists() }.isSuccess
    private fun existsDescription(text: String) = runCatching { rule.onNodeWithContentDescription(text).assertExists() }.isSuccess
    private fun waitForText(text: String) = rule.waitUntil(5_000) { exists(text) }

    private fun capture(name: String) {
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File("build/screens/$name.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
