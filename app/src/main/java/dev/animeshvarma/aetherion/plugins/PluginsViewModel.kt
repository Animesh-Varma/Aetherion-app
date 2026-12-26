package dev.animeshvarma.aetherion.plugins

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.animeshvarma.aetherion.AppForegroundState
import dev.animeshvarma.aetherion.network.SessionWarmUp
import dev.animeshvarma.aetherion.notes.GifSelection
import dev.animeshvarma.aetherion.notes.MusicPickerSelection
import dev.animeshvarma.aetherion.notes.NotesOutcome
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
    val text: String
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

enum class PluginConsentAction { OPEN, ENABLE, INSTALL }

data class PendingPluginConsent(
    val descriptor: PluginDescriptor,
    val action: PluginConsentAction,
    val permissionsExpanded: Boolean = false,
    val openAfterConfirm: Boolean = false
)

data class PluginsUiState(
    val plugins: List<PluginDescriptor> = emptyList(),
    val loadingPlugins: Boolean = true,
    val pluginLoadError: String? = null,
    val pluginMessage: String? = null,
    val pluginMessageIsError: Boolean = false,
    val enabledPluginIds: Set<String> = emptySet(),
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
    val hiddenBuiltInCount: Int = 0,
    val pendingConsent: PendingPluginConsent? = null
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
    private val pluginSyncController: PluginSyncController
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
                    Triple(
                        visible,
                        visible.filter { store.isEnabled(it.id) && !consentRequired(it) }
                            .map { it.id }
                            .toSet(),
                        hiddenBuiltIns
                    )
                }
            }
            result.onSuccess { (plugins, enabled, hiddenBuiltIns) ->
                synchronized(lock) {
                    val selected = _state.value.selectedPluginId
                        ?.takeIf { id -> plugins.any { it.id == id } }
                    _state.value = _state.value.copy(
                        plugins = plugins,
                        loadingPlugins = false,
                        pluginLoadError = if (plugins.isEmpty()) "No installed plugins." else null,
                        enabledPluginIds = enabled,
                        hiddenBuiltInCount = hiddenBuiltIns,
                        selectedPluginId = selected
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
                _state.value = _state.value.copy(
                    hubPlugins = snapshot.plugins,
                    hubUpdated = snapshot.updated,
                    hubFromCache = fromCache,
                    hubLoading = false,
                    hubError = null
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
                        hubError = null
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
            optOut = descriptor.hubReviewed && store.isHubOptOut(),
            previouslyGranted = store.grantedPermissions(descriptor.id),
            hasStoredConsent = store.hasConsent(
                descriptor.id,
                descriptor.version,
                descriptor.hash,
                descriptor.permissions
            ),
            currentPermissions = descriptor.permissions
        )
    }

    private fun consentExpanded(descriptor: PluginDescriptor): Boolean {
        if (descriptor.isUnofficial) {
            return PluginConsentPolicy.unofficialExpanded(
                grant = unofficialSessionConsent[descriptor.module],
                currentPermissions = descriptor.permissions
            )
        }
        if (!descriptor.hubReviewed) return false
        val previous = store.grantedPermissions(descriptor.id) ?: return true
        return descriptor.permissions.expandedFrom(previous)
    }

    private fun recordConsent(descriptor: PluginDescriptor, dontShowAgainForHub: Boolean) {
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
                descriptor.permissions
            )
            if (descriptor.hubReviewed && dontShowAgainForHub) {
                store.setHubOptOut(true)
            }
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
                        openAfterConfirm = true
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
                        permissionsExpanded = consentExpanded(descriptor)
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
        val currentPermissions = PluginRuntime.inspectPluginFile(context, path) ?: return false
        val grant = synchronized(lock) { unofficialSessionConsent[descriptor.module] } ?: return false
        return grant.hash == currentHash &&
            grant.permissions.signature() == currentPermissions.signature() &&
            descriptor.hash == currentHash &&
            descriptor.permissions.signature() == currentPermissions.signature()
    }

    private fun openPluginInternal(descriptor: PluginDescriptor) {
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
                    PluginLoadOutcome.Failed(
                        PluginLogSanitizer.sanitize(
                            throwable.message ?: "Unable to load plugin."
                        ).ifBlank { "Unable to load plugin." }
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
                        permissionsExpanded = consentExpanded(descriptor)
                    )
                )
            }
        } else {
            setEnabled(descriptor, true)
        }
    }

    private fun disablePlugin(descriptor: PluginDescriptor) {
        store.setEnabled(descriptor.id, false)
        store.clearConsent(descriptor.id)
        secretStore.removeAll(descriptor.id)
        unofficialSessionConsent.remove(descriptor.module)
        synchronized(lock) {
            val current = _state.value
            val ids = current.enabledPluginIds.toMutableSet()
            ids.remove(descriptor.id)
            val secretKeys = descriptor.permissions.secrets.toSet()
            _state.value = current.copy(
                enabledPluginIds = ids,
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

    fun confirmConsent(dontShowAgainForHub: Boolean) {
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
        recordConsent(descriptor, dontShowAgainForHub)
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
            PluginConsentAction.INSTALL -> Unit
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
                    pluginMessage = "Built-in plugins restored.",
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
                    val declared = withContext(Dispatchers.IO) {
                        PluginRuntime.inspectPluginFile(context, staged.tempFile.absolutePath)
                    }
                    if (declared == null) {
                        withContext(Dispatchers.IO) { pluginFiles.cancelStaged(staged) }
                        synchronized(lock) {
                            _state.value = _state.value.copy(
                                pluginMessage = "Could not load plugin. Check its code and build_ui()/run() functions.",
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
                                PluginRuntime.inspectPluginFile(context, actualPath)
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
                    store.setDeleted(descriptor.id, false)
                    recordConsent(descriptor, dontShowAgainForHub = false)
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
                        permissionsExpanded = consentExpanded(descriptor)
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
                                    permissions = grantedPermissions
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
                val message = PluginLogSanitizer.sanitize(
                    throwable.message ?: throwable.javaClass.simpleName
                ).ifBlank { "Plugin execution failed." }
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

    private fun selectedDescriptor(): PluginDescriptor? {
        val id = _state.value.selectedPluginId ?: return null
        return _state.value.plugins.firstOrNull { it.id == id }
    }

    private fun appendLog(raw: String, pluginTitle: String? = null) {
        val text = PluginLogSanitizer.sanitize(raw)
        if (text.isBlank()) return
        val label = pluginTitle ?: selectedDescriptor()?.title ?: "Plugin"
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val current = _state.value
            val last = current.logs.lastOrNull()
            if (last == null || last.text != text || now - last.timestamp !in 0..200) {
                val entry = PluginLogEntry(
                    id = logCounter.incrementAndGet(),
                    timestamp = now,
                    text = text
                )
                _state.value = current.copy(logs = (current.logs + entry).takeLast(500))
            }
        }
        logCenter.append(label, text)
    }

    private val logCounter = logId
}
