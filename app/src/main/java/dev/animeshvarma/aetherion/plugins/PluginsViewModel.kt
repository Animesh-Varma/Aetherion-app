package dev.animeshvarma.aetherion.plugins

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.animeshvarma.aetherion.AppForegroundState
import dev.animeshvarma.aetherion.media.MusicAppCatalog
import dev.animeshvarma.aetherion.media.MusicAppOption
import dev.animeshvarma.aetherion.media.NowPlayingState
import dev.animeshvarma.aetherion.network.SessionWarmUp
import dev.animeshvarma.aetherion.notes.GifSelection
import dev.animeshvarma.aetherion.notes.MusicPickerSelection
import dev.animeshvarma.aetherion.notes.NotesOutcome
import dev.animeshvarma.aetherion.network.WarmupLog
import dev.animeshvarma.aetherion.notes.NotesPickerClient
import dev.animeshvarma.aetherion.notes.PlaceSelection
import dev.animeshvarma.aetherion.profile.ViewedProfile
import dev.animeshvarma.aetherion.service.PluginSyncController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

data class PluginLogEntry(
    val id: Long,
    val timestamp: Long,
    val text: String,
    val isWarmup: Boolean = false,
    val warmupAction: String? = null
)

data class MusicPickerUiState(
    val fieldKey: String? = null,
    val tracks: List<MusicPickerSelection> = emptyList(),
    val loading: Boolean = false,
    val searching: Boolean = false,
    val query: String = "",
    val error: String? = null
)

data class LocationPickerUiState(
    val fieldKey: String? = null,
    val results: List<PlaceSelection> = emptyList(),
    val loading: Boolean = false,
    val query: String = "",
    val error: String? = null
)

data class GifPickerUiState(
    val fieldKey: String? = null,
    val results: List<GifSelection> = emptyList(),
    val loading: Boolean = false,
    val query: String = "",
    val error: String? = null
)

enum class PluginConsentAction { OPEN, ENABLE, INSTALL, HUB_INSTALL, BACKGROUND }

data class PendingPluginConsent(
    val descriptor: PluginDescriptor,
    val action: PluginConsentAction,
    val permissionsExpanded: Boolean = false,
    val openAfterConfirm: Boolean = false,
    val backgroundSyncChanged: Boolean = false,
    val hubEntry: HubPluginEntry? = null
)

data class PluginsUiState(
    val plugins: List<PluginDescriptor> = emptyList(),
    val loadingPlugins: Boolean = true,
    val pluginLoadError: String? = null,
    val pluginMessage: String? = null,
    val pluginMessageIsError: Boolean = false,
    val enabledPluginIds: Set<String> = emptySet(),
    val backgroundAutoPluginIds: Set<String> = emptySet(),
    val selectedPluginId: String? = null,
    val loadedPluginId: String? = null,
    val schema: PluginUiSchema? = null,
    val values: Map<String, JsonElement> = emptyMap(),
    val persistedValues: Map<String, JsonElement> = emptyMap(),
    val loadingSchema: Boolean = false,
    val running: Boolean = false,
    val logs: List<PluginLogEntry> = emptyList(),
    val resultMessage: String? = null,
    val resultOk: Boolean? = null,
    val errorMessage: String? = null,
    val profileView: ViewedProfile? = null,
    val musicPicker: MusicPickerUiState = MusicPickerUiState(),
    val locationPicker: LocationPickerUiState = LocationPickerUiState(),
    val gifPicker: GifPickerUiState = GifPickerUiState(),
    val hubLoading: Boolean = true,
    val hubPlugins: List<HubPluginEntry> = emptyList(),
    val hubUpdated: String = "",
    val hubFromCache: Boolean = false,
    val hubSyncing: Boolean = false,
    val hubMessage: String? = null,
    val hubError: String? = null,
    val selectedHubPluginId: String? = null,
    val hubInstalling: Boolean = false,
    val hubActionMessage: String? = null,
    val hubActionError: String? = null,
    val hiddenBuiltInCount: Int = 0,
    val pendingConsent: PendingPluginConsent? = null,
    val musicApps: List<MusicAppOption> = emptyList()
)

@HiltViewModel
class PluginsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatcher: PluginActionDispatcher,
    private val store: PluginPersistenceStore,
    private val secretStore: PluginSecretStore,
    private val manifestRepository: PluginManifestRepository,
    private val sessionWarmUp: SessionWarmUp,
    private val notesPickerClient: NotesPickerClient,
    private val hubRepository: PluginHubRepository,
    private val pluginFiles: PluginFiles,
    private val appForegroundState: AppForegroundState,
    private val logCenter: PluginLogCenter,
    private val pluginSyncController: PluginSyncController,
    private val musicAppCatalog: MusicAppCatalog,
    private val nowPlayingState: NowPlayingState
) : ViewModel() {

    private val _state = MutableStateFlow(PluginsUiState())
    val state: StateFlow<PluginsUiState> = _state.asStateFlow()

    private val lock = Any()
    private val logId = AtomicLong(0)
    private var pendingStagedImport: StagedPluginImport? = null
    private val unofficialSessionConsent = mutableMapOf<String, UnofficialConsentSnapshot>()

    init {
        loadPlugins()
        refreshHub()
        viewModelScope.launch {
            nowPlayingState.observedPackages.collect {
                refreshMusicApps()
            }
        }
    }

    private fun refreshMusicApps() {
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) {
                musicAppCatalog.availableApps(nowPlayingState.observedPackages.value)
            }
            synchronized(lock) {
                _state.value = _state.value.copy(musicApps = apps)
            }
        }
    }

    fun loadPlugins() {
        synchronized(lock) {
            _state.value = _state.value.copy(loadingPlugins = true, pluginLoadError = null)
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val discovered = PluginRuntime.listPlugins(context)
                    val all = manifestRepository.resolveAll(discovered)
                    // Drop stored secrets that the current authoritative manifest no longer grants
                    // (e.g. Euterpe migrated from an API key to username-only).
                    for (descriptor in all) {
                        secretStore.retainOnly(descriptor.id, descriptor.permissions.secrets.toSet())
                    }
                    val visible = all.filterNot { store.isDeleted(it.id) }
                    val hiddenBuiltIns = manifestRepository.bundledManifest()
                        .count { store.isDeleted(it.id) }
                    val enabled = visible.filter { store.isEnabled(it.id) && !consentRequired(it) }
                        .map { it.id }
                        .toSet()
                    val auto = visible.filter { store.isBackgroundAutoOptIn(it.id) }
                        .map { it.id }
                        .toSet()
                    Triple(
                        visible,
                        Pair(enabled, auto),
                        hiddenBuiltIns
                    )
                }
            }
            val availableMusicApps = withContext(Dispatchers.IO) {
                musicAppCatalog.availableApps(nowPlayingState.observedPackages.value)
            }
            result.onSuccess { (plugins, enabledAndAuto, hiddenBuiltIns) ->
                val (enabled, auto) = enabledAndAuto
                synchronized(lock) {
                    val selected = _state.value.selectedPluginId
                        ?.takeIf { id -> plugins.any { it.id == id } }
                    val selectedHub = _state.value.selectedHubPluginId
                        ?.takeIf { id -> _state.value.hubPlugins.any { it.id == id } }
                    _state.value = _state.value.copy(
                        plugins = plugins,
                        loadingPlugins = false,
                        pluginLoadError = null,
                        enabledPluginIds = enabled,
                        backgroundAutoPluginIds = auto,
                        hiddenBuiltInCount = hiddenBuiltIns,
                        selectedPluginId = selected,
                        selectedHubPluginId = selectedHub,
                        musicApps = availableMusicApps
                    )
                }
                pluginSyncController.refresh()
            }.onFailure { throwable ->
                val message = PluginLogSanitizer.sanitize(
                    throwable.message ?: "Unable to load plugins."
                ).ifBlank { "Unable to load plugins." }
                synchronized(lock) {
                    _state.value = _state.value.copy(
                        loadingPlugins = false,
                        pluginLoadError = message
                    )
                }
            }
        }
    }

    fun refreshHub() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) { hubRepository.localSnapshot() }
            val fromCache = withContext(Dispatchers.IO) { hubRepository.isFromCache() }
            synchronized(lock) {
                val current = _state.value
                _state.value = current.copy(
                    hubPlugins = snapshot.plugins,
                    hubUpdated = snapshot.updated,
                    hubFromCache = fromCache,
                    hubLoading = false,
                    hubError = null,
                    plugins = attachHubLogos(current.plugins, snapshot.plugins)
                )
            }
        }
    }

    fun syncHub() {
        if (_state.value.hubSyncing) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                hubSyncing = true,
                hubMessage = null,
                hubError = null
            )
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { hubRepository.sync() }
            }
            val outcome = result.getOrNull()
            synchronized(lock) {
                val current = _state.value
                _state.value = when (outcome) {
                    is HubSyncOutcome.Success -> current.copy(
                        hubSyncing = false,
                        hubLoading = false,
                        hubPlugins = outcome.snapshot.plugins,
                        hubUpdated = outcome.snapshot.updated,
                        hubFromCache = true,
                        hubMessage = "Hub synced (${outcome.snapshot.plugins.size} plugins).",
                        hubError = null,
                        plugins = attachHubLogos(current.plugins, outcome.snapshot.plugins)
                    )
                    is HubSyncOutcome.Failure -> current.copy(
                        hubSyncing = false,
                        hubLoading = false,
                        hubMessage = null,
                        hubError = PluginLogSanitizer.sanitize(outcome.message)
                    )
                    null -> current.copy(
                        hubSyncing = false,
                        hubLoading = false,
                        hubMessage = null,
                        hubError = "Could not sync Plugin Hub."
                    )
                }
            }
        }
    }

    private fun consentRequired(descriptor: PluginDescriptor): Boolean {
        if (descriptor.isUnofficial) {
            return PluginConsentPolicy.unofficialConsentRequired(
                grant = unofficialSessionConsent[descriptor.module],
                currentHash = descriptor.hash,
                currentPermissions = descriptor.permissions
            )
        }
        return PluginConsentPolicy.hubConsentRequired(
            optOut = descriptor.hubReviewed && store.isHubUpdateOptOut(descriptor.id),
            previouslyGranted = store.grantedPermissions(descriptor.id),
            hasStoredConsent = store.hasConsent(
                descriptor.id,
                descriptor.version,
                descriptor.hash,
                descriptor.permissions,
                descriptor.backgroundSyncSeconds
            ),
            currentPermissions = descriptor.permissions,
            previousBackgroundSyncSeconds = store.grantedBackgroundSyncSeconds(descriptor.id),
            currentBackgroundSyncSeconds = descriptor.backgroundSyncSeconds
        )
    }

    private fun backgroundSyncChanged(descriptor: PluginDescriptor): Boolean =
        !descriptor.isUnofficial &&
            store.grantedPermissions(descriptor.id) != null &&
            store.grantedBackgroundSyncSeconds(descriptor.id) != descriptor.backgroundSyncSeconds

    private fun consentExpanded(descriptor: PluginDescriptor): Boolean {
        if (descriptor.isUnofficial) {
            return PluginConsentPolicy.unofficialExpanded(
                grant = unofficialSessionConsent[descriptor.module],
                currentPermissions = descriptor.permissions
            )
        }
        if (!descriptor.hubReviewed) return false
        val previous = store.grantedPermissions(descriptor.id) ?: return false
        return descriptor.permissions.expandedFrom(previous)
    }

    private fun recordConsent(
        descriptor: PluginDescriptor,
        dontShowAgainForHub: Boolean,
        allowBackgroundAuto: Boolean = false
    ) {
        if (descriptor.isUnofficial) {
            unofficialSessionConsent[descriptor.module] = UnofficialConsentSnapshot(
                hash = descriptor.hash,
                permissions = descriptor.permissions
            )
        } else {
            store.saveConsent(
                descriptor.id,
                descriptor.version,
                descriptor.hash,
                descriptor.permissions,
                descriptor.backgroundSyncSeconds
            )
            if (descriptor.hubReviewed) {
                store.setHubUpdateOptOut(descriptor.id, dontShowAgainForHub)
            }
            val supportsAuto = descriptor.permissions.backgroundWork &&
                descriptor.backgroundSyncSeconds > 0
            store.setBackgroundAutoOptIn(descriptor.id, supportsAuto && allowBackgroundAuto)
        }
    }

    private fun consentedPermissions(descriptor: PluginDescriptor): PluginPermissions? {
        if (descriptor.isUnofficial) {
            val grant = unofficialSessionConsent[descriptor.module] ?: return null
            return if (PluginConsentPolicy.unofficialGrantMatches(
                    grant = grant,
                    currentHash = descriptor.hash,
                    currentPermissions = descriptor.permissions
                )
            ) {
                grant.permissions
            } else {
                null
            }
        }
        if (consentRequired(descriptor)) return null
        return descriptor.permissions
    }

    fun requestOpenPlugin(pluginId: String) {
        val current = _state.value
        if (current.running) return
        val descriptor = current.plugins.firstOrNull { it.id == pluginId } ?: return
        if (descriptor.id !in current.enabledPluginIds) {
            // Settings/loadUi may import plugin code; require enable consent first.
            synchronized(lock) {
                _state.value = _state.value.copy(
                    pendingConsent = PendingPluginConsent(
                        descriptor = descriptor,
                        action = PluginConsentAction.ENABLE,
                        permissionsExpanded = consentExpanded(descriptor),
                        openAfterConfirm = true,
                        backgroundSyncChanged = backgroundSyncChanged(descriptor)
                    )
                )
            }
            return
        }
        if (consentRequired(descriptor)) {
            synchronized(lock) {
                _state.value = _state.value.copy(
                    pendingConsent = PendingPluginConsent(
                        descriptor = descriptor,
                        action = PluginConsentAction.OPEN,
                        permissionsExpanded = consentExpanded(descriptor),
                        backgroundSyncChanged = backgroundSyncChanged(descriptor)
                    )
                )
            }
            return
        }
        openPluginInternal(descriptor)
    }

    private sealed interface PluginLoadOutcome {
        data class Loaded(
            val schema: PluginUiSchema,
            val persisted: Map<String, JsonElement>,
            val initial: Map<String, JsonElement>
        ) : PluginLoadOutcome

        data class Failed(val message: String) : PluginLoadOutcome

        data object StaleConsent : PluginLoadOutcome
    }

    private fun verifyUnofficialConsentOnDisk(descriptor: PluginDescriptor): Boolean {
        val currentHash = pluginFiles.customFileHash(descriptor.module) ?: return false
        val path = pluginFiles.customFilePath(descriptor.module)?.absolutePath ?: return false
        val currentPermissions = PluginRuntime.inspectPluginFile(context, path).permissions ?: return false
        val grant = synchronized(lock) { unofficialSessionConsent[descriptor.module] } ?: return false
        return grant.hash == currentHash &&
            grant.permissions.signature() == currentPermissions.signature() &&
            descriptor.hash == currentHash &&
            descriptor.permissions.signature() == currentPermissions.signature()
    }

    private fun openPluginInternal(descriptor: PluginDescriptor) {
        refreshMusicApps()
        val current = _state.value
        if (descriptor.id !in current.enabledPluginIds || consentRequired(descriptor)) return
        if (current.loadedPluginId == descriptor.id && current.schema != null) {
            synchronized(lock) {
                _state.value = current.copy(
                    selectedPluginId = descriptor.id,
                    profileView = null,
                    musicPicker = MusicPickerUiState(),
                    locationPicker = LocationPickerUiState(),
                    gifPicker = GifPickerUiState()
                )
            }
            return
        }
        synchronized(lock) {
            _state.value = _state.value.copy(
                selectedPluginId = descriptor.id,
                loadedPluginId = null,
                schema = null,
                values = emptyMap(),
                persistedValues = emptyMap(),
                loadingSchema = true,
                logs = emptyList(),
                resultMessage = null,
                resultOk = null,
                errorMessage = null,
                profileView = null,
                musicPicker = MusicPickerUiState(),
                locationPicker = LocationPickerUiState(),
                gifPicker = GifPickerUiState()
            )
        }
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    if (!descriptor.permissions.backgroundWork && !appForegroundState.isForeground()) {
                        return@runCatching PluginLoadOutcome.Failed(
                            "This plugin is foreground-only. Return to Aetherion to open it."
                        )
                    }
                    if (descriptor.isUnofficial && !verifyUnofficialConsentOnDisk(descriptor)) {
                        return@runCatching PluginLoadOutcome.StaleConsent
                    }
                    val schema = PluginRuntime.loadUi(context, descriptor.module)
                    val persisted = loadPersisted(descriptor, schema)
                    val initial = PluginJson.optionsPayload(schema, persisted, emptyMap()).toMap()
                    PluginLoadOutcome.Loaded(schema, persisted, initial)
                }.getOrElse { throwable ->
                    val updateInfo = PluginUpdatePolicy.updateInfo(
                        installed = descriptor,
                        hubEntry = _state.value.hubPlugins.firstOrNull { it.id == descriptor.id }
                    )
                    PluginLoadOutcome.Failed(
                        PluginCompatibilityPolicy.userMessage(
                            raw = throwable.message,
                            descriptor = descriptor,
                            updateAvailable = updateInfo != null,
                            fallback = "Unable to load plugin."
                        )
                    )
                }
            }
            if (_state.value.selectedPluginId != descriptor.id) return@launch
            when (loaded) {
                is PluginLoadOutcome.Loaded -> synchronized(lock) {
                    if (_state.value.selectedPluginId != descriptor.id) return@launch
                    _state.value = _state.value.copy(
                        schema = loaded.schema,
                        values = loaded.initial,
                        persistedValues = loaded.persisted,
                        loadingSchema = false,
                        loadedPluginId = descriptor.id,
                        errorMessage = null
                    )
                }
                is PluginLoadOutcome.StaleConsent -> {
                    disablePlugin(descriptor)
                    synchronized(lock) {
                        if (_state.value.selectedPluginId == descriptor.id) {
                            _state.value = _state.value.copy(
                                loadingSchema = false,
                                schema = null,
                                errorMessage = "Plugin changed on disk. Review and enable it again."
                            )
                        }
                    }
                    loadPlugins()
                }
                is PluginLoadOutcome.Failed -> synchronized(lock) {
                    if (_state.value.selectedPluginId != descriptor.id) return@launch
                    _state.value = _state.value.copy(
                        loadingSchema = false,
                        schema = null,
                        errorMessage = loaded.message
                    )
                }
            }
        }
    }

    private fun loadPersisted(descriptor: PluginDescriptor, schema: PluginUiSchema): Map<String, JsonElement> {
        val result = LinkedHashMap<String, JsonElement>()
        if (descriptor.permissions.storage) {
            val secrets = descriptor.permissions.secrets.toSet()
            result.putAll(
                store.load(descriptor.module, schema).filterKeys { key ->
                    !PluginPersistenceCodec.isSensitiveKey(key) || key in secrets
                }
            )
            for (secretKey in descriptor.permissions.secrets) {
                val field = schema.settings[secretKey] ?: continue
                val secret = secretStore.get(descriptor.id, secretKey) ?: continue
                if (field.persistent) {
                    result[secretKey] = JsonPrimitive(secret)
                }
            }
        }
        return result
    }

    fun closePlugin() {
        if (_state.value.running) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                selectedPluginId = null,
                loadingSchema = false,
                profileView = null,
                musicPicker = MusicPickerUiState(),
                locationPicker = LocationPickerUiState(),
                gifPicker = GifPickerUiState()
            )
        }
    }

    fun requestTogglePlugin(pluginId: String, enabled: Boolean) {
        val current = _state.value
        val descriptor = current.plugins.firstOrNull { it.id == pluginId } ?: return
        if (current.running && current.selectedPluginId == pluginId) return
        if (!enabled) {
            disablePlugin(descriptor)
            return
        }
        if (consentRequired(descriptor)) {
            synchronized(lock) {
                _state.value = _state.value.copy(
                    pendingConsent = PendingPluginConsent(
                        descriptor = descriptor,
                        action = PluginConsentAction.ENABLE,
                        permissionsExpanded = consentExpanded(descriptor),
                        backgroundSyncChanged = backgroundSyncChanged(descriptor)
                    )
                )
            }
        } else {
            setEnabled(descriptor, true)
        }
    }

    private fun disablePlugin(descriptor: PluginDescriptor) {
        viewModelScope.launch(Dispatchers.IO) {
            PluginRuntime.forgetPlugin(context, descriptor.module)
        }
        store.setEnabled(descriptor.id, false)
        store.clearConsent(descriptor.id)
        secretStore.removeAll(descriptor.id)
        unofficialSessionConsent.remove(descriptor.module)
        synchronized(lock) {
            val current = _state.value
            val ids = current.enabledPluginIds.toMutableSet()
            ids.remove(descriptor.id)
            val autoIds = current.backgroundAutoPluginIds - descriptor.id
            val secretKeys = descriptor.permissions.secrets.toSet()
            _state.value = current.copy(
                enabledPluginIds = ids,
                backgroundAutoPluginIds = autoIds,
                values = if (secretKeys.isEmpty()) current.values else current.values - secretKeys,
                persistedValues = if (secretKeys.isEmpty()) current.persistedValues else current.persistedValues - secretKeys
            )
        }
        pluginSyncController.refresh()
    }

    private fun setEnabled(descriptor: PluginDescriptor, enabled: Boolean) {
        store.setEnabled(descriptor.id, enabled)
        synchronized(lock) {
            val ids = _state.value.enabledPluginIds.toMutableSet()
            if (enabled) ids.add(descriptor.id) else ids.remove(descriptor.id)
            _state.value = _state.value.copy(enabledPluginIds = ids)
        }
        pluginSyncController.refresh()
    }

    fun setBackgroundAutoOptIn(pluginId: String, enabled: Boolean) {
        val descriptor = _state.value.plugins.firstOrNull { it.id == pluginId } ?: return
        if (descriptor.backgroundSyncSeconds <= 0 || !descriptor.permissions.backgroundWork) return
        if (enabled && (descriptor.id !in _state.value.enabledPluginIds || consentRequired(descriptor))) return
        if (!enabled) {
            store.setBackgroundAutoOptIn(pluginId, false)
            synchronized(lock) {
                _state.value = _state.value.copy(
                    backgroundAutoPluginIds = _state.value.backgroundAutoPluginIds - pluginId
                )
            }
            pluginSyncController.refresh()
            return
        }
        synchronized(lock) {
            _state.value = _state.value.copy(
                pendingConsent = PendingPluginConsent(
                    descriptor = descriptor,
                    action = PluginConsentAction.BACKGROUND
                )
            )
        }
    }

    fun confirmConsent(dontShowAgainForHub: Boolean, allowBackgroundAuto: Boolean = false) {
        val pending = _state.value.pendingConsent ?: return
        val descriptor = pending.descriptor
        if (pending.action == PluginConsentAction.INSTALL) {
            val staged = pendingStagedImport
            pendingStagedImport = null
            synchronized(lock) {
                _state.value = _state.value.copy(pendingConsent = null)
            }
            if (staged == null) return
            installStaged(staged, descriptor)
            return
        }
        if (pending.action == PluginConsentAction.HUB_INSTALL) {
            val entry = pending.hubEntry
            synchronized(lock) {
                _state.value = _state.value.copy(pendingConsent = null)
            }
            if (entry == null) return
            performHubInstall(entry, descriptor, dontShowAgainForHub, allowBackgroundAuto)
            return
        }
        if (pending.action == PluginConsentAction.BACKGROUND) {
            if (descriptor.id !in _state.value.enabledPluginIds || consentRequired(descriptor)) {
                synchronized(lock) { _state.value = _state.value.copy(pendingConsent = null) }
                return
            }
            store.setBackgroundAutoOptIn(descriptor.id, true)
            synchronized(lock) {
                _state.value = _state.value.copy(
                    pendingConsent = null,
                    backgroundAutoPluginIds = _state.value.backgroundAutoPluginIds + descriptor.id
                )
            }
            pluginSyncController.refresh()
            return
        }
        recordConsent(descriptor, dontShowAgainForHub, allowBackgroundAuto)
        synchronized(lock) {
            _state.value = _state.value.copy(pendingConsent = null)
        }
        when (pending.action) {
            PluginConsentAction.OPEN -> {
                invalidateLoadedPlugin(descriptor)
                openPluginInternal(descriptor)
            }
            PluginConsentAction.ENABLE -> {
                setEnabled(descriptor, true)
                if (pending.openAfterConfirm || _state.value.loadedPluginId == descriptor.id) {
                    invalidateLoadedPlugin(descriptor)
                    openPluginInternal(descriptor)
                }
            }
            PluginConsentAction.INSTALL, PluginConsentAction.HUB_INSTALL, PluginConsentAction.BACKGROUND -> Unit
        }
    }

    fun openHubPlugin(pluginId: String) {
        if (_state.value.running) return
        if (_state.value.hubPlugins.none { it.id == pluginId }) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                selectedHubPluginId = pluginId,
                hubActionMessage = null,
                hubActionError = null
            )
        }
    }

    fun closeHubPlugin() {
        if (_state.value.hubInstalling) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                selectedHubPluginId = null,
                hubActionMessage = null,
                hubActionError = null
            )
        }
    }

    fun requestHubInstall(pluginId: String, forceConsent: Boolean = false) {
        if (_state.value.hubInstalling) return
        val entry = _state.value.hubPlugins.firstOrNull { it.id == pluginId } ?: return
        val manifest = entry.manifest
        fun fail(message: String) {
            synchronized(lock) {
                _state.value = _state.value.copy(hubActionMessage = null, hubActionError = message)
            }
        }
        if (!PluginManifestRepository.validManifest(manifest) ||
            manifest.source != "hub" ||
            !manifest.hubReviewed ||
            manifest.id != entry.id
        ) {
            fail("This Hub entry is not a valid reviewed manifest.")
            return
        }
        if (!manifest.module.startsWith(PluginFiles.CUSTOM_PREFIX)) {
            fail("This Hub entry is an Included app plugin and is not installed separately.")
            return
        }
        if (manifestRepository.bundledManifest().any { it.id == manifest.id }) {
            fail("An Included app plugin with this ID is already part of Aetherion.")
            return
        }
        val installed = _state.value.plugins.firstOrNull { it.id == manifest.id }
        if (installed != null && installed.source == "hub" &&
            installed.version == manifest.version &&
            installed.hash.equals(manifest.hash, ignoreCase = true)
        ) {
            synchronized(lock) {
                _state.value = _state.value.copy(
                    hubActionError = null,
                    hubActionMessage = "Already installed: ${manifest.title} v${manifest.version}."
                )
            }
            return
        }
        if (installed != null && installed.source != "hub") {
            fail("A local plugin with this ID is already installed.")
            return
        }
        val descriptor = manifestRepository.hubDescriptor(manifest, entry.logo)
        // Brand-new installs and explicit Update actions always show the multi-page consent flow;
        // the per-plugin opt-out only applies to background/ordinary Hub update checks.
        if (installed == null || forceConsent || consentRequired(descriptor)) {
            synchronized(lock) {
                _state.value = _state.value.copy(
                    hubActionMessage = null,
                    hubActionError = null,
                    pendingConsent = PendingPluginConsent(
                        descriptor = descriptor,
                        action = PluginConsentAction.HUB_INSTALL,
                        permissionsExpanded = if (installed == null) false else consentExpanded(descriptor),
                        backgroundSyncChanged = if (installed == null) false else backgroundSyncChanged(descriptor),
                        hubEntry = entry
                    )
                )
            }
            return
        }
        // Per-plugin opt-out only skips repeat consent for this plugin's update when scopes
        // and background_sync_seconds are unchanged; the explicit Install click is still required.
        performHubInstall(
            entry = entry,
            descriptor = descriptor,
            dontShowAgainForHub = true,
            allowBackgroundAuto = store.isBackgroundAutoOptIn(manifest.id)
        )
    }

    private fun performHubInstall(
        entry: HubPluginEntry,
        descriptor: PluginDescriptor,
        dontShowAgainForHub: Boolean,
        allowBackgroundAuto: Boolean
    ) {
        val manifest = entry.manifest
        val wasUpdate = _state.value.plugins.any { it.id == manifest.id }
        synchronized(lock) {
            _state.value = _state.value.copy(
                hubInstalling = true,
                hubActionMessage = null,
                hubActionError = null,
                pendingConsent = null
            )
        }
        viewModelScope.launch {
            val prepared: Result<Unit> = withContext(Dispatchers.IO) {
                val fetched = hubRepository.fetchBundle(manifest)
                if (fetched is HubBundleOutcome.Failure) {
                    return@withContext Result.failure(IllegalStateException(fetched.message))
                }
                val bytes = (fetched as HubBundleOutcome.Success).bytes
                val staged = when (val prep = pluginFiles.stageHubBundle(manifest.module, bytes)) {
                    is PluginPrepareResult.Staged -> prep.staged
                    is PluginPrepareResult.Failure -> {
                        return@withContext Result.failure(IllegalStateException(prep.message))
                    }
                }
                val inspected = PluginRuntime.inspectPluginFile(
                    context,
                    staged.tempFile.absolutePath
                )
                val stagedPermissions = inspected.permissions
                if (stagedPermissions == null) {
                    pluginFiles.cancelStaged(staged)
                    return@withContext Result.failure(
                        IllegalStateException(
                            PluginCompatibilityPolicy.installFailureMessage(
                                raw = inspected.error,
                                fallback = "Plugin failed sandbox validation."
                            )
                        )
                    )
                }
                if (stagedPermissions.signature() != manifest.permissions.signature()) {
                    pluginFiles.cancelStaged(staged)
                    return@withContext Result.failure(
                        IllegalStateException("Plugin permissions did not match its Hub manifest.")
                    )
                }
                when (val committed = pluginFiles.commitStaged(staged)) {
                    is PluginImportResult.Failure -> Result.failure(
                        IllegalStateException(committed.message)
                    )
                    is PluginImportResult.Success -> {
                        val verified = runCatching {
                            pluginFiles.customFileHash(manifest.module)
                                .equals(manifest.hash, ignoreCase = true) &&
                                PluginRuntime.listPlugins(context).any { it.module == manifest.module }
                        }.getOrDefault(false)
                        if (!verified) {
                            pluginFiles.deleteCustomPlugin(manifest.module)
                            Result.failure(IllegalStateException("Hub plugin verification failed. Nothing was installed."))
                        } else {
                            Result.success(Unit)
                        }
                    }
                }
            }
            prepared.onSuccess {
                store.setDeleted(manifest.id, false)
                store.saveHubInstalled(manifest.id, manifest.version, manifest.hash)
                recordConsent(descriptor, dontShowAgainForHub, allowBackgroundAuto)
                synchronized(lock) {
                    _state.value = _state.value.copy(
                        hubInstalling = false,
                        hubActionMessage = if (wasUpdate) {
                            "Updated ${manifest.title} to v${manifest.version}."
                        } else {
                            "Installed ${manifest.title} v${manifest.version} from the Hub."
                        },
                        hubActionError = null
                    )
                }
                setEnabled(descriptor, true)
                loadPlugins()
            }.onFailure { error ->
                synchronized(lock) {
                    _state.value = _state.value.copy(
                        hubInstalling = false,
                        hubActionMessage = null,
                        hubActionError = PluginLogSanitizer.sanitize(
                            error.message ?: "Could not install Hub plugin."
                        ).ifBlank { "Could not install Hub plugin." }
                    )
                }
            }
        }
    }

    private fun invalidateLoadedPlugin(descriptor: PluginDescriptor) {
        synchronized(lock) {
            val current = _state.value
            if (current.selectedPluginId != descriptor.id && current.loadedPluginId != descriptor.id) {
                return
            }
            _state.value = current.copy(
                loadedPluginId = if (current.loadedPluginId == descriptor.id) null else current.loadedPluginId,
                schema = if (current.selectedPluginId == descriptor.id) null else current.schema,
                values = if (current.selectedPluginId == descriptor.id) emptyMap() else current.values,
                persistedValues = if (current.selectedPluginId == descriptor.id) {
                    emptyMap()
                } else {
                    current.persistedValues
                },
                logs = if (current.selectedPluginId == descriptor.id) emptyList() else current.logs,
                resultMessage = if (current.selectedPluginId == descriptor.id) null else current.resultMessage,
                resultOk = if (current.selectedPluginId == descriptor.id) null else current.resultOk,
                errorMessage = if (current.selectedPluginId == descriptor.id) null else current.errorMessage
            )
        }
    }

    fun cancelConsent() {
        val pending = _state.value.pendingConsent ?: return
        if (pending.action == PluginConsentAction.INSTALL) {
            pendingStagedImport?.let { pluginFiles.cancelStaged(it) }
            pendingStagedImport = null
        }
        synchronized(lock) {
            _state.value = _state.value.copy(pendingConsent = null)
        }
    }

    fun restoreBuiltInPlugins() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                manifestRepository.bundledManifest().forEach { store.setDeleted(it.id, false) }
            }
            synchronized(lock) {
                _state.value = _state.value.copy(
                    pluginMessage = "Included plugins restored.",
                    pluginMessageIsError = false
                )
            }
            loadPlugins()
        }
    }

    fun importCustomPlugin(uri: Uri) {
        if (_state.value.running) return
        synchronized(lock) {
            _state.value = _state.value.copy(pluginMessage = null, pluginMessageIsError = false)
        }
        viewModelScope.launch {
            val prepared = withContext(Dispatchers.IO) { pluginFiles.stageImport(uri) }
            when (prepared) {
                is PluginPrepareResult.Failure -> synchronized(lock) {
                    _state.value = _state.value.copy(
                        pluginMessage = PluginLogSanitizer.sanitize(prepared.message),
                        pluginMessageIsError = true
                    )
                }
                is PluginPrepareResult.Staged -> {
                    val staged = prepared.staged
                    val inspected = withContext(Dispatchers.IO) {
                        PluginRuntime.inspectPluginFile(context, staged.tempFile.absolutePath)
                    }
                    val declared = inspected.permissions
                    if (declared == null) {
                        withContext(Dispatchers.IO) { pluginFiles.cancelStaged(staged) }
                        synchronized(lock) {
                            _state.value = _state.value.copy(
                                pluginMessage = PluginLogSanitizer.sanitize(
                                    inspected.error
                                        ?: "Could not load plugin. Check its code and build_ui()/run() functions."
                                ),
                                pluginMessageIsError = true
                            )
                        }
                        return@launch
                    }
                    pendingStagedImport = staged
                    val descriptor = manifestRepository.unofficialDescriptor(staged, declared)
                    synchronized(lock) {
                        _state.value = _state.value.copy(
                            pendingConsent = PendingPluginConsent(
                                descriptor = descriptor,
                                action = PluginConsentAction.INSTALL
                            )
                        )
                    }
                }
            }
        }
    }

    private fun installStaged(staged: StagedPluginImport, descriptor: PluginDescriptor) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { pluginFiles.commitStaged(staged) }
            when (result) {
                is PluginImportResult.Failure -> synchronized(lock) {
                    _state.value = _state.value.copy(
                        pluginMessage = PluginLogSanitizer.sanitize(result.message),
                        pluginMessageIsError = true
                    )
                }
                is PluginImportResult.Success -> {
                    val verified = withContext(Dispatchers.IO) {
                        runCatching {
                            val actualHash = pluginFiles.customFileHash(result.moduleName)
                            val actualPath = pluginFiles.customFilePath(result.moduleName)?.absolutePath
                            val actualPermissions = if (actualPath != null) {
                                PluginRuntime.inspectPluginFile(context, actualPath).permissions
                            } else {
                                null
                            }
                            val listed = PluginRuntime.listPlugins(context)
                            actualHash == descriptor.hash &&
                                actualPermissions != null &&
                                actualPermissions.signature() == descriptor.permissions.signature() &&
                                listed.any { it.module == result.moduleName }
                        }.getOrDefault(false)
                    }
                    if (!verified) {
                        withContext(Dispatchers.IO) { pluginFiles.deleteCustomPlugin(result.moduleName) }
                        synchronized(lock) {
                            _state.value = _state.value.copy(
                                pluginMessage = "Plugin changed during import. Nothing was installed.",
                                pluginMessageIsError = true
                            )
                        }
                        return@launch
                    }
                    secretStore.removeAll(descriptor.id)
                    store.clearPluginState(descriptor.id, descriptor.module)
                    // Local imports are always unofficial: drop conflicting Hub provenance for
                    // the same module (old cache/consent/deleted flags) so the local file is
                    // surfaced as unofficial instead of being hidden or mislabeled as Hub.
                    val matchingHub = hubRepository.localSnapshot().plugins
                        .firstOrNull { it.manifest.module == descriptor.module }
                        ?.manifest
                    if (matchingHub != null) {
                        secretStore.removeAll(matchingHub.id)
                        store.clearPluginState(matchingHub.id, matchingHub.module)
                        store.setDeleted(matchingHub.id, false)
                    }
                    store.setDeleted(descriptor.id, false)
                    recordConsent(descriptor, dontShowAgainForHub = false, allowBackgroundAuto = false)
                    setEnabled(descriptor, true)
                    synchronized(lock) {
                        _state.value = _state.value.copy(
                            pluginMessage = "Plugin added.",
                            pluginMessageIsError = false
                        )
                    }
                    loadPlugins()
                }
            }
        }
    }

    fun deletePlugin(pluginId: String) {
        val descriptor = _state.value.plugins.firstOrNull { it.id == pluginId } ?: return
        if (_state.value.running && _state.value.selectedPluginId == pluginId) return
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) {
                runCatching {
                    if (descriptor.isCustom) {
                        PluginRuntime.forgetPlugin(context, descriptor.module)
                        pluginFiles.deleteCustomPlugin(descriptor.module)
                    }
                    secretStore.removeAll(descriptor.id)
                    store.clearPluginState(descriptor.id, descriptor.module)
                    store.setDeleted(descriptor.id, true)
                }.exceptionOrNull()
            }
            if (error != null) {
                synchronized(lock) {
                    _state.value = _state.value.copy(
                        pluginMessage = "Could not remove plugin.",
                        pluginMessageIsError = true
                    )
                }
                return@launch
            }
            unofficialSessionConsent.remove(descriptor.module)
            synchronized(lock) {
                val current = _state.value
                val wasSelected = current.selectedPluginId == descriptor.id ||
                    current.loadedPluginId == descriptor.id
                _state.value = current.copy(
                    pluginMessage = "${descriptor.title} removed.",
                    pluginMessageIsError = false,
                    selectedPluginId = if (current.selectedPluginId == descriptor.id) null else current.selectedPluginId,
                    loadedPluginId = if (current.loadedPluginId == descriptor.id) null else current.loadedPluginId,
                    schema = if (wasSelected) null else current.schema,
                    values = if (wasSelected) emptyMap() else current.values,
                    persistedValues = if (wasSelected) emptyMap() else current.persistedValues,
                    logs = if (wasSelected) emptyList() else current.logs,
                    profileView = if (wasSelected) null else current.profileView,
                    resultMessage = if (wasSelected) null else current.resultMessage,
                    resultOk = if (wasSelected) null else current.resultOk,
                    errorMessage = if (wasSelected) null else current.errorMessage
                )
            }
            loadPlugins()
        }
    }

    fun updateField(key: String, value: JsonElement) {
        val schema = _state.value.schema ?: return
        val field = schema.settings[key] ?: return
        if (!PluginPersistenceCodec.isValidValue(field, value)) return
        val descriptor = selectedDescriptor() ?: return
        synchronized(lock) {
            val current = _state.value
            if (current.running) return
            val isSecret = key in descriptor.permissions.secrets
            val undeclaredSensitive = PluginPersistenceCodec.isSensitiveKey(key) && !isSecret
            val persistable = PluginPersistenceCodec.isPersistable(field) &&
                descriptor.permissions.storage &&
                !undeclaredSensitive
            val newValues = current.values + (key to value)
            val newPersisted = if (persistable) {
                current.persistedValues + (key to value)
            } else {
                current.persistedValues
            }
            _state.value = current.copy(
                values = newValues,
                persistedValues = newPersisted
            )
            if (persistable) {
                if (isSecret) {
                    val text = (value as? JsonPrimitive)?.contentOrNull
                    secretStore.set(descriptor.id, key, text)
                } else {
                    val regular = newPersisted.filterKeys { it !in descriptor.permissions.secrets }
                    store.save(descriptor.module, schema, regular)
                }
            }
        }
    }

    fun clearPickerField(fieldKey: String) {
        if (_state.value.running) return
        updateField(fieldKey, JsonNull)
    }

    fun openMusicPicker(fieldKey: String) {
        val field = _state.value.schema?.settings?.get(fieldKey) ?: return
        if (field.type.lowercase() != "music_picker" || _state.value.running) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                musicPicker = MusicPickerUiState(fieldKey = fieldKey, loading = true)
            )
        }
        loadMusicSuggestions(fieldKey)
    }

    private fun loadMusicSuggestions(fieldKey: String) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                notesPickerClient.fetchMusicTracks()
            }
            synchronized(lock) {
                val current = _state.value.musicPicker
                if (current.fieldKey != fieldKey || current.query.isNotBlank()) return@launch
                when (outcome) {
                    is NotesOutcome.Success -> _state.value = _state.value.copy(
                        musicPicker = current.copy(
                            tracks = outcome.value,
                            loading = false,
                            searching = false,
                            error = null
                        )
                    )
                    is NotesOutcome.Failure -> _state.value = _state.value.copy(
                        musicPicker = current.copy(
                            tracks = emptyList(),
                            loading = false,
                            searching = false,
                            error = PluginLogSanitizer.sanitize(outcome.error.message)
                                .ifBlank { "Could not load music." }
                        )
                    )
                }
            }
        }
    }

    fun searchMusic(query: String) {
        val picker = _state.value.musicPicker
        val fieldKey = picker.fieldKey ?: return
        val clean = query.trim()
        synchronized(lock) {
            _state.value = _state.value.copy(
                musicPicker = picker.copy(
                    query = query,
                    loading = false,
                    searching = true,
                    error = null
                )
            )
        }
        if (clean.isEmpty()) {
            loadMusicSuggestions(fieldKey)
            return
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                notesPickerClient.searchMusic(clean)
            }
            synchronized(lock) {
                val current = _state.value.musicPicker
                if (current.fieldKey != fieldKey || current.query.trim() != clean) return@launch
                when (outcome) {
                    is NotesOutcome.Success -> _state.value = _state.value.copy(
                        musicPicker = current.copy(
                            tracks = outcome.value,
                            searching = false,
                            loading = false,
                            error = null
                        )
                    )
                    is NotesOutcome.Failure -> _state.value = _state.value.copy(
                        musicPicker = current.copy(
                            tracks = emptyList(),
                            searching = false,
                            loading = false,
                            error = PluginLogSanitizer.sanitize(outcome.error.message)
                                .ifBlank { "Could not search music." }
                        )
                    )
                }
            }
        }
    }

    fun retryMusicPicker() {
        val picker = _state.value.musicPicker
        val fieldKey = picker.fieldKey ?: return
        val query = picker.query.trim()
        if (query.isEmpty()) {
            synchronized(lock) {
                _state.value = _state.value.copy(
                    musicPicker = picker.copy(loading = true, searching = false, error = null)
                )
            }
            loadMusicSuggestions(fieldKey)
        } else {
            searchMusic(query)
        }
    }

    fun selectMusicTrack(track: MusicPickerSelection) {
        val fieldKey = _state.value.musicPicker.fieldKey ?: return
        if (_state.value.running) return
        updateField(fieldKey, track.toFieldJson())
        closeMusicPicker()
    }

    fun closeMusicPicker() {
        synchronized(lock) {
            _state.value = _state.value.copy(musicPicker = MusicPickerUiState())
        }
    }

    fun openLocationPicker(fieldKey: String) {
        val field = _state.value.schema?.settings?.get(fieldKey) ?: return
        if (field.type.lowercase() != "location_picker" || _state.value.running) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                locationPicker = LocationPickerUiState(fieldKey = fieldKey)
            )
        }
    }

    fun searchLocation(query: String) {
        val picker = _state.value.locationPicker
        val fieldKey = picker.fieldKey ?: return
        val clean = query.trim()
        synchronized(lock) {
            _state.value = _state.value.copy(
                locationPicker = picker.copy(
                    query = query,
                    results = if (clean.isEmpty()) emptyList() else picker.results,
                    loading = clean.isNotEmpty(),
                    error = null
                )
            )
        }
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                notesPickerClient.searchPlaces(clean)
            }
            synchronized(lock) {
                val current = _state.value.locationPicker
                if (current.fieldKey != fieldKey || current.query.trim() != clean) return@launch
                when (outcome) {
                    is NotesOutcome.Success -> _state.value = _state.value.copy(
                        locationPicker = current.copy(
                            results = outcome.value,
                            loading = false,
                            error = null
                        )
                    )
                    is NotesOutcome.Failure -> _state.value = _state.value.copy(
                        locationPicker = current.copy(
                            results = emptyList(),
                            loading = false,
                            error = PluginLogSanitizer.sanitize(outcome.error.message)
                                .ifBlank { "Could not search places." }
                        )
                    )
                }
            }
        }
    }

    fun selectLocation(place: PlaceSelection) {
        val fieldKey = _state.value.locationPicker.fieldKey ?: return
        if (_state.value.running) return
        updateField(fieldKey, place.toFieldJson())
        closeLocationPicker()
    }

    fun closeLocationPicker() {
        synchronized(lock) {
            _state.value = _state.value.copy(locationPicker = LocationPickerUiState())
        }
    }

    fun openGifPicker(fieldKey: String) {
        val field = _state.value.schema?.settings?.get(fieldKey) ?: return
        if (field.type.lowercase() != "gif_picker" || _state.value.running) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                gifPicker = GifPickerUiState(fieldKey = fieldKey, loading = true)
            )
        }
        loadGifs(fieldKey, "")
    }

    fun searchGif(query: String) {
        val picker = _state.value.gifPicker
        val fieldKey = picker.fieldKey ?: return
        synchronized(lock) {
            _state.value = _state.value.copy(
                gifPicker = picker.copy(query = query, loading = true, error = null)
            )
        }
        loadGifs(fieldKey, query)
    }

    private fun loadGifs(fieldKey: String, query: String) {
        val clean = query.trim()
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                notesPickerClient.fetchGifs(clean)
            }
            synchronized(lock) {
                val current = _state.value.gifPicker
                if (current.fieldKey != fieldKey || current.query.trim() != clean) return@launch
                when (outcome) {
                    is NotesOutcome.Success -> _state.value = _state.value.copy(
                        gifPicker = current.copy(
                            results = outcome.value,
                            loading = false,
                            error = null
                        )
                    )
                    is NotesOutcome.Failure -> _state.value = _state.value.copy(
                        gifPicker = current.copy(
                            results = emptyList(),
                            loading = false,
                            error = PluginLogSanitizer.sanitize(outcome.error.message)
                                .ifBlank { "Could not load GIFs." }
                        )
                    )
                }
            }
        }
    }

    fun selectGif(gif: GifSelection) {
        val fieldKey = _state.value.gifPicker.fieldKey ?: return
        if (_state.value.running) return
        updateField(fieldKey, gif.toFieldJson())
        closeGifPicker()
    }

    fun closeGifPicker() {
        synchronized(lock) {
            _state.value = _state.value.copy(gifPicker = GifPickerUiState())
        }
    }

    fun closeProfileView() {
        synchronized(lock) {
            _state.value = _state.value.copy(profileView = null)
        }
    }

    fun clearLogs() {
        synchronized(lock) {
            _state.value = _state.value.copy(logs = emptyList())
        }
    }

    fun runPlugin(approval: PluginRunApproval = PluginRunApproval.None) {
        val current = _state.value
        val schema = current.schema ?: return
        val descriptor = selectedDescriptor() ?: return
        if (descriptor.id !in current.enabledPluginIds) return
        if (current.running) return
        if (!descriptor.permissions.backgroundWork && !appForegroundState.isForeground()) {
            synchronized(lock) {
                _state.value = _state.value.copy(
                    resultMessage = null,
                    resultOk = false,
                    errorMessage = "This plugin is foreground-only. Return to Aetherion to run it."
                )
            }
            return
        }
        val grantedPermissions = consentedPermissions(descriptor)
        if (grantedPermissions == null) {
            synchronized(lock) {
                _state.value = _state.value.copy(
                    pendingConsent = PendingPluginConsent(
                        descriptor = descriptor,
                        action = PluginConsentAction.OPEN,
                        permissionsExpanded = consentExpanded(descriptor),
                        backgroundSyncChanged = backgroundSyncChanged(descriptor)
                    )
                )
            }
            return
        }
        val pluginLabel = descriptor.title
        val options = PluginJson.optionsPayload(schema, current.persistedValues, current.values)
        synchronized(lock) {
            if (_state.value.running) return
            _state.value = _state.value.copy(
                running = true,
                resultMessage = null,
                resultOk = null,
                errorMessage = null,
                profileView = null,
                musicPicker = MusicPickerUiState(),
                locationPicker = LocationPickerUiState(),
                gifPicker = GifPickerUiState()
            )
        }
        sessionWarmUp.trigger()

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    if (!descriptor.permissions.backgroundWork && !appForegroundState.isForeground()) {
                        throw IllegalStateException(
                            "This plugin is foreground-only. Return to Aetherion to run it."
                        )
                    }
                    if (descriptor.isUnofficial && !verifyUnofficialConsentOnDisk(descriptor)) {
                        synchronized(lock) { unofficialSessionConsent.remove(descriptor.module) }
                        throw IllegalStateException(
                            "Plugin file changed on disk. Disable and re-enable it to review it again."
                        )
                    }
                    if (!descriptor.permissions.backgroundWork && !appForegroundState.isForeground()) {
                        throw IllegalStateException(
                            "This plugin is foreground-only. Return to Aetherion to run it."
                        )
                    }
                    PluginRuntime.runPlugin(
                        context = context,
                        moduleName = descriptor.module,
                        options = options,
                        onAction = { request ->
                            runBlocking(Dispatchers.IO) {
                                dispatcher.handle(
                                    request = request,
                                    approval = approval,
                                    hostLog = { message -> appendLog(message, pluginLabel) },
                                    warmupLog = { entry ->
                                        appendLog(
                                            entry.message,
                                            pluginLabel,
                                            isWarmup = true,
                                            warmupAction = entry.action
                                        )
                                    },
                                    permissions = grantedPermissions,
                                    pluginId = descriptor.id
                                )
                            }
                        },
                        onLog = { message -> appendLog(message, pluginLabel) }
                    )
                }
            }
            outcome.onSuccess { runOutcome ->
                val presented = PluginResultPresenter.present(runOutcome.result)
                synchronized(lock) {
                    _state.value = _state.value.copy(
                        running = false,
                        resultMessage = presented.message,
                        resultOk = presented.ok,
                        profileView = presented.profile,
                        errorMessage = null
                    )
                }
            }.onFailure { throwable ->
                val updateInfo = PluginUpdatePolicy.updateInfo(
                    installed = descriptor,
                    hubEntry = _state.value.hubPlugins.firstOrNull { it.id == descriptor.id }
                )
                val message = PluginCompatibilityPolicy.userMessage(
                    raw = throwable.message ?: throwable.javaClass.simpleName,
                    descriptor = descriptor,
                    updateAvailable = updateInfo != null,
                    fallback = "Plugin execution failed."
                )
                appendLog("Plugin runtime error: $message", pluginLabel)
                synchronized(lock) {
                    _state.value = _state.value.copy(
                        running = false,
                        resultMessage = null,
                        resultOk = false,
                        errorMessage = message
                    )
                }
            }
        }
    }

    private fun attachHubLogos(
        plugins: List<PluginDescriptor>,
        hubs: List<HubPluginEntry>
    ): List<PluginDescriptor> {
        if (plugins.isEmpty()) return plugins
        val logos = hubs.associate { it.id to it.logo }
        return plugins.map { plugin ->
            if (plugin.source == "hub") {
                plugin.copy(logo = logos[plugin.id].orEmpty())
            } else {
                plugin
            }
        }
    }

    fun clearPluginMessage() {
        synchronized(lock) {
            _state.value = _state.value.copy(pluginMessage = null, pluginMessageIsError = false)
        }
    }

    private fun selectedDescriptor(): PluginDescriptor? {
        val id = _state.value.selectedPluginId ?: return null
        return _state.value.plugins.firstOrNull { it.id == id }
    }

    private fun appendLog(
        raw: String,
        pluginTitle: String? = null,
        isWarmup: Boolean = false,
        warmupAction: String? = null
    ) {
        val text = PluginLogSanitizer.sanitize(raw)
        if (text.isBlank()) return
        val action = if (isWarmup) warmupAction else null
        val label = pluginTitle ?: selectedDescriptor()?.title ?: "Plugin"
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val current = _state.value
            val last = current.logs.lastOrNull()
            if (last == null || last.text != text || last.isWarmup != isWarmup ||
                last.warmupAction != action || now - last.timestamp !in 0..200
            ) {
                val entry = PluginLogEntry(
                    id = logCounter.incrementAndGet(),
                    timestamp = now,
                    text = text,
                    isWarmup = isWarmup,
                    warmupAction = action
                )
                _state.value = current.copy(
                    logs = (current.logs + entry).takeLast(PluginLogCenter.MAX_LOGS)
                )
            }
        }
        logCenter.append(label, text, isWarmup, action)
    }

    private val logCounter = logId
}
