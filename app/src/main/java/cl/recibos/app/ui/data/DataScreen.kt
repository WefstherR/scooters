package cl.recibos.app.ui.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cl.recibos.app.AppContainer
import cl.recibos.app.data.local.toLocalDateTime
import cl.recibos.app.data.sync.SyncStatus
import cl.recibos.app.domain.util.DateFormats
import cl.recibos.app.domain.util.ReceiptNumber
import cl.recibos.app.ui.components.SectionCard

/** Copia en Google Sheets, traslado desde la app anterior y numeración. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: DataViewModel = viewModel(
        factory = viewModelFactory { initializer { DataViewModel(container.sync, container.receipts, container.legacy) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Copia y traslado") },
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
                status?.let { current ->
                    if (current.config.isConnected) ConnectedSection(current, vm) else ConnectSection(state, vm)
                }
                LegacySection(state, vm)
                NumberSection(state, vm)
            }
        }
    }

    state.foundBackup?.let { count ->
        AlertDialog(
            onDismissRequest = vm::dismissBackup,
            title = { Text("La hoja ya tiene $count comprobantes") },
            text = {
                Text(
                    "Son de otro teléfono o de una instalación anterior. Puedes recuperarlos aquí, con sus números. " +
                        "Desde ese momento, solo este teléfono escribirá en la hoja.",
                )
            },
            confirmButton = { TextButton(onClick = vm::restore) { Text("Recuperar aquí") } },
            dismissButton = { TextButton(onClick = vm::dismissBackup) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun ConnectedSection(status: SyncStatus, vm: DataViewModel) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    SectionCard("Google Sheets") {
        Text(
            when {
                status.config.lastError != null -> "⚠ Copia detenida"
                status.pending > 0 -> "Enviando ${status.pending} cambios…"
                else -> "✓ Todo copiado en tu hoja"
            },
            style = MaterialTheme.typography.titleMedium,
        )
        status.config.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Hint(
            (status.config.lastSyncAt?.let { "Última copia: ${DateFormats.dateTime(it.toLocalDateTime())}. " } ?: "") +
                "Cada comprobante que emites, cobras, anulas o rehaces se actualiza solo. Sin internet, se envía cuando vuelva.",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status.config.sheetUrl.isNotEmpty()) {
                Button(onClick = { context.open(status.config.sheetUrl) }) { Text("Abrir hoja") }
            }
            OutlinedButton(onClick = vm::syncNow) { Text("Copiar ahora") }
        }
        TextButton(onClick = { confirm = true }) { Text("Desconectar", color = MaterialTheme.colorScheme.error) }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("¿Desconectar la hoja?") },
            text = { Text("Lo ya copiado queda en tu hoja y los comprobantes siguen en el teléfono, pero los cambios nuevos dejarán de copiarse.") },
            confirmButton = { TextButton(onClick = { confirm = false; vm.disconnect() }) { Text("Desconectar") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun ConnectSection(state: DataUiState, vm: DataViewModel) {
    val context = LocalContext.current
    SectionCard("Copia automática en Google Sheets") {
        Text("Se configura una sola vez, unos minutos en un computador.", style = MaterialTheme.typography.bodyMedium)
        Step(1, "En el computador, entra a sheets.new con tu cuenta de Google y ponle nombre a la hoja.")
        Step(2, "Envíate el código, ábrelo en el computador y cópialo completo.")
        OutlinedButton(onClick = { context.shareCode(state.key) }, enabled = state.key.isNotBlank()) { Text("Enviarme el código") }
        Step(3, "En la hoja: Extensiones → Apps Script. Borra lo que aparece, pega el código y guarda.")
        Step(4, "Implementar → Nueva implementación → ⚙ Aplicación web. Ejecutar como: Yo. Quién tiene acceso: Cualquier persona. Implementar.")
        Step(5, "Autoriza el acceso. Google avisará que no verificó la app: es tu propio código. Toca Configuración avanzada → Ir al proyecto.")
        Step(6, "Copia la «URL de la aplicación web», envíatela y pégala aquí.")
        OutlinedTextField(
            value = state.endpoint,
            onValueChange = vm::setEndpoint,
            label = { Text("URL de la aplicación web") },
            placeholder = { Text("https://script.google.com/macros/s/…/exec") },
            isError = state.endpointError != null,
            supportingText = state.endpointError?.let { { Text(it) } },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.key,
            onValueChange = vm::setKey,
            label = { Text("Clave") },
            supportingText = { Text("Ya viene en el código. Cámbiala solo si vas a usar una hoja que configuraste antes.") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = vm::connect, enabled = state.canConnect) { Text(if (state.busy) "Conectando…" else "Conectar") }
        Hint("La hoja incluye datos de tus clientes (nombre, RUT, teléfono). No la compartas ni envíes la clave a otras personas.")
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
private fun Step(number: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("$number", style = MaterialTheme.typography.titleSmall)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

const val LEGACY_COMMAND =
    "adb shell \"am force-stop cl.recibos.app; run-as cl.recibos.app tar cf - databases files > /sdcard/Download/recibos-anterior.tar\""

/** Código para la hoja, con la clave de esta app ya incluida. */
fun Context.sheetCode(key: String): String =
    assets.open("google-sheets.gs").use { it.readBytes().decodeToString() }.replace("__CLAVE__", key.filter { it.isLetterOrDigit() || it == '-' })

private fun Context.shareCode(key: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Código para mi hoja de Recibos")
        putExtra(Intent.EXTRA_TEXT, sheetCode(key))
    }
    startActivity(Intent.createChooser(send, "Enviarme el código"))
}

private fun Context.open(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        // Sin navegador ni app de Hojas de cálculo: no hay nada que abrir.
    }
}
