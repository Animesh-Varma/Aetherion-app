package dev.animeshvarma.aetherion.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.animeshvarma.aetherion.MainViewModel
import dev.animeshvarma.aetherion.notes.MusicPickerSelection
import dev.animeshvarma.aetherion.scripts.ScriptDescriptor
import dev.animeshvarma.aetherion.scripts.ScriptLogEntry
import dev.animeshvarma.aetherion.scripts.ScriptRegistry
import dev.animeshvarma.aetherion.scripts.ScriptRunApproval
import dev.animeshvarma.aetherion.scripts.ScriptUiField
import dev.animeshvarma.aetherion.scripts.ScriptsUiState
import dev.animeshvarma.aetherion.scripts.ScriptsViewModel
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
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
    mainViewModel: MainViewModel,
    viewModel: ScriptsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pendingApproval by remember { mutableStateOf<ScriptDescriptor?>(null) }
    val listState = rememberLazyListState()
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val selectedDescriptor = ScriptRegistry.find(state.selectedScriptId) ?: ScriptRegistry.default()
    val selectedIndex = state.scripts
        .indexOfFirst { it.id == state.selectedScriptId }
        .coerceAtLeast(0)

    state.profileView?.let { profile ->
        ViewedProfileScreen(
            profile = profile,
            mainViewModel = mainViewModel,
            onBack = viewModel::closeProfileView
        )
        return
    }

    pendingApproval?.let { descriptor ->
        AlertDialog(
            onDismissRequest = { pendingApproval = null },
            title = { Text(descriptor.approvalTitle.ifBlank { "Continue?" }) },
            text = {
                Text(
                    descriptor.approvalMessage.ifBlank {
                        "This script makes a change to your account."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingApproval = null
                    viewModel.runScript(ScriptRunApproval(approved = true))
                }) {
                    Text(descriptor.actionLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingApproval = null }) { Text("Cancel") }
            }
        )
    }

    if (state.musicPickerFieldKey != null) {
        MusicPickerDialog(
            state = state,
            mainViewModel = mainViewModel,
            onDismiss = viewModel::closeMusicPicker,
            onSelect = viewModel::selectMusicTrack,
            onRetry = viewModel::retryMusicPicker
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = { Text("Scripts") }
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
                        Text("Loading…")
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
                            text = state.errorMessage ?: "Could not load this script.",
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = viewModel::reload) { Text("Retry") }
                    }
                }
            }

            else -> {
                val schema = requireNotNull(state.schema)
                val fields = schema.settings.entries.toList()
                val bannerMessage = state.errorMessage ?: state.resultMessage
                val bannerOk = if (state.errorMessage != null) {
                    false
                } else {
                    state.resultOk != false
                }

                LaunchedEffect(state.logs.size) {
                    if (state.logs.isNotEmpty()) {
                        val lastIndex = listState.layoutInfo.totalItemsCount - 1
                        if (lastIndex >= 0) {
                            listState.animateScrollToItem(lastIndex)
                        }
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = padding.calculateTopPadding() + 4.dp,
                        bottom = 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item(key = "script_tabs") {
                        TabRow(selectedTabIndex = selectedIndex) {
                            state.scripts.forEachIndexed { index, script ->
                                Tab(
                                    selected = index == selectedIndex,
                                    onClick = { viewModel.selectScript(script.id) },
                                    enabled = !state.running,
                                    text = {
                                        Text(
                                            text = script.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }

                    item(key = "script_description") {
                        Text(
                            text = schema.description.ifBlank { selectedDescriptor.description },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    items(
                        items = fields,
                        key = { entry -> "field_${entry.key}" }
                    ) { entry ->
                        ScriptField(
                            fieldKey = entry.key,
                            field = entry.value,
                            value = state.values[entry.key],
                            enabled = !state.running,
                            mainViewModel = mainViewModel,
                            onChange = { value -> viewModel.updateField(entry.key, value) },
                            onAddMusic = { viewModel.openMusicPicker(entry.key) },
                            onClearMusic = { viewModel.clearMusicField(entry.key) }
                        )
                    }

                    item(key = "primary_action") {
                        Button(
                            onClick = {
                                if (selectedDescriptor.requiresApproval) {
                                    pendingApproval = selectedDescriptor
                                } else {
                                    viewModel.runScript(ScriptRunApproval.None)
                                }
                            },
                            enabled = !state.running && !state.loading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .semantics {
                                    contentDescription =
                                        "script-action:${selectedDescriptor.id}"
                                },
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (state.running) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("Working…")
                            } else {
                                Text(selectedDescriptor.actionLabel)
                            }
                        }
                    }

                    if (bannerMessage != null) {
                        item(key = "result") {
                            ResultBanner(ok = bannerOk, message = bannerMessage)
                        }
                    }

                    item(key = "activity_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Activity",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (state.logs.isNotEmpty()) {
                                TextButton(
                                    onClick = viewModel::clearLogs,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("Clear", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    if (state.logs.isEmpty()) {
                        item(key = "activity_empty") {
                            Text(
                                text = "Nothing yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        items(
                            items = state.logs.takeLast(12),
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
private fun ResultBanner(ok: Boolean, message: String) {
    val container = if (ok) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val content = if (ok) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "script-result" },
        shape = RoundedCornerShape(12.dp),
        color = container
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (ok) Icons.Default.Check else Icons.Default.Warning,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = content
            )
        }
    }
}

@Composable
private fun ScriptField(
    fieldKey: String,
    field: ScriptUiField,
    value: JsonElement?,
    enabled: Boolean,
    mainViewModel: MainViewModel,
    onChange: (JsonElement) -> Unit,
    onAddMusic: () -> Unit,
    onClearMusic: () -> Unit
) {
    val displayValue = (value as? JsonPrimitive)?.takeIf { it !is JsonNull }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription =
                    "script-field:$fieldKey:type=${field.type}:persistent=${field.persistent}"
            },
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        when (field.type.lowercase()) {
            "string" -> {
                OutlinedTextField(
                    value = displayValue?.contentOrNull.orEmpty(),
                    onValueChange = { text -> onChange(JsonPrimitive(text)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "script-control:$fieldKey:string" },
                    label = { Text(field.label) },
                    supportingText = fieldDescription(field),
                    singleLine = true,
                    enabled = enabled
                )
            }

            "dropdown" -> {
                ScriptDropdownField(
                    fieldKey = fieldKey,
                    field = field,
                    selected = displayValue?.contentOrNull.orEmpty(),
                    enabled = enabled,
                    onChange = onChange
                )
            }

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
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = displayValue?.booleanOrNull ?: false,
                        onCheckedChange = { checked -> onChange(JsonPrimitive(checked)) },
                        enabled = enabled,
                        modifier = Modifier.semantics {
                            contentDescription = "script-control:$fieldKey:bool"
                        }
                    )
                }
            }

            "integer", "int" -> {
                OutlinedTextField(
                    value = displayValue?.intOrNull?.toString().orEmpty(),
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
                        .semantics { contentDescription = "script-control:$fieldKey:integer" },
                    label = { Text(field.label) },
                    supportingText = fieldDescription(field),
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
                        .semantics { contentDescription = "script-control:$fieldKey:oauth" }
                ) {
                    Text("Connect ${field.provider.orEmpty()} (placeholder)")
                }
            }

            "music_picker" -> {
                MusicPickerFieldContent(
                    fieldKey = fieldKey,
                    field = field,
                    value = value,
                    enabled = enabled,
                    mainViewModel = mainViewModel,
                    onAddMusic = onAddMusic,
                    onClearMusic = onClearMusic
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

@Composable
private fun MusicPickerFieldContent(
    fieldKey: String,
    field: ScriptUiField,
    value: JsonElement?,
    enabled: Boolean,
    mainViewModel: MainViewModel,
    onAddMusic: () -> Unit,
    onClearMusic: () -> Unit
) {
    if (field.label.isNotBlank()) {
        Text(
            text = field.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
    if (field.description.isNotBlank()) {
        Text(
            text = field.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    val selected = value as? JsonObject
    if (selected == null) {
        OutlinedButton(
            onClick = onAddMusic,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "script-control:$fieldKey:music_picker" }
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Add music")
        }
        return
    }
    val title = (selected["title"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val artist = (selected["display_artist"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val cover = (selected["cover_artwork_uri"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NetworkImage(
                url = cover,
                viewModel = mainViewModel,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(6.dp))
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title.ifBlank { "Selected song" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (artist.isNotBlank()) {
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            TextButton(
                onClick = onAddMusic,
                enabled = enabled,
                modifier = Modifier.semantics {
                    contentDescription = "script-control:$fieldKey:music_picker"
                }
            ) {
                Text("Change")
            }
            IconButton(
                onClick = onClearMusic,
                enabled = enabled,
                modifier = Modifier.semantics {
                    contentDescription = "script-control:$fieldKey:music_remove"
                }
            ) {
                Icon(Icons.Default.Close, contentDescription = "Remove music")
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
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (field.label.isNotBlank()) {
            Text(
                text = field.label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
        }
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
private fun fieldDescription(field: ScriptUiField): (@Composable () -> Unit)? =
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
private fun MusicPickerDialog(
    state: ScriptsUiState,
    mainViewModel: MainViewModel,
    onDismiss: () -> Unit,
    onSelect: (MusicPickerSelection) -> Unit,
    onRetry: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pick a song") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                when {
                    state.musicTracksLoading -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Text("Loading music…")
                        }
                    }

                    state.musicTracksError != null -> {
                        Text(
                            text = state.musicTracksError,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = onRetry) { Text("Try again") }
                    }

                    state.musicTracks.isEmpty() -> {
                        Text(
                            text = "No songs available right now.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 360.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(
                                items = state.musicTracks,
                                key = { track ->
                                    "${track.browseSessionId}:${track.audioAssetId}"
                                }
                            ) { track ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelect(track) }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    NetworkImage(
                                        url = track.coverArtworkUri,
                                        viewModel = mainViewModel,
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title.ifBlank { "Untitled track" },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (track.artist.isNotBlank()) {
                                            Text(
                                                text = track.artist,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun ScriptLogRow(
    entry: ScriptLogEntry,
    timeFormat: SimpleDateFormat
) {
    val stamp = remember(entry.timestamp) { timeFormat.format(Date(entry.timestamp)) }
    Text(
        text = "[$stamp] ${entry.text}",
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "script-log" }
    )
}
