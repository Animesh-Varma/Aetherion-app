package dev.animeshvarma.aetherion.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.animeshvarma.aetherion.MainViewModel
import androidx.compose.material3.Checkbox
import dev.animeshvarma.aetherion.plugins.HubPluginEntry
import dev.animeshvarma.aetherion.plugins.PendingPluginConsent
import dev.animeshvarma.aetherion.plugins.PluginConsentAction
import dev.animeshvarma.aetherion.plugins.PluginDescriptor
import dev.animeshvarma.aetherion.plugins.PluginPermissions
import dev.animeshvarma.aetherion.plugins.PluginsUiState
import dev.animeshvarma.aetherion.plugins.PluginsViewModel

private const val TAB_HUB = 0
private const val TAB_INSTALLED = 1

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginsScreen(
    mainViewModel: MainViewModel,
    viewModel: PluginsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(TAB_INSTALLED) }
    val installedListState = rememberLazyListState()
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) viewModel.importCustomPlugin(uri)
    }
    var pendingDelete by remember { mutableStateOf<PluginDescriptor?>(null) }
    var showImportWarning by remember { mutableStateOf(false) }

    state.pendingConsent?.let { pending ->
        PluginConsentDialog(
            pending = pending,
            onConfirm = { dontShowAgain -> viewModel.confirmConsent(dontShowAgain) },
            onCancel = viewModel::cancelConsent
        )
    }

    val selectedPlugin = state.selectedPluginId?.let { id ->
        state.plugins.firstOrNull { it.id == id }
    }
    if (selectedPlugin != null) {
        PluginSettingsScreen(
            plugin = selectedPlugin,
            pluginEnabled = selectedPlugin.id in state.enabledPluginIds,
            state = state,
            mainViewModel = mainViewModel,
            onBack = viewModel::closePlugin,
            onRetryLoad = { viewModel.requestOpenPlugin(selectedPlugin.id) },
            onUpdateField = viewModel::updateField,
            onClearField = viewModel::clearPickerField,
            onOpenMusicPicker = viewModel::openMusicPicker,
            onOpenLocationPicker = viewModel::openLocationPicker,
            onOpenGifPicker = viewModel::openGifPicker,
            onSearchMusic = viewModel::searchMusic,
            onRetryMusic = viewModel::retryMusicPicker,
            onSelectMusic = viewModel::selectMusicTrack,
            onCloseMusicPicker = viewModel::closeMusicPicker,
            onSearchLocation = viewModel::searchLocation,
            onSelectLocation = viewModel::selectLocation,
            onCloseLocationPicker = viewModel::closeLocationPicker,
            onSearchGif = viewModel::searchGif,
            onSelectGif = viewModel::selectGif,
            onCloseGifPicker = viewModel::closeGifPicker,
            onRun = viewModel::runPlugin,
            onClearLogs = viewModel::clearLogs,
            onCloseProfileView = viewModel::closeProfileView
        )
        return
    }

    pendingDelete?.let { plugin ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete ${plugin.title}?") },
            text = {
                Text(
                    "This removes the plugin from Installed and clears its saved settings. " +
                        if (plugin.module.startsWith("custom.")) {
                            "The imported plugin file will be deleted."
                        } else {
                            "Built-in plugins stay hidden until you use Restore hidden built-ins or clear app data. Reinstalling alone will not restore them."
                        }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    viewModel.deletePlugin(plugin.id)
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }

    if (showImportWarning) {
        AlertDialog(
            onDismissRequest = { showImportWarning = false },
            title = { Text("Add a custom plugin?") },
            text = {
                Text(
                    "Custom plugins run inside Aetherion's Python runtime with the same app permissions. " +
                        "Only add plugin files you trust. Choose a .py file defining top-level build_ui() and " +
                        "run() functions. Its own metadata constants are not trusted; scopes are read statically " +
                        "and shown on the consent sheet."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showImportWarning = false
                    importLauncher.launch("*/*")
                }) {
                    Text("Choose file")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportWarning = false }) { Text("Cancel") }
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
                title = { Text("Plugins") }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                modifier = Modifier.semantics { contentDescription = "plugins-tabs" }
            ) {
                Tab(
                    selected = selectedTab == TAB_HUB,
                    onClick = { selectedTab = TAB_HUB },
                    text = { Text("Hub") },
                    modifier = Modifier.semantics { contentDescription = "plugins-tab:hub" }
                )
                Tab(
                    selected = selectedTab == TAB_INSTALLED,
                    onClick = { selectedTab = TAB_INSTALLED },
                    text = { Text("Installed") },
                    modifier = Modifier.semantics { contentDescription = "plugins-tab:installed" }
                )
            }
            when (selectedTab) {
                TAB_HUB -> PluginHubTab(state = state, onSync = viewModel::syncHub)
                else -> PluginInstalledTab(
                    state = state,
                    listState = installedListState,
                    onRetry = viewModel::loadPlugins,
                    onToggle = viewModel::requestTogglePlugin,
                    onOpen = viewModel::requestOpenPlugin,
                    onAddPlugin = { showImportWarning = true },
                    onRestoreBuiltIns = viewModel::restoreBuiltInPlugins,
                    onDeletePlugin = { plugin -> pendingDelete = plugin }
                )
            }
        }
    }
}

@Composable
private fun PluginInstalledTab(
    state: PluginsUiState,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onRetry: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onOpen: (String) -> Unit,
    onAddPlugin: () -> Unit,
    onRestoreBuiltIns: () -> Unit,
    onDeletePlugin: (PluginDescriptor) -> Unit
) {
    when {
        state.loadingPlugins && state.plugins.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Loading plugins…")
                }
            }
        }

        else -> {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "add_plugin") {
                    OutlinedButton(
                        onClick = onAddPlugin,
                        enabled = !state.running,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "plugins-add" }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Add plugin")
                    }
                }
                if (state.hiddenBuiltInCount > 0) {
                    item(key = "restore_builtins") {
                        TextButton(
                            onClick = onRestoreBuiltIns,
                            enabled = !state.running,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "plugins-restore-builtins" }
                        ) {
                            Text("Restore hidden built-ins (${state.hiddenBuiltInCount})")
                        }
                    }
                }
                state.pluginMessage?.let { message ->
                    item(key = "plugin_message") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "plugins-message" },
                            shape = RoundedCornerShape(12.dp),
                            color = if (state.pluginMessageIsError) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            }
                        ) {
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.pluginMessageIsError) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
                if (state.plugins.isEmpty()) {
                    item(key = "empty_plugins") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = state.pluginLoadError ?: "No installed plugins.",
                                color = if (state.pluginLoadError != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = onRetry) { Text("Retry") }
                        }
                    }
                } else {
                    items(items = state.plugins, key = { it.id }) { plugin ->
                        PluginInstalledCard(
                            plugin = plugin,
                            enabled = plugin.id in state.enabledPluginIds,
                            togglingEnabled = !state.running,
                            onToggle = { checked -> onToggle(plugin.id, checked) },
                            onOpen = { onOpen(plugin.id) },
                            onDelete = { onDeletePlugin(plugin) }
                        )
                    }
                }
                item(key = "installed_footer") {
                    Text(
                        text = "Bundled plugins are built into Aetherion. " +
                            "Custom plugins run in the app's Python runtime; only add files you trust.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PluginInstalledCard(
    plugin: PluginDescriptor,
    enabled: Boolean,
    togglingEnabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "plugin-card:${plugin.id}" },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Box(
                        modifier = Modifier.size(42.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = plugin.title.firstOrNull()?.uppercase() ?: "?",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpen)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = plugin.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(8.dp))
                        if (plugin.version.isNotBlank() && !plugin.isUnofficial) {
                            Text(
                                text = "v${plugin.version}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (plugin.isUnofficial) {
                            Spacer(Modifier.width(8.dp))
                            PluginSourceBadge(plugin)
                        }
                    }
                    if (plugin.isBuiltIn) {
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PluginSourceBadge(plugin)
                            if (plugin.publisher.isNotBlank()) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "by ${plugin.publisher}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (plugin.hubReviewed && plugin.publisher.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "by ${plugin.publisher}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (plugin.isUnofficial) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "File SHA-256: ${plugin.hash.take(16)}…",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (plugin.description.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = plugin.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    enabled = togglingEnabled,
                    modifier = Modifier.semantics {
                        contentDescription = if (enabled) {
                            "Disable ${plugin.title}"
                        } else {
                            "Enable ${plugin.title}"
                        }
                    }
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .clickable(
                            enabled = togglingEnabled,
                            role = Role.Button
                        ) { onToggle(!enabled) }
                        .semantics {
                            contentDescription = "plugin-status-toggle:${plugin.id}"
                            stateDescription = if (enabled) "Enabled" else "Disabled"
                        }
                ) {
                    Text(
                        text = if (enabled) "Enabled" else "Disabled",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onOpen,
                        modifier = Modifier.semantics {
                            contentDescription = "plugin-settings:${plugin.id}"
                        }
                    ) {
                        Text("Settings")
                    }
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.semantics {
                            contentDescription = "plugin-delete:${plugin.id}"
                        }
                    ) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginSourceBadge(plugin: PluginDescriptor) {
    val label = when {
        plugin.hubReviewed -> "Hub reviewed"
        plugin.isBuiltIn -> "Built-in"
        else -> "Unofficial — at your own risk"
    }
    val description = when {
        plugin.hubReviewed ->
            "Hub reviewed plugin from the authoritative Aetherion Hub manifest; not a security guarantee"
        plugin.isBuiltIn -> "Built-in plugin from Aetherion's app-owned manifest"
        else -> "Unofficial plugin — at your own risk"
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.semantics {
            contentDescription = "plugin-source:${plugin.id}: ${description}"
        }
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
private fun PluginConsentDialog(
    pending: PendingPluginConsent,
    onConfirm: (dontShowAgainForHub: Boolean) -> Unit,
    onCancel: () -> Unit
) {
    val plugin = pending.descriptor
    var dontShowAgain by remember(pending) { mutableStateOf(false) }
    val title = when (pending.action) {
        PluginConsentAction.INSTALL -> "Install ${plugin.title}?"
        PluginConsentAction.ENABLE -> "Enable ${plugin.title}?"
        PluginConsentAction.OPEN -> "Allow ${plugin.title}?"
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Plugin details",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                ConsentLine("Publisher", if (plugin.isUnofficial) "Unverified" else plugin.publisher)
                ConsentLine("Version", if (plugin.isUnofficial) "Unverified" else plugin.version)
                ConsentLine(
                    "Source",
                    when {
                        plugin.isUnofficial -> "Local file"
                        plugin.hubReviewed -> "Aetherion Hub"
                        else -> "Built-in"
                    }
                )
                ConsentLine("Bundle SHA-256", plugin.hash.ifBlank { "Not available" })

                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Permissions requested",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    permissionItems(plugin).forEach { line ->
                        PermissionBullet(line)
                    }
                }
                if (pending.permissionsExpanded) {
                    Text(
                        text = "This update asks for additional permissions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    text = if (plugin.permissions.backgroundWork) {
                        "Background work requested: this plugin may run or act while Aetherion is in the background."
                    } else {
                        "Foreground only: this plugin cannot run or act while Aetherion is in the background."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (plugin.permissions.backgroundWork) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Text(
                    text = "Plugins run in-process in Aetherion's Python runtime with app permissions; " +
                        "Python plugins are not sandboxed.",
                    style = MaterialTheme.typography.bodySmall
                )
                if (plugin.isUnofficial) {
                    Text(
                        text = "Unofficial plugin — at your own risk. It has no authoritative Hub manifest.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (plugin.hubReviewed) {
                    Text(
                        text = "Hub reviewed means listed in the authoritative Aetherion Hub manifest; it is not a security guarantee.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (plugin.hubReviewed) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { dontShowAgain = !dontShowAgain },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = dontShowAgain,
                            onCheckedChange = { dontShowAgain = it }
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Don't show this again for already-consented Hub plugin " +
                                "updates while their scopes stay the same (new Hub installs still ask)",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(dontShowAgain) }) {
                Text(
                    when (pending.action) {
                        PluginConsentAction.INSTALL -> "Install"
                        PluginConsentAction.ENABLE -> "Enable"
                        PluginConsentAction.OPEN -> "Continue"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
    )
}

@Composable
private fun ConsentLine(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace
        )
    }
}

private fun permissionItems(plugin: PluginDescriptor): List<String> {
    val permissions = plugin.permissions
    val items = mutableListOf<String>()
    for (action in permissions.actions) {
        items += when (action.lowercase()) {
            "notes.read" -> "Read your Notes"
            "notes.create" -> "Create or replace your Note"
            "notes.delete" -> "Delete your Note"
            "profile.read" -> "View profiles you can open"
            "media.read" -> "See what's playing on this device"
            else -> "Action: $action"
        }
    }
    if (permissions.networkDomains.isNotEmpty()) {
        items += "Connect to ${permissions.networkDomains.joinToString(", ")}"
    }
    if (permissions.storage) items += "Save plugin settings on this device"
    if (permissions.secrets.isNotEmpty()) {
        items += "Store secret values: ${permissions.secrets.joinToString(", ")}"
    }
    items += if (permissions.backgroundWork) {
        "Run in the background"
    } else {
        "Run only while Aetherion is open"
    }
    if (permissions.noStep) {
        items += "Skip automatic native preparation steps"
    }
    if (plugin.backgroundSyncSeconds > 0) {
        items += "Auto-update every ${plugin.backgroundSyncSeconds} seconds while enabled"
    }
    if (items.isEmpty()) items += "No host permissions requested"
    return items
}

@Composable
private fun PermissionBullet(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "•",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(12.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun PluginHubTab(
    state: PluginsUiState,
    onSync: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = "plugin-hub-list" },
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "hub_header") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Plugin Hub",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            val sourceLabel = when {
                                state.hubFromCache -> "Cached metadata"
                                else -> "Bundled snapshot"
                            }
                            val updated = state.hubUpdated.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                            Text(
                                text = "$sourceLabel$updated · manifest + README only",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = onSync,
                            enabled = !state.hubSyncing,
                            modifier = Modifier.semantics {
                                contentDescription = "plugin-hub-sync"
                            }
                        ) {
                            if (state.hubSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Syncing…")
                            } else {
                                Text("Sync")
                            }
                        }
                    }
                    Text(
                        text = "Hub plugins come from the public Aetherion-hub metadata feed. " +
                            "Syncing downloads manifests and READMEs only, never plugin code.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    state.hubMessage?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    state.hubError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
        if (state.hubLoading) {
            item(key = "hub_loading") {
                Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else if (state.hubPlugins.isEmpty()) {
            item(key = "hub_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Text(
                        text = "No Hub metadata cached yet. Tap Sync when online.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(items = state.hubPlugins, key = { it.id }) { entry ->
                HubPluginCard(entry)
            }
        }
    }
}

@Composable
private fun HubPluginCard(entry: HubPluginEntry) {
    val manifest = entry.manifest
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "hub-plugin:${entry.id}" },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = manifest.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "v${manifest.version}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = "Hub reviewed",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            if (manifest.publisher.isNotBlank()) {
                Text(
                    text = "by ${manifest.publisher}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (manifest.description.isNotBlank()) {
                Text(
                    text = manifest.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (entry.readme.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Text(
                        text = entry.readme.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}
