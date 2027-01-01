package cl.recibos.app.ui.sync

import android.app.PendingIntent
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.recibos.app.data.sync.GoogleAccess
import cl.recibos.app.data.sync.SyncRepository
import cl.recibos.app.data.sync.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SyncEvent {
    data class Message(val text: String) : SyncEvent
    data class AskGoogle(val intent: PendingIntent) : SyncEvent
}

class SyncViewModel(private val sync: SyncRepository, private val google: GoogleAccess) : ViewModel() {

    val status: StateFlow<SyncStatus?> = sync.status.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _events = Channel<SyncEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    fun signIn() = busy {
        when (val result = google.signIn()) {
            is GoogleAccess.SignIn.NeedsUser -> _events.send(SyncEvent.AskGoogle(result.intent))
            is GoogleAccess.SignIn.Granted -> connect(result.token)
        }
    }

    fun onGoogleAnswer(data: Intent?) = busy { connect(google.finish(data)) }

    private suspend fun connect(token: String) {
        _events.send(SyncEvent.Message("Cuenta conectada. ${describe(sync.connect(token))}"))
    }

    fun syncNow() = busy { _events.send(SyncEvent.Message(describe(sync.sync()))) }

    fun disconnect() = busy { sync.disconnect() }

    private fun describe(added: Int) = when (added) {
        0 -> "Todo está al día."
        1 -> "Llegó 1 comprobante de tu cuenta."
        else -> "Llegaron $added comprobantes de tu cuenta."
    }

    private fun busy(block: suspend () -> Unit) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(SyncEvent.Message(e.message ?: "Ocurrió un error inesperado."))
            } finally {
                _busy.value = false
            }
        }
    }
}
