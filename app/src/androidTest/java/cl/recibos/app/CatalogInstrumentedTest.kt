package cl.recibos.app

import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.recibos.app.domain.model.SavedProduct
import cl.recibos.app.ui.catalog.CatalogScreen
import cl.recibos.app.ui.theme.RecibosTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** En un Android real porque Robolectric no soporta campos de texto dentro de un diálogo. */
@RunWith(AndroidJUnit4::class)
class CatalogInstrumentedTest {

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun unProductoGuardadoSeEditaAMano() {
        val container = (rule.activity.application as RecibosApp).container
        runBlocking { container.catalog.save(SavedProduct(name = "Scooter de prueba", unitPrice = 240_000)) }
        rule.activityRule.scenario.onActivity { it.setContent { RecibosTheme { CatalogScreen(container, onBack = {}) } } }
        waitFor("Scooter de prueba")
        rule.onNodeWithText("Scooter de prueba").performClick()
        rule.onNodeWithText("240.000", substring = true, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Precio unitario").performTextReplacement("199990")
        rule.onNodeWithText("Guardar").performClick()
        waitFor("$199.990")
    }

    private fun waitFor(text: String) =
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
}
