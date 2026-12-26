package dev.animeshvarma.aetherion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.animeshvarma.aetherion.scripts.ScriptLogEntry
import dev.animeshvarma.aetherion.scripts.ScriptRunApproval
import dev.animeshvarma.aetherion.scripts.ScriptUiField
import dev.animeshvarma.aetherion.scripts.ScriptUiSchema
import dev.animeshvarma.aetherion.scripts.ScriptsViewModel
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScriptsScreen(
    viewModel: ScriptsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showApprovalDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val fields = state.schema?.settings?.entries?.toList().orEmpty()
    val hasResult = state.resultSummary != null || state.errorMessage != null
    val totalItems = 1 + fields.size + (if (hasResult) 1 else 0) + 1 +
        (if (state.logs.isEmpty()) 1 else state.logs.size)

    LaunchedEffect(state.logs.size) {
        if (state.logs.isNotEmpty()) {
            listState.animateScrollToItem((totalItems - 1).coerceAtLeast(0))
        }
    }

    if (showApprovalDialog) {
        AlertDialog(
            onDismissRequest = { showApprovalDialog = false },
            title = { Text("Approve script run") },
            text = {
                Text(
                    "Read actions run normally. Write actions from this script " +
                        "(for example notes.create or notes.delete) require your approval " +
                        "for this run only. No approval is stored."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showApprovalDialog = false
                    viewModel.runScript(ScriptRunApproval(approved = true))
                }) {
                    Text("Approve & Run")
                }
            },
            dismissButton = {
                TextButton(onClick = { showApprovalDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = { Text("Scripts") },
                actions = {
                    TextButton(
                        onClick = viewModel::resetDefaults,
                        enabled = !state.running && state.schema != null
                    ) {
                        Text("Reset defaults")
                    }
                    Button(
                        onClick = { showApprovalDialog = true },
                        enabled = !state.running && state.schema != null,
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        if (state.running) {
                            CircularProgressIndicator(
                                modifier = Modifier.height(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Run")
                        }
                    }
                }
            )
        }
    ) { padding ->
        when {
            state.loading && state.schema == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Loading script…")
                    }
                }
            }

            state.schema == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = state.errorMessage ?: "Script schema unavailable.",
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = viewModel::reload) { Text("Retry") }
                    }
                }
            }

            else -> {
                val schema: ScriptUiSchema = requireNotNull(state.schema)
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = padding.calculateTopPadding() + 8.dp,
                        bottom = 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "intro") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = schema.title.ifBlank { "Script" },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            if (schema.description.isNotBlank()) {
                                Text(
                                    text = schema.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "${schema.settings.size} fields",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    items(
                        items = fields,
                        key = { entry -> "field_${entry.key}" }
                    ) { entry ->
                        ScriptFieldCard(
                            fieldKey = entry.key,
                            field = entry.value,
                            value = state.values[entry.key],
                            enabled = !state.running,
                            onChange = { value -> viewModel.updateField(entry.key, value) }
                        )
                    }

                    if (hasResult) {
                        item(key = "result") {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { contentDescription = "script-result" },
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = "Result",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    state.errorMessage?.let { error ->
                                        Text(
                                            text = error,
                                            color = MaterialTheme.colorScheme.error,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp
                                        )
                                    }
                                    state.resultSummary?.let { summary ->
                                        Text(
                                            text = summary,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "logs_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Logs (${state.logs.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(onClick = viewModel::clearLogs) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Clear logs",
                                    modifier = Modifier.height(16.dp)
                                )
                                Text("Clear logs")
                            }
                        }
                    }

                    if (state.logs.isEmpty()) {
                        item(key = "logs_empty") {
                            Text(
                                text = "No logs yet",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        items(
                            items = state.logs,
                            key = { entry -> "log_${entry.id}" }
                        ) { entry ->
                            ScriptLogRow(entry = entry, timeFormat = timeFormat)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScriptFieldCard(
    fieldKey: String,
    field: ScriptUiField,
    value: JsonElement?,
    enabled: Boolean,
    onChange: (JsonElement) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription =
                    "script-field:$fieldKey:type=${field.type}:persistent=${field.persistent}"
            },
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            when (field.type.lowercase()) {
                "bool" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = field.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            if (field.description.isNotBlank()) {
                                Text(
                                    text = field.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Switch(
                            checked = (value as? JsonPrimitive)
                                ?.takeIf { it !is JsonNull }
                                ?.booleanOrNull ?: false,
                            onCheckedChange = { checked -> onChange(JsonPrimitive(checked)) },
                            enabled = enabled,
                            modifier = Modifier.semantics {
                                contentDescription = "script-control:$fieldKey:bool"
                            }
                        )
                    }
                }

                "dropdown" -> ScriptDropdownField(
                    fieldKey = fieldKey,
                    field = field,
                    selected = (value as? JsonPrimitive)
                        ?.takeIf { it !is JsonNull }
                        ?.contentOrNull.orEmpty(),
                    enabled = enabled,
                    onChange = onChange
                )

                "integer", "int" -> {
                    val current = (value as? JsonPrimitive)
                        ?.takeIf { it !is JsonNull }
                        ?.intOrNull
                    OutlinedTextField(
                        value = current?.toString().orEmpty(),
                        onValueChange = { raw ->
                            val parsed = raw.trim().toIntOrNull()
                            if (parsed != null &&
                                (field.min == null || parsed >= field.min) &&
                                (field.max == null || parsed <= field.max)
                            ) {
                                onChange(JsonPrimitive(parsed))
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = "script-control:$fieldKey:integer"
                            },
                        label = { Text(field.label) },
                        supportingText = descriptionText(field),
                        singleLine = true,
                        enabled = enabled,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }

                "oauth" -> {
                    Text(
                        text = field.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    if (field.description.isNotBlank()) {
                        Text(
                            text = field.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = "script-control:$fieldKey:oauth"
                            }
                    ) {
                        Text("Connect ${field.provider.orEmpty()} (placeholder)")
                    }
                }

                "string" -> {
                    OutlinedTextField(
                        value = (value as? JsonPrimitive)
                            ?.takeIf { it !is JsonNull }
                            ?.contentOrNull.orEmpty(),
                        onValueChange = { text -> onChange(JsonPrimitive(text)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = "script-control:$fieldKey:string"
                            },
                        label = { Text(field.label) },
                        supportingText = descriptionText(field),
                        singleLine = true,
                        enabled = enabled
                    )
                }

                else -> {
                    Text(
                        text = field.label.ifBlank { fieldKey },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Unsupported field type: ${field.type}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun ScriptDropdownField(
    fieldKey: String,
    field: ScriptUiField,
    selected: String,
    enabled: Boolean,
    onChange: (JsonElement) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = field.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        if (field.description.isNotBlank()) {
            Text(
                text = field.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = "script-control:$fieldKey:dropdown"
                    }
            ) {
                Text(
                    text = selected.ifBlank { field.options?.firstOrNull().orEmpty() },
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                field.options.orEmpty().forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            expanded = false
                            onChange(JsonPrimitive(option))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun descriptionText(field: ScriptUiField): (@Composable () -> Unit)? =
    if (field.description.isBlank()) {
        null
    } else {
        {
            Text(
                text = field.description,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

@Composable
private fun ScriptLogRow(
    entry: ScriptLogEntry,
    timeFormat: SimpleDateFormat
) {
    val stamp = remember(entry.timestamp) { timeFormat.format(Date(entry.timestamp)) }
    Text(
        text = "[$stamp] ${entry.text}",
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "script-log" }
    )
}
