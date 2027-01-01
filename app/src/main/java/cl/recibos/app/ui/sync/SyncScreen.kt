package cl.recibos.app.ui.sync

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cl.recibos.app.AppContainer
import cl.recibos.app.data.local.toLocalDateTime
import cl.recibos.app.data.sync.SyncStatus
import cl.recibos.app.domain.util.DateFormats
import cl.recibos.app.ui.components.SectionCard

/** Menú de sincronización: conectar la cuenta de Google, sincronizar y abrir la hoja. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: SyncViewModel = viewModel(
        factory = viewModelFactory { initializer { SyncViewModel(container.sync, container.google) } },
    )
    val status by vm.status.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val google = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { vm.onGoogleAnswer(it.data) }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is SyncEvent.Message -> snackbar.showSnackbar(event.text)
                is SyncEvent.AskGoogle -> google.launch(IntentSenderRequest.Builder(event.intent.intentSender).build())
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sincronizar con Google") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                status?.let { if (it.isConnected) Connected(it, busy, vm) else Disconnected(busy, vm) }
            }
        }
    }
}

@Composable
private fun Disconnected(busy: Boolean, vm: SyncViewModel) {
    SectionCard("Tu cuenta de Google") {
        Text(
            "Guarda tus comprobantes en una hoja de cálculo de tu Google Drive y úsalos en todos tus teléfonos.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Point("Entra con la misma cuenta en otro teléfono y aparecerán tus comprobantes, numeración y datos de vendedor.")
        Point("Cada cambio se sincroniza solo. Sin internet puedes seguir emitiendo: se envía cuando vuelva.")
        Point("La app solo ve la hoja que ella crea, no el resto de tu Drive.")
        Button(onClick = vm::signIn, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Conectando…" else "Conectar con Google")
        }
        Text(
            "La hoja incluye datos de tus clientes (nombre, RUT, teléfono y correo). Es privada mientras no la compartas.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Connected(status: SyncStatus, busy: Boolean, vm: SyncViewModel) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    SectionCard("Tu cuenta de Google") {
        Text(status.account, style = MaterialTheme.typography.titleMedium)
        Text(
            when {
                busy -> "Sincronizando…"
                status.problem != null -> "Necesita tu atención"
                status.hasPending -> "Hay cambios por enviar"
                else -> "✓ Todo sincronizado"
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        status.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        status.lastSyncAt?.let {
            Text(
                "Última vez: ${DateFormats.dateTime(it.toLocalDateTime())}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(onClick = vm::syncNow, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Sincronizar ahora") }
        if (status.sheetUrl.isNotEmpty()) {
            OutlinedButton(
                onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(status.sheetUrl)))
                    } catch (_: ActivityNotFoundException) {
                        // Sin navegador ni app de Hojas de cálculo: no hay nada que abrir.
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Abrir la hoja") }
        }
        if (status.problem != null) {
            OutlinedButton(onClick = vm::signIn, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Volver a entrar con Google") }
        }
        TextButton(onClick = { confirm = true }, enabled = !busy) { Text("Desconectar este teléfono", color = MaterialTheme.colorScheme.error) }
    }
    SectionCard("En otro teléfono") {
        Text(
            "Instala la app, toca la nube en el inicio y entra con ${status.account}. Solo el logo debe elegirse de nuevo.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("¿Desconectar este teléfono?") },
            text = { Text("Los comprobantes quedan aquí y en tu hoja, pero los cambios nuevos dejarán de sincronizarse.") },
            confirmButton = { TextButton(onClick = { confirm = false; vm.disconnect() }) { Text("Desconectar") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun Point(text: String) {
    Text("•  $text", style = MaterialTheme.typography.bodyMedium)
}
