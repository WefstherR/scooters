package cl.recibos.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import cl.recibos.app.ui.AppNavHost
import cl.recibos.app.ui.theme.RecibosTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as RecibosApp).container
        // Al volver a la app, trae lo emitido en otros teléfonos.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { container.sync.request() }
        }
        setContent {
            RecibosTheme {
                AppNavHost(container)
            }
        }
    }
}
