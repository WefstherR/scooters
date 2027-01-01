package cl.recibos.app.ui.data

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.recibos.app.data.legacy.LegacyImporter
import cl.recibos.app.data.repository.ReceiptRepository
import cl.recibos.app.domain.util.ReceiptNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DataUiState(
    val busy: Boolean = false,
    val nextNumber: Int = 1,
    val numberInput: String = "",
) {
    val newNumber: Int? get() = numberInput.toIntOrNull()?.takeIf { it > nextNumber }
}

class DataViewModel(
    private val receipts: ReceiptRepository,
    private val legacy: LegacyImporter,
) : ViewModel() {

    private val _state = MutableStateFlow(DataUiState())
    val state: StateFlow<DataUiState> = _state.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            val next = receipts.nextNumber()
            _state.update { it.copy(nextNumber = next) }
        }
    }

    fun setNumber(value: String) = _state.update { it.copy(numberInput = value.filter(Char::isDigit).trimStart('0').take(6)) }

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
