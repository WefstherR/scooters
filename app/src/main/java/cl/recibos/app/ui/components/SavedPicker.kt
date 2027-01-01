package cl.recibos.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.recibos.app.domain.model.SavedClient
import cl.recibos.app.domain.model.SavedProduct
import cl.recibos.app.domain.util.Clp
import cl.recibos.app.domain.util.TextMatch

val SavedProduct.summary: String
    get() = listOf(Clp.format(unitPrice), if (sku.isBlank()) "" else "SKU $sku", description).filter { it.isNotBlank() }.joinToString(" · ")

val SavedClient.summary: String
    get() = listOf(info.rut, info.phone, info.email).filter { it.isNotBlank() }.joinToString(" · ")

fun List<SavedProduct>.search(query: String) = filter { TextMatch.matches(query, it.name, it.sku, it.description) }

@JvmName("searchClients")
fun List<SavedClient>.search(query: String) = filter { TextMatch.matches(query, it.info.name, it.info.rut, it.info.phone) }

/** Lista con buscador para elegir un producto o cliente guardado. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SavedPicker(
    title: String,
    search: (String) -> List<T>,
    headline: (T) -> String,
    summary: (T) -> String,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Buscar") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(search(query)) { option ->
                    SavedRow(headline(option), summary(option)) { onPick(option); onDismiss() }
                }
            }
        }
    }
}

/** Sugerencias mientras se escribe, para completar con un toque. */
@Composable
fun <T> Suggestions(options: List<T>, headline: (T) -> String, summary: (T) -> String, onPick: (T) -> Unit) {
    if (options.isEmpty()) return
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
        Column { options.forEach { SavedRow(headline(it), summary(it)) { onPick(it) } } }
    }
}

@Composable
fun SavedRow(headline: String, summary: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(headline, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (summary.isNotBlank()) {
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
