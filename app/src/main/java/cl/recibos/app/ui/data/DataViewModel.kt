package cl.recibos.app.ui.data

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.recibos.app.data.legacy.LegacyImporter
import cl.recibos.app.data.repository.ReceiptRepository
import cl.recibos.app.data.sync.ConnectResult
import cl.recibos.app.data.sync.SheetClient
import cl.recibos.app.data.sync.SyncRepository
import cl.recibos.app.data.sync.SyncStatus
import cl.recibos.app.domain.util.ReceiptNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DataUiState(
    val endpoint: String = "",
    val key: String = "",
    val busy: Boolean = false,
    /** Comprobantes de otra instalación encontrados en la hoja, a la espera de confirmar. */
    val foundBackup: Int? = null,
    val nextNumber: Int = 1,
    val numberInput: String = "",
) {
    val endpointError: String? get() = endpoint.takeIf { it.isNotBlank() }?.let(SheetClient::endpointError)
    val canConnect: Boolean get() = !busy && endpoint.isNotBlank() && endpointError == null && key.isNotBlank()
    val newNumber: Int? get() = numberInput.toIntOrNull()?.takeIf { it > nextNumber }
}

class DataViewModel(
    private val sync: SyncRepository,
    private val receipts: ReceiptRepository,
    private val legacy: LegacyImporter,
) : ViewModel() {

    private val _state = MutableStateFlow(DataUiState())
    val state: StateFlow<DataUiState> = _state.asStateFlow()

    val status: StateFlow<SyncStatus?> = sync.status.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            val config = sync.config()
            _state.update { it.copy(key = config.key, nextNumber = receipts.nextNumber()) }
        }
    }

    fun setEndpoint(value: String) = _state.update { it.copy(endpoint = value.filterNot(Char::isWhitespace).take(300)) }
    fun setKey(value: String) = _state.update { it.copy(key = value.uppercase().filter { c -> c.isLetterOrDigit() || c == '-' }.take(40)) }
    fun setNumber(value: String) = _state.update { it.copy(numberInput = value.filter(Char::isDigit).trimStart('0').take(6)) }
    fun dismissBackup() = _state.update { it.copy(foundBackup = null) }

    fun connect() = busy {
        when (val result = sync.connect(_state.value.endpoint, _state.value.key)) {
            ConnectResult.Connected -> _messages.send("Hoja conectada. Tus comprobantes se copiarán solos.")
            is ConnectResult.HasBackup -> _state.update { it.copy(foundBackup = result.count) }
        }
    }

    fun restore() = busy {
        _state.update { it.copy(foundBackup = null) }
        val count = sync.restoreAndConnect(_state.value.endpoint, _state.value.key)
        _messages.send("Se recuperaron $count comprobantes y la hoja quedó conectada.")
    }

    fun syncNow() {
        sync.syncNow()
        _messages.trySend("Enviando los cambios pendientes…")
    }

    fun disconnect() = busy { sync.disconnect() }

    fun importLegacy(uri: Uri?) {
        if (uri == null) return
        busy {
            val result = legacy.import(uri)
            _messages.send(
                if (result.issued == 0 && result.drafts == 0) "No había comprobantes nuevos que traer."
                else "Listo: ${result.issued} comprobantes y ${result.drafts} borradores importados.",
            )
        }
    }

    fun applyNumber() = busy {
        val number = _state.value.newNumber ?: return@busy
        receipts.raiseNumberingTo(number - 1)
        _state.update { it.copy(numberInput = "") }
        _messages.send("El próximo comprobante será el N.º ${ReceiptNumber.format(number)}.")
    }

    private fun busy(block: suspend () -> Unit) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.message ?: "Ocurrió un error inesperado.")
            } finally {
                val next = receipts.nextNumber()
                _state.update { it.copy(busy = false, nextNumber = next) }
            }
        }
    }
}
