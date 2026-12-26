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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.animeshvarma.aetherion.MainViewModel
import dev.animeshvarma.aetherion.plugins.PluginDescriptor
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
            onRetryLoad = { viewModel.openPlugin(selectedPlugin.id) },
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

    var selectedTab by rememberSaveable { mutableIntStateOf(TAB_INSTALLED) }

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
                TAB_HUB -> PluginHubTab(state = state, onRefresh = viewModel::refreshHub)
                else -> PluginInstalledTab(
                    state = state,
                    onRetry = viewModel::loadPlugins,
                    onToggle = viewModel::togglePlugin,
                    onOpen = viewModel::openPlugin
                )
            }
        }
    }
}

@Composable
private fun PluginInstalledTab(
    state: PluginsUiState,
    onRetry: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onOpen: (String) -> Unit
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

        state.plugins.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = state.pluginLoadError ?: "No plugins installed.",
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
        }

        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(items = state.plugins, key = { it.id }) { plugin ->
                    PluginInstalledCard(
                        plugin = plugin,
                        enabled = plugin.id in state.enabledPluginIds,
                        togglingEnabled = !state.running,
                        onToggle = { checked -> onToggle(plugin.id, checked) },
                        onOpen = { onOpen(plugin.id) }
                    )
                }
                item(key = "installed_footer") {
                    Text(
                        text = "Plugins are bundled from the app's Python plugins package. " +
                            "Open Settings to configure a plugin.",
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
    onOpen: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "plugin-card:${plugin.id}" }
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = plugin.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = "v${plugin.version}",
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
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    enabled = togglingEnabled,
                    modifier = Modifier.semantics {
                        contentDescription = "plugin-toggle:${plugin.id}"
                    }
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (enabled) "Enabled" else "Disabled",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                TextButton(
                    onClick = onOpen,
                    modifier = Modifier.semantics {
                        contentDescription = "plugin-settings:${plugin.id}"
                    }
                ) {
                    Text("Settings")
                }
            }
        }
    }
}

@Composable
private fun PluginHubTab(
    state: PluginsUiState,
    onRefresh: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "plugin-hub-offline" }
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Plugin Hub",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                if (state.hubLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Checking the Hub…")
                } else {
                    Text(
                        text = state.hubOfflineMessage
                            ?: "The plugin hub repository isn't online yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Plugins from the Hub repository will appear here once it is online. " +
                            "Bundled plugins are available in the Installed tab.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onRefresh,
                    enabled = !state.hubLoading,
                    modifier = Modifier.semantics { contentDescription = "plugin-hub-refresh" }
                ) {
                    Text("Check again")
                }
            }
        }
    }
}
