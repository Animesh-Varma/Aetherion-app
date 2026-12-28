package dev.animeshvarma.aetherion.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalUriHandler
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.animeshvarma.aetherion.MainViewModel
import dev.animeshvarma.aetherion.media.MusicAppOption
import dev.animeshvarma.aetherion.notes.GifSelection
import dev.animeshvarma.aetherion.notes.MusicPickerSelection
import dev.animeshvarma.aetherion.notes.PlaceSelection
import dev.animeshvarma.aetherion.plugins.PluginDeveloperContact
import dev.animeshvarma.aetherion.plugins.PluginDescriptor
import dev.animeshvarma.aetherion.plugins.PluginLogScrollPolicy
import dev.animeshvarma.aetherion.plugins.PluginLogCenter
import dev.animeshvarma.aetherion.plugins.PluginLogDisplayItem
import dev.animeshvarma.aetherion.plugins.PluginLogDisplayPolicy
import dev.animeshvarma.aetherion.plugins.PluginLogEntry
import dev.animeshvarma.aetherion.plugins.PluginPersistenceCodec
import dev.animeshvarma.aetherion.plugins.PluginReviewPolicy
import dev.animeshvarma.aetherion.plugins.PluginTagPolicy
import dev.animeshvarma.aetherion.plugins.PluginRunApproval
import dev.animeshvarma.aetherion.plugins.PluginStyleOption
import dev.animeshvarma.aetherion.plugins.PluginUiField
import dev.animeshvarma.aetherion.plugins.PluginsUiState
import kotlinx.serialization.json.JsonArray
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
fun PluginSettingsScreen(
    plugin: PluginDescriptor,
    pluginEnabled: Boolean,
    state: PluginsUiState,
    mainViewModel: MainViewModel,
    onBack: () -> Unit,
    onRetryLoad: () -> Unit,
    onUpdateField: (String, JsonElement) -> Unit,
    onClearField: (String) -> Unit,
    onOpenMusicPicker: (String) -> Unit,
    onOpenLocationPicker: (String) -> Unit,
    onOpenGifPicker: (String) -> Unit,
    onSearchMusic: (String) -> Unit,
    onRetryMusic: () -> Unit,
    onSelectMusic: (MusicPickerSelection) -> Unit,
    onCloseMusicPicker: () -> Unit,
    onSearchLocation: (String) -> Unit,
    onSelectLocation: (PlaceSelection) -> Unit,
    onCloseLocationPicker: () -> Unit,
    onSearchGif: (String) -> Unit,
    onSelectGif: (GifSelection) -> Unit,
    onCloseGifPicker: () -> Unit,
    onRun: (PluginRunApproval) -> Unit,
    onClearLogs: () -> Unit,
    onCloseProfileView: () -> Unit,
    onToggleBackgroundAuto: (String, Boolean) -> Unit = { _, _ -> }
) {
    val listState = rememberLazyListState()
    val uriHandler = LocalUriHandler.current
    val developerContact = PluginDeveloperContact.valid(plugin.developerEmail)
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    var pendingApproval by remember(plugin.id) { mutableStateOf(false) }

    state.profileView?.let { profile ->
        ViewedProfileScreen(
            profile = profile,
            mainViewModel = mainViewModel,
            onBack = onCloseProfileView
        )
        return
    }

    BackHandler {
        if (!state.running) onBack()
    }

    if (pendingApproval) {
        AlertDialog(
            onDismissRequest = { pendingApproval = false },
            title = { Text(plugin.confirmTitle.ifBlank { "Continue?" }) },
            text = {
                Text(
                    plugin.confirmMessage.ifBlank {
                        "This plugin makes a change to your account."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingApproval = false
                    onRun(PluginRunApproval(approved = true))
                }) {
                    Text(plugin.actionLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingApproval = false }) { Text("Cancel") }
            }
        )
    }

    if (state.musicPicker.fieldKey != null) {
        MusicPickerDialog(
            state = state,
            mainViewModel = mainViewModel,
            onSearch = onSearchMusic,
            onRetry = onRetryMusic,
            onSelect = onSelectMusic,
            onDismiss = onCloseMusicPicker
        )
    }
    if (state.locationPicker.fieldKey != null) {
        LocationPickerDialog(
            state = state,
            onSearch = onSearchLocation,
            onSelect = onSelectLocation,
            onDismiss = onCloseLocationPicker
        )
    }
    if (state.gifPicker.fieldKey != null) {
        GifPickerDialog(
            state = state,
            mainViewModel = mainViewModel,
            onSearch = onSearchGif,
            onSelect = onSelectGif,
            onDismiss = onCloseGifPicker
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        enabled = !state.running,
                        modifier = Modifier.semantics {
                            contentDescription = "plugin-settings-back"
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Back to plugins"
                        )
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PluginLogo(
                            logo = plugin.logo,
                            title = plugin.title,
                            size = 32.dp,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = plugin.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = buildString {
                                        if (!plugin.isUnofficial) {
                                            append("v${plugin.version}")
                                            if (plugin.publisher.isNotBlank()) append(" · by ${plugin.publisher}")
                                        } else {
                                            append("Local file")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(Modifier.width(6.dp))
                                PluginHeaderBadge(plugin)
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        when {
            state.loadingSchema && state.schema == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Loading plugin…")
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
                            text = state.errorMessage ?: "Could not load this plugin.",
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onRetryLoad) { Text("Retry") }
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
                val fieldsEnabled = pluginEnabled && !state.running

                var logScrollState by remember(plugin.id) {
                    mutableStateOf(
                        PluginLogScrollPolicy.initial(
                            count = state.logs.size,
                            lastId = state.logs.lastOrNull()?.id
                        )
                    )
                }
                LaunchedEffect(state.logs.size, state.running, state.logs.lastOrNull()?.id) {
                    val (next, shouldScroll) = PluginLogScrollPolicy.onLogsUpdated(
                        state = logScrollState,
                        count = state.logs.size,
                        lastId = state.logs.lastOrNull()?.id,
                        isRunning = state.running
                    )
                    logScrollState = next
                    if (shouldScroll) {
                        val lastIndex = listState.layoutInfo.totalItemsCount - 1
                        if (lastIndex >= 0) {
                            listState.animateScrollToItem(lastIndex)
                        }
                    }
                }

                val activityItems = PluginLogDisplayPolicy.group(
                    items = state.logs.takeLast(PluginLogCenter.MAX_LOGS),
                    isWarmup = { it.isWarmup },
                    keyOf = { it.id.toString() },
                    warmupActionOf = { it.warmupAction }
                )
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
                    item(key = "plugin_overview") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = plugin.description.ifBlank { schema.description },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (plugin.isUnofficial) {
                                        "Source: Local file · Unofficial — at your own risk"
                                    } else {
                                        PluginReviewPolicy.sourceLabel(plugin.hubReviewed, plugin.isIncluded)
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (plugin.hubReviewed) {
                                    ReviewedTag(
                                        description = "plugin-overview-reviewed:${plugin.id}: Reviewed — ${PluginReviewPolicy.DESCRIPTION}"
                                    )
                                }
                                if (developerContact != null) {
                                    PluginDeveloperContactButton(
                                        email = developerContact,
                                        onClick = {
                                            PluginDeveloperContact.mailto(developerContact)?.let(uriHandler::openUri)
                                        }
                                    )
                                }
                                PluginTagChips(
                                    tags = PluginTagPolicy.tags(
                                        permissions = plugin.permissions,
                                        backgroundSyncSeconds = plugin.backgroundSyncSeconds
                                    )
                                )
                                if (plugin.permissions.backgroundWork || plugin.backgroundSyncSeconds > 0) {
                                    val autoEnabled = plugin.id in state.backgroundAutoPluginIds
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .semantics {
                                                contentDescription = "plugin-background-auto:${plugin.id}:$autoEnabled"
                                            },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Background auto-updates",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = if (plugin.backgroundSyncSeconds > 0) {
                                                    "Experimental. Separate explicit opt-in; foreground " +
                                                        "service + notification, adaptive polling with backoff " +
                                                        "(manifest default ${plugin.backgroundSyncSeconds}s; " +
                                                        "plugin setting may override 1–60 min)."
                                                } else {
                                                    "Experimental. Requires your explicit opt-in; uses a " +
                                                        "foreground service + notification."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = autoEnabled,
                                            onCheckedChange = { checked ->
                                                onToggleBackgroundAuto(plugin.id, checked)
                                            },
                                            enabled = pluginEnabled && !state.running,
                                            modifier = Modifier.semantics {
                                                contentDescription = "plugin-background-auto-switch:${plugin.id}"
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "media_access") {
                        NotificationAccessCard(plugin)
                    }

                    item(key = "settings_header") {
                        Text(
                            text = "Settings",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }

                    if (!pluginEnabled) {
                        item(key = "disabled_banner") {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { contentDescription = "plugin-disabled" },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest
                            ) {
                                Text(
                                    text = "Plugin is disabled. Go back and enable it in Installed to run.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }

                    items(
                        items = fields,
                        key = { entry -> "field_${entry.key}" }
                    ) { entry ->
                        PluginField(
                            fieldKey = entry.key,
                            field = entry.value,
                            value = state.values[entry.key],
                            isSecret = entry.key in plugin.permissions.secrets ||
                                PluginPersistenceCodec.isSensitiveKey(entry.key),
                            enabled = fieldsEnabled,
                            mainViewModel = mainViewModel,
                            musicApps = state.musicApps,
                            onChange = { value -> onUpdateField(entry.key, value) },
                            onClear = { onClearField(entry.key) },
                            onAddMusic = { onOpenMusicPicker(entry.key) },
                            onAddLocation = { onOpenLocationPicker(entry.key) },
                            onAddGif = { onOpenGifPicker(entry.key) }
                        )
                    }

                    item(key = "primary_action") {
                        Button(
                            onClick = {
                                if (plugin.confirmRun) {
                                    pendingApproval = true
                                } else {
                                    onRun(PluginRunApproval.None)
                                }
                            },
                            enabled = pluginEnabled && !state.running && !state.loadingSchema,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .semantics {
                                    contentDescription = "plugin-action:${plugin.id}"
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
                                Text(plugin.actionLabel)
                            }
                        }
                    }

                    if (bannerMessage != null) {
                        item(key = "result") {
                            PluginResultBanner(ok = bannerOk, message = bannerMessage)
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
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (state.logs.isNotEmpty()) {
                                TextButton(
                                    onClick = onClearLogs,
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
                                text = "No activity yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        items(
                            items = activityItems,
                            key = { item -> item.key }
                        ) { item ->
                            when (item) {
                                is PluginLogDisplayItem.Single ->
                                    PluginLogRow(entry = item.value, timeFormat = timeFormat)
                                is PluginLogDisplayItem.WarmupGroup ->
                                    AetherionWarmupGroup(
                                        groupKey = item.key,
                                        count = item.values.size,
                                        action = item.action
                                    ) {
                                        item.values.forEach { entry ->
                                            PluginLogRow(entry = entry, timeFormat = timeFormat)
                                        }
                                    }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginResultBanner(ok: Boolean, message: String) {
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
            .semantics {
                contentDescription = "plugin-result"
                liveRegion = LiveRegionMode.Polite
            },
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
private fun PluginField(
    fieldKey: String,
    field: PluginUiField,
    value: JsonElement?,
    isSecret: Boolean,
    enabled: Boolean,
    mainViewModel: MainViewModel,
    musicApps: List<MusicAppOption> = emptyList(),
    onChange: (JsonElement) -> Unit,
    onClear: () -> Unit,
    onAddMusic: () -> Unit,
    onAddLocation: () -> Unit,
    onAddGif: () -> Unit
) {
    val displayValue = (value as? JsonPrimitive)?.takeIf { it !is JsonNull }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription =
                    "plugin-field:$fieldKey:type=${field.type}:persistent=${field.persistent}"
            },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
    Column(
        modifier = Modifier.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (field.type.lowercase()) {
            "string" -> {
                OutlinedTextField(
                    value = displayValue?.contentOrNull.orEmpty(),
                    onValueChange = { text -> onChange(JsonPrimitive(text)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = "plugin-control:$fieldKey:string" +
                                if (field.multiline) ":multiline" else ""
                        },
                    label = { Text(field.label) },
                    supportingText = fieldDescription(field),
                    singleLine = !field.multiline,
                    minLines = if (field.multiline) 2 else 1,
                    maxLines = if (field.multiline) 8 else 1,
                    enabled = enabled,
                    visualTransformation = if (isSecret) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                    keyboardOptions = if (isSecret) {
                        KeyboardOptions(keyboardType = KeyboardType.Password)
                    } else if (field.multiline) {
                        KeyboardOptions(keyboardType = KeyboardType.Text)
                    } else {
                        KeyboardOptions.Default
                    }
                )
            }

            "dropdown" -> {
                PluginDropdownField(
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
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = displayValue?.booleanOrNull ?: false,
                        onCheckedChange = { checked -> onChange(JsonPrimitive(checked)) },
                        enabled = enabled,
                        modifier = Modifier.semantics {
                            contentDescription = "plugin-control:$fieldKey:bool"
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
                        .semantics { contentDescription = "plugin-control:$fieldKey:integer" },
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
                        .semantics { contentDescription = "plugin-control:$fieldKey:oauth" }
                ) {
                    Text("Connect ${field.provider.orEmpty()} (placeholder)")
                }
            }

            "music_picker" -> {
                PickerFieldLabel(field)
                val selected = value as? JsonObject
                if (selected == null) {
                    PickerAddButton(
                        text = "Add music",
                        fieldKey = fieldKey,
                        type = "music_picker",
                        enabled = enabled,
                        onClick = onAddMusic
                    )
                } else {
                    PickerSelectionRow(
                        fieldKey = fieldKey,
                        type = "music_picker",
                        title = (selected["title"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                            .ifBlank { "Selected song" },
                        subtitle = (selected["display_artist"] as? JsonPrimitive)
                            ?.contentOrNull.orEmpty(),
                        imageUrl = (selected["cover_artwork_uri"] as? JsonPrimitive)
                            ?.contentOrNull.orEmpty(),
                        enabled = enabled,
                        mainViewModel = mainViewModel,
                        onChange = onAddMusic,
                        onClear = onClear
                    )
                }
            }

            "location_picker" -> {
                PickerFieldLabel(field)
                val selected = value as? JsonObject
                if (selected == null) {
                    PickerAddButton(
                        text = "Add location",
                        fieldKey = fieldKey,
                        type = "location_picker",
                        enabled = enabled,
                        onClick = onAddLocation
                    )
                } else {
                    PickerSelectionRow(
                        fieldKey = fieldKey,
                        type = "location_picker",
                        title = (selected["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                            .ifBlank { "Selected place" },
                        subtitle = (selected["subtitle"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                        imageUrl = "",
                        enabled = enabled,
                        mainViewModel = mainViewModel,
                        onChange = onAddLocation,
                        onClear = onClear
                    )
                }
            }

            "gif_picker" -> {
                PickerFieldLabel(field)
                val selected = value as? JsonObject
                if (selected == null) {
                    PickerAddButton(
                        text = "Add GIF",
                        fieldKey = fieldKey,
                        type = "gif_picker",
                        enabled = enabled,
                        onClick = onAddGif
                    )
                } else {
                    PickerSelectionRow(
                        fieldKey = fieldKey,
                        type = "gif_picker",
                        title = (selected["title"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                            .ifBlank { "Selected GIF" },
                        subtitle = if (
                            (selected["is_sticker"] as? JsonPrimitive)?.booleanOrNull == true
                        ) {
                            "Sticker"
                        } else {
                            "GIF"
                        },
                        imageUrl = (selected["preview_url"] as? JsonPrimitive)
                            ?.contentOrNull.orEmpty(),
                        enabled = enabled,
                        mainViewModel = mainViewModel,
                        onChange = onAddGif,
                        onClear = onClear
                    )
                }
            }

            "style_picker" -> {
                PickerFieldLabel(field)
                val selectedId = displayValue?.contentOrNull.orEmpty()
                val styles = field.styles.orEmpty()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    styles.forEach { style ->
                        StyleSwatch(
                            fieldKey = fieldKey,
                            option = style,
                            selected = selectedId == style.id,
                            enabled = enabled,
                            onClick = { onChange(JsonPrimitive(style.id)) }
                        )
                    }
                }
            }

            "app_picker" -> {
                PickerFieldLabel(field)
                val selectedPackages = (value as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?.toList()
                    .orEmpty()
                val displayApps = musicApps + selectedPackages
                    .filter { pkg -> musicApps.none { it.packageName == pkg } }
                    .map { pkg -> MusicAppOption(packageName = pkg, label = pkg) }
                if (displayApps.isEmpty()) {
                    Text(
                        text = "No installed or observed music apps found yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        displayApps.forEach { app ->
                            val checked = app.packageName in selectedPackages
                            fun toggle() {
                                val next = if (checked) {
                                    selectedPackages - app.packageName
                                } else {
                                    selectedPackages + app.packageName
                                }
                                onChange(JsonArray(next.map { JsonPrimitive(it) }))
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = enabled) { toggle() }
                                    .semantics {
                                        contentDescription = "plugin-app:$fieldKey:${app.packageName}"
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = null,
                                    enabled = enabled
                                )
                                Spacer(Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = app.packageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (app.observed) {
                                    Text(
                                        text = "observed",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    text = if (selectedPackages.isEmpty()) {
                        "No apps selected — Last.fm fallback is used."
                    } else {
                        "Local now-playing is only read from the selected app(s)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
private fun PickerFieldLabel(field: PluginUiField) {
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
}

@Composable
private fun PickerAddButton(
    text: String,
    fieldKey: String,
    type: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "plugin-control:$fieldKey:$type" }
    ) {
        Icon(Icons.Default.Add, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(text)
    }
}

@Composable
private fun PickerSelectionRow(
    fieldKey: String,
    type: String,
    title: String,
    subtitle: String,
    imageUrl: String,
    enabled: Boolean,
    mainViewModel: MainViewModel,
    onChange: () -> Unit,
    onClear: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (imageUrl.isNotBlank()) {
                NetworkImage(
                    url = imageUrl,
                    viewModel = mainViewModel,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            TextButton(
                onClick = onChange,
                enabled = enabled,
                modifier = Modifier.semantics {
                    contentDescription = "plugin-control:$fieldKey:$type"
                }
            ) {
                Text("Change")
            }
            IconButton(
                onClick = onClear,
                enabled = enabled,
                modifier = Modifier.semantics {
                    contentDescription = "plugin-control:$fieldKey:remove"
                }
            ) {
                Icon(Icons.Default.Close, contentDescription = "Remove")
            }
        }
    }
}

@Composable
private fun StyleSwatch(
    fieldKey: String,
    option: PluginStyleOption,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val background = parseHexColor(option.backgroundHex)
        ?: MaterialTheme.colorScheme.surfaceContainerHighest
    val foreground = parseHexColor(option.textHex)
        ?: MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .width(64.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics {
                contentDescription = "plugin-control:$fieldKey:style_picker:${option.id}"
                this.selected = selected
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(background)
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Aa",
                color = foreground,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = option.label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun parseHexColor(hex: String): Color? {
    if (hex.isBlank()) return null
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun PluginDropdownField(
    fieldKey: String,
    field: PluginUiField,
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
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = "plugin-control:$fieldKey:dropdown"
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
private fun fieldDescription(field: PluginUiField): (@Composable () -> Unit)? =
    if (field.description.isBlank()) {
        null
    } else {
        {
            Text(
                text = field.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

@Composable
private fun MusicPickerDialog(
    state: PluginsUiState,
    mainViewModel: MainViewModel,
    onSearch: (String) -> Unit,
    onRetry: () -> Unit,
    onSelect: (MusicPickerSelection) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf(state.musicPicker.query) }
    val picker = state.musicPicker
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pick a song") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Search songs") },
                        singleLine = true,
                        enabled = !picker.loading && !picker.searching,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearch(query) })
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { onSearch(query) },
                        enabled = !picker.loading && !picker.searching
                    ) {
                        Text("Search")
                    }
                }
                Spacer(Modifier.height(8.dp))
                when {
                    picker.loading || picker.searching -> {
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

                    picker.error != null -> {
                        Text(
                            text = picker.error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = onRetry) { Text("Try again") }
                    }

                    picker.tracks.isEmpty() -> {
                        Text(
                            text = if (picker.query.isBlank()) {
                                "No songs available right now."
                            } else {
                                "No songs found."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    else -> {
                        Text(
                            text = if (picker.query.isBlank()) "Suggested tracks" else "Results",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 300.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(
                                items = picker.tracks,
                                key = { track ->
                                    "${track.browseSessionId}:${track.audioAssetId}"
                                }
                            ) { track ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelect(track) }
                                        .semantics { contentDescription = "plugin-pick-music" }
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
private fun LocationPickerDialog(
    state: PluginsUiState,
    onSearch: (String) -> Unit,
    onSelect: (PlaceSelection) -> Unit,
    onDismiss: () -> Unit
) {
    val picker = state.locationPicker
    var query by remember { mutableStateOf(picker.query) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a location") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Search places") },
                        singleLine = true,
                        enabled = !picker.loading,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearch(query) })
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { onSearch(query) },
                        enabled = !picker.loading && query.isNotBlank()
                    ) {
                        Text("Search")
                    }
                }
                Spacer(Modifier.height(8.dp))
                when {
                    picker.loading -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Text("Searching places…")
                        }
                    }

                    picker.error != null -> {
                        Text(
                            text = picker.error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    picker.results.isEmpty() -> {
                        Text(
                            text = if (picker.query.isBlank()) {
                                "Search for a place to tag in your note."
                            } else {
                                "No places found."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 300.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(
                                items = picker.results,
                                key = { place -> "${place.id}:${place.latitude}:${place.longitude}" }
                            ) { place ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelect(place) }
                                        .semantics { contentDescription = "plugin-pick-location" }
                                        .padding(vertical = 8.dp)
                                ) {
                                    Text(
                                        text = place.name?.takeIf { it.isNotBlank() }
                                            ?: "Synthetic place",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!place.subtitle.isNullOrBlank()) {
                                        Text(
                                            text = place.subtitle.orEmpty(),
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
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun GifPickerDialog(
    state: PluginsUiState,
    mainViewModel: MainViewModel,
    onSearch: (String) -> Unit,
    onSelect: (GifSelection) -> Unit,
    onDismiss: () -> Unit
) {
    val picker = state.gifPicker
    var query by remember { mutableStateOf(picker.query) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a GIF") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Search GIFs") },
                        singleLine = true,
                        enabled = !picker.loading,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearch(query) })
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { onSearch(query) },
                        enabled = !picker.loading
                    ) {
                        Text("Search")
                    }
                }
                Spacer(Modifier.height(8.dp))
                when {
                    picker.loading -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Text("Loading GIFs…")
                        }
                    }

                    picker.error != null -> {
                        Text(
                            text = picker.error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    picker.results.isEmpty() -> {
                        Text(
                            text = "No GIFs available right now.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 340.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(
                                items = picker.results,
                                key = { index, gif -> "$index:${gif.id}" }
                            ) { index, gif ->
                                Box(
                                    modifier = Modifier
                                        .height(110.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                        .clickable { onSelect(gif) }
                                        .semantics {
                                            contentDescription = "plugin-pick-gif:$index"
                                        }
                                ) {
                                    NetworkImage(
                                        url = gif.previewUrl,
                                        viewModel = mainViewModel,
                                        modifier = Modifier.fillMaxSize()
                                    )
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
private fun PluginLogRow(
    entry: PluginLogEntry,
    timeFormat: SimpleDateFormat
) {
    val stamp = remember(entry.timestamp) { timeFormat.format(Date(entry.timestamp)) }
    Text(
        text = "[$stamp] ${entry.text}",
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "plugin-log" }
    )
}


@Composable
private fun PluginHeaderBadge(plugin: PluginDescriptor) {
    val label = when {
        plugin.hubReviewed -> PluginReviewPolicy.TAG_LABEL
        plugin.isIncluded -> "Included"
        else -> "Unofficial — at your own risk"
    }
    val description = when {
        plugin.hubReviewed ->
            "plugin-header-source:${plugin.id}: Reviewed — ${PluginReviewPolicy.DESCRIPTION}"
        plugin.isIncluded ->
            "plugin-header-source:${plugin.id}: Included — from Aetherion's app-owned manifest"
        else ->
            "plugin-header-source:${plugin.id}: Unofficial — at your own risk; no authoritative Hub manifest"
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.semantics { contentDescription = description }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}


@Composable
private fun PluginBehaviorBadge(plugin: PluginDescriptor) {
    val background = plugin.permissions.backgroundWork
    val label = when {
        plugin.backgroundSyncSeconds > 0 -> "Background fallback base ${plugin.backgroundSyncSeconds}s"
        background -> "Background work allowed"
        else -> "Foreground only"
    }
    val description = if (background) {
        "plugin-behavior:${plugin.id}: background work requested; may run or act while Aetherion is in the background"
    } else {
        "plugin-behavior:${plugin.id}: foreground only; cannot run or act while Aetherion is in the background"
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.semantics { contentDescription = description }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}


@Composable
private fun NotificationAccessCard(plugin: PluginDescriptor) {
    if (plugin.permissions.actions.none { it.equals("media.read", ignoreCase = true) }) return
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        fun refresh() {
            granted = NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.packageName)
        }
        refresh()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Now playing access",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (granted) {
                            "Granted. Media changes trigger immediate updates without network polling."
                        } else {
                            "Grant notification access to read the current song immediately and avoid polling."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (!granted) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            }
                        },
                        modifier = Modifier.semantics {
                            contentDescription = "plugin-notification-access:${plugin.id}"
                        }
                    ) {
                        Text("Open")
                    }
                }
            }
        }
    }
}
