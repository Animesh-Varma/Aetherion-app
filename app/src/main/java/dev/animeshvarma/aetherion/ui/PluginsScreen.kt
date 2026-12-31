package dev.animeshvarma.aetherion.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.animeshvarma.aetherion.MainViewModel
import androidx.compose.material3.Checkbox
import dev.animeshvarma.aetherion.plugins.PluginDeveloperContact
import dev.animeshvarma.aetherion.plugins.HubPluginEntry
import dev.animeshvarma.aetherion.plugins.PendingPluginConsent
import dev.animeshvarma.aetherion.plugins.PluginConsentAction
import dev.animeshvarma.aetherion.plugins.PluginConsentFlowPolicy
import dev.animeshvarma.aetherion.plugins.PluginDescriptor
import dev.animeshvarma.aetherion.plugins.PluginPermissions
import dev.animeshvarma.aetherion.plugins.PluginReviewPolicy
import dev.animeshvarma.aetherion.plugins.PluginTagPolicy
import dev.animeshvarma.aetherion.plugins.PluginUpdateInfo
import dev.animeshvarma.aetherion.plugins.PluginUpdatePolicy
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
    LaunchedEffect(state.pluginMessage, state.pluginMessageIsError) {
        if (state.pluginMessage != null) {
            delay(4000L)
            viewModel.clearPluginMessage()
        }
    }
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
            onConfirm = { dontShowAgain, allowBackgroundAuto ->
                viewModel.confirmConsent(dontShowAgain, allowBackgroundAuto)
            },
            onCancel = viewModel::cancelConsent
        )
    }

    val selectedPlugin = state.selectedPluginId?.let { id ->
        state.plugins.firstOrNull { it.id == id }
    }
    val selectedHub = state.selectedHubPluginId?.let { id ->
        state.hubPlugins.firstOrNull { it.id == id }
    }
    if (selectedHub != null) {
        HubPluginDetailScreen(
            entry = selectedHub,
            state = state,
            onBack = viewModel::closeHubPlugin,
            onInstall = {
                viewModel.requestHubInstall(
                    selectedHub.id,
                    forceConsent = state.plugins.any { it.id == selectedHub.id }
                )
            },
            onRefresh = viewModel::syncHub
        )
        return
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
            onCloseProfileView = viewModel::closeProfileView,
            onToggleBackgroundAuto = viewModel::setBackgroundAutoOptIn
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
                            "Included app plugins stay hidden until you use Restore hidden included plugins or clear app data. Reinstalling alone will not restore them."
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
                TAB_HUB -> PluginHubTab(
                    state = state,
                    onSync = viewModel::syncHub,
                    onOpenHub = viewModel::openHubPlugin
                )
                else -> PluginInstalledTab(
                    state = state,
                    listState = installedListState,
                    onRetry = viewModel::loadPlugins,
                    onToggle = viewModel::requestTogglePlugin,
                    onOpen = viewModel::requestOpenPlugin,
                    onAddPlugin = { showImportWarning = true },
                    onRestoreBuiltIns = viewModel::restoreBuiltInPlugins,
                    onDeletePlugin = { plugin -> pendingDelete = plugin },
                    onUpdateHub = { id -> viewModel.requestHubInstall(id, forceConsent = true) }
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
    onDeletePlugin: (PluginDescriptor) -> Unit,
    onUpdateHub: (String) -> Unit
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp),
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
                            Text("Restore hidden included plugins (${state.hiddenBuiltInCount})")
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
                                text = state.pluginLoadError
                                    ?: "No installed plugins yet. Install one from the Hub tab or add a local .py plugin.",
                                color = if (state.pluginLoadError != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                textAlign = TextAlign.Center
                            )
                            if (state.pluginLoadError != null) {
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = onRetry) { Text("Retry") }
                            }
                        }
                    }
                } else {
                    items(items = state.plugins, key = { it.id }) { plugin ->
                        val updateInfo = PluginUpdatePolicy.updateInfo(
                            installed = plugin,
                            hubEntry = state.hubPlugins.firstOrNull { it.id == plugin.id }
                        )
                        PluginInstalledCard(
                            plugin = plugin,
                            enabled = plugin.id in state.enabledPluginIds,
                            togglingEnabled = !state.running,
                            updateInfo = updateInfo,
                            updating = state.hubInstalling,
                            onToggle = { checked -> onToggle(plugin.id, checked) },
                            onOpen = { onOpen(plugin.id) },
                            onDelete = { onDeletePlugin(plugin) },
                            onUpdate = { onUpdateHub(plugin.id) }
                        )
                    }
                }
                item(key = "installed_footer") {
                    Text(
                        text = "Hub plugins are installed from the Hub on request. " +
                            "Custom plugins run in the app's Python runtime; only add files you trust.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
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
    updateInfo: PluginUpdateInfo?,
    updating: Boolean,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onUpdate: () -> Unit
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
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                PluginLogo(
                    logo = plugin.logo,
                    title = plugin.title,
                    size = 42.dp,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpen),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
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
                        if (plugin.version.isNotBlank() && !plugin.isUnofficial) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "v${plugin.version}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (!plugin.isUnofficial && plugin.publisher.isNotBlank()) {
                        Text(
                            text = "by ${plugin.publisher}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = PluginReviewPolicy.sourceLabel(plugin.hubReviewed, plugin.isIncluded),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PluginSourceBadge(plugin)
                    }
                    if (plugin.description.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = plugin.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
            if (plugin.isUnofficial) {
                Text(
                    text = "SHA-256 ${plugin.hash}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            PluginTagChips(
                tags = PluginTagPolicy.tags(
                    permissions = plugin.permissions,
                    backgroundSyncSeconds = plugin.backgroundSyncSeconds
                ),
                maxTags = 5
            )
            plugin.compatibilityIssue?.let { issue ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "plugin-compatibility:${plugin.id}" },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = issue,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
            if (updateInfo != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "plugin-update:${plugin.id}" },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = PluginUpdatePolicy.summary(updateInfo),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onUpdate,
                            enabled = !updating,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(32.dp)
                                .semantics {
                                    contentDescription = "plugin-update-button:${plugin.id}"
                                }
                        ) {
                            Text("Update", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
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
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onOpen,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(36.dp)
                            .semantics {
                                contentDescription = "plugin-settings:${plugin.id}"
                            }
                    ) {
                        Text("Settings", style = MaterialTheme.typography.labelLarge)
                    }
                    TextButton(
                        onClick = onDelete,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(36.dp)
                            .semantics {
                                contentDescription = "plugin-delete:${plugin.id}"
                            }
                    ) {
                        Text(
                            "Delete",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginSourceBadge(plugin: PluginDescriptor) {
    if (plugin.hubReviewed) {
        ReviewedTag(
            description = "plugin-source:${plugin.id}: Reviewed — ${PluginReviewPolicy.DESCRIPTION}"
        )
        return
    }
    val label = if (plugin.isIncluded) "Included" else "Unofficial — at your own risk"
    val description = if (plugin.isIncluded) {
        "Included app-owned plugin from Aetherion's own manifest"
    } else {
        "Unofficial plugin — at your own risk"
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
    onConfirm: (dontShowAgainForHub: Boolean, allowBackgroundAuto: Boolean) -> Unit,
    onCancel: () -> Unit
) {
    val plugin = pending.descriptor
    var dontShowAgain by remember(pending) { mutableStateOf(false) }
    var allowBackgroundAuto by remember(pending) { mutableStateOf(false) }
    val supportsBackgroundAuto = plugin.permissions.backgroundWork && plugin.backgroundSyncSeconds > 0

    if (pending.action == PluginConsentAction.BACKGROUND) {
        AlertDialog(
            onDismissRequest = onCancel,
            title = { Text("Allow background auto-updates for ${plugin.title}?") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Background auto-updates are experimental. They keep Aetherion's foreground " +
                            "service and notification active so this plugin can update while the app is " +
                            "in the background, and may poll its allowed network host with adaptive " +
                            "backoff when idle."
                    )
                    if (plugin.backgroundSyncSeconds > 0) {
                        Text(
                            "Manifest fallback base interval: every ${plugin.backgroundSyncSeconds} " +
                                "seconds while enabled; a plugin's poll setting may override this " +
                                "(adaptive backoff extends the interval when nothing changes)."
                        )
                    }
                    Text(
                        "You can turn this off at any time in the plugin settings. Disabling the " +
                            "plugin or changing its scopes/interval requires fresh consent."
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { onConfirm(false, true) }) { Text("Allow background updates") }
            },
            dismissButton = {
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        )
        return
    }

    val lastStep = PluginConsentFlowPolicy.LAST_STEP
    var step by remember(pending) { mutableIntStateOf(0) }
    val actionTitle = when (pending.action) {
        PluginConsentAction.INSTALL -> "Install ${plugin.title}?"
        PluginConsentAction.ENABLE -> "Enable ${plugin.title}?"
        PluginConsentAction.OPEN -> "Allow ${plugin.title}?"
        PluginConsentAction.HUB_INSTALL -> "Install ${plugin.title} from Hub?"
        PluginConsentAction.BACKGROUND -> "Allow background auto-updates?"
    }
    val dialogTitle = when (step) {
        0 -> actionTitle
        1 -> "Permissions requested"
        else -> "Review and confirm"
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(dialogTitle) },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .semantics {
                        contentDescription = "plugin-consent-step:${pending.action}:$step"
                    },
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (step) {
                    0 -> {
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
                                else -> "Included"
                            }
                        )
                        ConsentLine("Bundle SHA-256", plugin.hash.ifBlank { "Not available" })
                        if (pending.permissionsExpanded) {
                            Text(
                                text = "This update asks for additional permissions or scopes.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (pending.backgroundSyncChanged) {
                            Text(
                                text = "This update changes the background auto-update interval. " +
                                    "Background auto-updates must be opted in again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            text = "Tap Next to review the permissions requested by this plugin.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    1 -> {
                        PluginTagChips(
                            tags = PluginTagPolicy.tags(
                                permissions = plugin.permissions,
                                backgroundSyncSeconds = plugin.backgroundSyncSeconds
                            )
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            permissionItems(plugin).forEach { line ->
                                PermissionBullet(line)
                            }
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
                        if (supportsBackgroundAuto) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { allowBackgroundAuto = !allowBackgroundAuto },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = allowBackgroundAuto,
                                    onCheckedChange = { allowBackgroundAuto = it }
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Allow background auto-updates for this plugin (separate explicit " +
                                        "opt-in, experimental; foreground service + notification, adaptive " +
                                        "fallback polling). Leave unchecked unless you want it.",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Text(
                            text = "Tap Next to review the final confirmation.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> {
                        if (pending.action == PluginConsentAction.HUB_INSTALL) {
                            Text(
                                text = "You opened this plugin page and chose Install. The bundle (.py) is " +
                                    "downloaded only after you confirm and is verified against the manifest " +
                                    "SHA-256; it runs in Aetherion's restricted in-process Python sandbox " +
                                    "(AST/runtime allowlists, not OS-process isolation).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            text = "Plugins run in a restricted in-process Python sandbox with app " +
                                "permissions; this is not OS-process isolation.",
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
                                text = "Reviewed means the plugin was looked over for safety before " +
                                    "listing. It is not a guarantee and does not prevent mistakes or " +
                                    "negligence by plugin authors or users — always check the permissions " +
                                    "it requests and do your own diligence.",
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
                                    text = "Don't show this again for this plugin's Hub updates while its " +
                                        "scopes and background sync interval stay unchanged (new installs, " +
                                        "scope changes and interval changes still ask)",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (step < lastStep) {
                TextButton(onClick = { step += 1 }) {
                    Text("Next")
                }
            } else {
                TextButton(
                    onClick = { onConfirm(dontShowAgain, allowBackgroundAuto) },
                    enabled = PluginConsentFlowPolicy.confirmEnabled(pending.action, step)
                ) {
                    Text(PluginConsentFlowPolicy.confirmLabel(pending.action))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (step > 0) step -= 1 else onCancel() }) {
                Text(if (step > 0) "Back" else "Cancel")
            }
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
        items += "Background fallback polling: manifest default ${plugin.backgroundSyncSeconds}s " +
            "(plugin settings may override 1–60 min; local now-playing stays event-driven)"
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
internal fun PluginDeveloperContactButton(email: String, onClick: () -> Unit) {
    Text(
        text = "Developer contact: $email",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Developer contact: $email" }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PluginHubTab(
    state: PluginsUiState,
    onSync: () -> Unit,
    onOpenHub: (String) -> Unit
) {
    val uriHandler = LocalUriHandler.current
    PullToRefreshBox(
        isRefreshing = state.hubSyncing,
        onRefresh = onSync,
        modifier = Modifier.fillMaxSize()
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
                                val status = when {
                                    state.hubSyncing -> "Syncing metadata…"
                                    state.hubUpdated.isNotBlank() -> "Ready · metadata ${state.hubUpdated}"
                                    else -> "Ready · pull down to refresh"
                                }
                                Text(
                                    text = status,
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
                            text = "Curated plugins listed in the Aetherion Hub (looked over for " +
                                "safety before listing; not a guarantee — always check permissions " +
                                "and do your own diligence). Sync refreshes metadata, READMEs and " +
                                "logos only; bundle code downloads only after you open a plugin " +
                                "and confirm the install consent.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { uriHandler.openUri(PluginHubLinks.OPERATIONS_URL) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription = PluginHubLinks.OPERATIONS_CONTENT_DESCRIPTION
                                }
                        ) {
                            Text(PluginHubLinks.OPERATIONS_LABEL)
                        }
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
                            text = "No Hub metadata cached yet. Tap Sync or pull down when online.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(items = state.hubPlugins, key = { it.id }) { entry ->
                    HubPluginCard(
                        entry = entry,
                        installed = state.plugins.firstOrNull { it.id == entry.id },
                        onClick = { onOpenHub(entry.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun HubPluginCard(
    entry: HubPluginEntry,
    installed: PluginDescriptor?,
    onClick: () -> Unit
) {
    val manifest = entry.manifest
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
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
                PluginLogo(
                    logo = entry.logo,
                    title = manifest.title,
                    size = 42.dp,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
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
                    }
                    if (manifest.publisher.isNotBlank()) {
                        Text(
                            text = "by ${manifest.publisher}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ReviewedTag(
                            description = "hub-reviewed:${manifest.id}: Reviewed — ${PluginReviewPolicy.DESCRIPTION}"
                        )
                    }
                }
            }
            if (manifest.description.isNotBlank()) {
                Text(
                    text = manifest.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            PluginTagChips(
                tags = PluginTagPolicy.tags(
                    permissions = manifest.permissions,
                    backgroundSyncSeconds = manifest.backgroundSyncSeconds
                ),
                maxTags = 4
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val status = when {
                    installed == null -> "Not installed"
                    installed.version == manifest.version && installed.hash.equals(manifest.hash, ignoreCase = true) -> "Installed"
                    else -> "Update available"
                }
                Text(
                    text = "$status · README in plugin page",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "View →",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HubPluginDetailScreen(
    entry: HubPluginEntry,
    state: PluginsUiState,
    onBack: () -> Unit,
    onInstall: () -> Unit,
    onRefresh: () -> Unit
) {
    val manifest = entry.manifest
    val uriHandler = LocalUriHandler.current
    val developerContact = PluginDeveloperContact.valid(manifest.developerEmail)
    val installed = state.plugins.firstOrNull { it.id == manifest.id }
    val bundledBuiltIn = manifest.module.startsWith("plugins.") ||
        (installed != null && installed.isIncluded)
    BackHandler { if (!state.hubInstalling) onBack() }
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
                        enabled = !state.hubInstalling,
                        modifier = Modifier.semantics { contentDescription = "hub-plugin-back" }
                    ) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back to Hub")
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PluginLogo(
                            logo = entry.logo,
                            title = manifest.title,
                            size = 32.dp,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = manifest.title.ifBlank { entry.id },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "v${manifest.version}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.hubSyncing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
        ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "hub_detail_overview") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PluginLogo(
                                logo = entry.logo,
                                title = manifest.title,
                                size = 52.dp,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                if (manifest.publisher.isNotBlank()) {
                                    Text(
                                        text = "by ${manifest.publisher}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "v${manifest.version}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    ReviewedTag(
                                        description = "hub-detail-reviewed:${manifest.id}: Reviewed — ${PluginReviewPolicy.DESCRIPTION}"
                                    )
                                }
                            }
                        }
                        if (manifest.description.isNotBlank()) {
                            Text(
                                text = manifest.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (developerContact != null) {
                            PluginDeveloperContactButton(
                                email = developerContact,
                                onClick = { PluginDeveloperContact.mailto(developerContact)?.let(uriHandler::openUri) }
                            )
                        }
                        PluginTagChips(
                            tags = PluginTagPolicy.tags(
                                permissions = manifest.permissions,
                                backgroundSyncSeconds = manifest.backgroundSyncSeconds
                            )
                        )
                        Text(
                            text = "Reviewed means the plugin was looked over for safety before " +
                                "listing. It is not a guarantee and does not prevent mistakes or " +
                                "negligence by plugin authors or users — always check the permissions " +
                                "it requests and do your own diligence. Plugins run in a restricted " +
                                "in-process Python sandbox (not OS-process isolation).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ConsentLine("Bundle SHA-256", manifest.hash.ifBlank { "Not available" })
                    }
                }
            }
            item(key = "hub_detail_readme") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "README",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (entry.readme.isBlank()) {
                            Text(
                                text = "No README is included for this plugin.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            MarkdownContent(markdown = entry.readme)
                        }
                    }
                }
            }
            item(key = "hub_detail_permissions") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Permissions and background behaviour",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        permissionItems(
                            PluginDescriptor(
                                module = manifest.module,
                                id = manifest.id,
                                title = manifest.title,
                                description = manifest.description,
                                version = manifest.version,
                                publisher = manifest.publisher,
                                developerEmail = manifest.developerEmail,
                                source = "hub",
                                hubReviewed = true,
                                hash = manifest.hash,
                                permissions = manifest.permissions,
                                backgroundSyncSeconds = manifest.backgroundSyncSeconds
                            )
                        ).forEach { PermissionBullet(it) }
                    }
                }
            }
            item(key = "hub_detail_action") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val installedSame = installed?.source == "hub" &&
                        installed.version == manifest.version &&
                        installed.hash.equals(manifest.hash, ignoreCase = true)
                    when {
                        bundledBuiltIn -> {
                            Text(
                                text = "Included as an app plugin in this build. No Hub install is " +
                                    "needed for this entry.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        installedSame -> {
                            Text(
                                text = "Installed from the Hub.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        else -> {
                            if (installed != null) {
                                val updateInfo = PluginUpdatePolicy.updateInfo(installed, entry)
                                if (updateInfo != null) {
                                    Text(
                                        text = PluginUpdatePolicy.summary(updateInfo),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.semantics {
                                            contentDescription = "hub-plugin-update:${entry.id}"
                                        }
                                    )
                                }
                            }
                            Button(
                                onClick = onInstall,
                                enabled = !state.hubInstalling,
                                modifier = Modifier.semantics { contentDescription = "hub-plugin-install:${entry.id}" }
                            ) {
                                if (state.hubInstalling) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Installing…")
                                } else {
                                    Text(if (installed != null) "Update" else "Install")
                                }
                            }
                            Text(
                                text = "Install downloads the .py bundle only after the explicit " +
                                    "consent flow; its SHA-256 and declared scopes are verified " +
                                    "against this manifest.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    state.hubActionMessage?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    state.hubActionError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
        }
    }
}
