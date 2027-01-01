package cl.recibos.app.ui.data

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cl.recibos.app.AppContainer
import cl.recibos.app.domain.util.ReceiptNumber
import cl.recibos.app.ui.components.SectionCard

/** Traslado desde la app anterior y numeración. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: DataViewModel = viewModel(
        factory = viewModelFactory { initializer { DataViewModel(container.receipts, container.legacy) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Traslado y numeración") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LegacySection(state, vm)
                NumberSection(state, vm)
            }
        }
    }
}

@Composable
private fun LegacySection(state: DataUiState, vm: DataViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), vm::importLegacy)
    SectionCard("Traer datos de la app anterior") {
        Text(
            "Copia los comprobantes de la app «Recibos» antigua con sus números, logos y datos de vendedor. La antigua queda intacta.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Hint("Con el teléfono conectado por USB a un computador con adb, ejecuta:")
        SelectionContainer { Text(LEGACY_COMMAND, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
        Hint("Luego elige recibos-anterior.tar, en Descargas. Hazlo antes de emitir en esta app.")
        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !state.busy) { Text("Elegir archivo") }
    }
}

@Composable
private fun NumberSection(state: DataUiState, vm: DataViewModel) {
    SectionCard("Numeración") {
        Text("Próximo comprobante: N.º ${ReceiptNumber.format(state.nextNumber)}", style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.numberInput,
                onValueChange = vm::setNumber,
                label = { Text("Continuar desde") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = vm::applyNumber, enabled = state.newNumber != null && !state.busy) { Text("Aplicar") }
        }
        Hint("Solo puede avanzar, para no repetir números.")
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

const val LEGACY_COMMAND =
    "adb shell \"am force-stop cl.recibos.app; run-as cl.recibos.app tar cf - databases files > /sdcard/Download/recibos-anterior.tar\""
