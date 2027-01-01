package cl.recibos.app.ui.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.recibos.app.AppContainer
import cl.recibos.app.domain.model.ClientInfo
import cl.recibos.app.domain.model.SavedClient
import cl.recibos.app.domain.model.SavedProduct
import cl.recibos.app.domain.util.Clp
import cl.recibos.app.domain.util.ReceiptValidator
import cl.recibos.app.domain.util.Rut
import cl.recibos.app.ui.components.MoneyField
import cl.recibos.app.ui.components.SavedRow
import cl.recibos.app.ui.components.summary
import kotlinx.coroutines.launch

/** Productos y clientes guardados: se agregan solos al emitir y aquí se corrigen o borran. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(container: AppContainer, onBack: () -> Unit) {
    val catalog = container.catalog
    val scope = rememberCoroutineScope()
    val products by catalog.products.collectAsStateWithLifecycle(emptyList())
    val clients by catalog.clients.collectAsStateWithLifecycle(emptyList())
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var product by remember { mutableStateOf<SavedProduct?>(null) }
    var client by remember { mutableStateOf<SavedClient?>(null) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Productos y clientes") },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
                )
                TabRow(selectedTabIndex = tab) {
                    Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Productos (${products.size})") })
                    Tab(tab == 1, onClick = { tab = 1 }, text = { Text("Clientes (${clients.size})") })
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if (tab == 0) product = SavedProduct(name = "") else client = SavedClient(info = ClientInfo()) },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(if (tab == 0) "Agregar producto" else "Agregar cliente") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 96.dp),
            ) {
                item {
                    Text(
                        "Se guardan solos cada vez que emites un comprobante, con el último precio usado. Toca uno para corregirlo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                if (tab == 0) {
                    items(products, key = { "p${it.id}" }) {
                        SavedRow(it.name, it.summary) { product = it }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                } else {
                    items(clients, key = { "c${it.id}" }) {
                        SavedRow(it.info.name, it.summary) { client = it }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

    product?.let { current ->
        ProductDialog(
            current,
            onSave = { scope.launch { catalog.save(it) }; product = null },
            onDelete = { scope.launch { catalog.deleteProduct(current.id) }; product = null },
            onDismiss = { product = null },
        )
    }
    client?.let { current ->
        ClientDialog(
            current,
            onSave = { scope.launch { catalog.save(it) }; client = null },
            onDelete = { scope.launch { catalog.deleteClient(current.id) }; client = null },
            onDismiss = { client = null },
        )
    }
}

@Composable
private fun ProductDialog(product: SavedProduct, onSave: (SavedProduct) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(product.name) }
    var description by remember { mutableStateOf(product.description) }
    var sku by remember { mutableStateOf(product.sku) }
    var price by remember { mutableStateOf(product.unitPrice.takeIf { it > 0 }?.toString().orEmpty()) }
    EditDialog(
        title = if (product.id == 0L) "Nuevo producto" else "Editar producto",
        canSave = name.isNotBlank(),
        onSave = { onSave(product.copy(name = name, description = description, sku = sku, unitPrice = Clp.parse(price) ?: 0)) },
        onDelete = onDelete.takeIf { product.id != 0L },
        onDismiss = onDismiss,
    ) {
        Field(name, "Nombre del producto") { name = it.replace('\n', ' ').take(120) }
        Field(description, "Modelo o descripción (opcional)") { description = it.replace('\n', ' ').take(120) }
        Field(sku, "SKU (opcional)", capitalization = KeyboardCapitalization.Characters) { sku = it.take(40) }
        MoneyField(value = price, onValueChange = { price = it }, label = "Precio unitario", modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ClientDialog(client: SavedClient, onSave: (SavedClient) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var info by remember { mutableStateOf(client.info) }
    val rutError = if (info.rut.isNotBlank() && !Rut.isValid(info.rut)) "El RUT no es válido." else null
    val emailError = if (info.email.isNotBlank() && !ReceiptValidator.isValidEmail(info.email)) "El correo no parece válido." else null
    EditDialog(
        title = if (client.id == 0L) "Nuevo cliente" else "Editar cliente",
        canSave = info.name.isNotBlank() && rutError == null && emailError == null,
        onSave = { onSave(client.copy(info = info.copy(rut = Rut.format(info.rut)))) },
        onDelete = onDelete.takeIf { client.id != 0L },
        onDismiss = onDismiss,
    ) {
        Field(info.name, "Nombre", capitalization = KeyboardCapitalization.Words) { info = info.copy(name = it.take(80)) }
        Field(info.rut, "RUT (opcional)", error = rutError, capitalization = KeyboardCapitalization.Characters) { value ->
            info = info.copy(rut = value.uppercase().filter { it.isDigit() || it in "K.-" }.take(12))
        }
        Field(info.phone, "Teléfono / WhatsApp", keyboard = KeyboardType.Phone) { value ->
            info = info.copy(phone = value.filter { it.isDigit() || it in "+ " }.take(20))
        }
        Field(info.email, "Correo electrónico", error = emailError, keyboard = KeyboardType.Email) {
            info = info.copy(email = it.trim().take(80))
        }
    }
}

@Composable
private fun EditDialog(
    title: String,
    canSave: Boolean,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        },
        confirmButton = { TextButton(onClick = onSave, enabled = canSave) { Text("Guardar") } },
        dismissButton = {
            if (onDelete != null) {
                TextButton(onClick = onDelete) { Text("Borrar", color = MaterialTheme.colorScheme.error) }
            }
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
    )
}

@Composable
private fun Field(
    value: String,
    label: String,
    error: String? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    keyboard: KeyboardType = KeyboardType.Text,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        maxLines = 3,
        keyboardOptions = KeyboardOptions(capitalization = capitalization, keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}
