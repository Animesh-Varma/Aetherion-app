package dev.animeshvarma.aetherion.plugins

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.animeshvarma.aetherion.network.SessionWarmUp
import dev.animeshvarma.aetherion.notes.GifSelection
import dev.animeshvarma.aetherion.notes.MusicPickerSelection
import dev.animeshvarma.aetherion.notes.NotesOutcome
import dev.animeshvarma.aetherion.notes.NotesPickerClient
import dev.animeshvarma.aetherion.notes.PlaceSelection
import dev.animeshvarma.aetherion.profile.ViewedProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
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

data class PluginsUiState(
    val plugins: List<PluginDescriptor> = emptyList(),
    val loadingPlugins: Boolean = true,
    val pluginLoadError: String? = null,
    val enabledPluginIds: Set<String> = emptySet(),
    val selectedPluginId: String? = null,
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
    val hubLoading: Boolean = false,
    val hubOfflineMessage: String? = null
)

@HiltViewModel
class PluginsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatcher: PluginActionDispatcher,
    private val store: PluginPersistenceStore,
    private val sessionWarmUp: SessionWarmUp,
    private val notesPickerClient: NotesPickerClient,
    private val hubRepository: PluginHubRepository
) : ViewModel() {

    private val _state = MutableStateFlow(PluginsUiState())
    val state: StateFlow<PluginsUiState> = _state.asStateFlow()

    private val lock = Any()
    private val logId = AtomicLong(0)

    init {
        loadPlugins()
        refreshHub()
    }

    fun loadPlugins() {
        synchronized(lock) {
            _state.value = _state.value.copy(
                loadingPlugins = true,
                pluginLoadError = null
            )
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { PluginRuntime.listPlugins(context) }
            }
            result.onSuccess { plugins ->
                val enabled = plugins.filter { store.isEnabled(it.id) }.map { it.id }.toSet()
                synchronized(lock) {
                    val selected = _state.value.selectedPluginId
                        ?.takeIf { id -> plugins.any { it.id == id } }
                    _state.value = _state.value.copy(
                        plugins = plugins,
                        loadingPlugins = false,
                        pluginLoadError = if (plugins.isEmpty()) "No plugins found." else null,
                        enabledPluginIds = enabled,
                        selectedPluginId = selected
                    )
                }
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
        synchronized(lock) {
            _state.value = _state.value.copy(hubLoading = true, hubOfflineMessage = null)
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { hubRepository.load() }
            }
            val message = result.getOrNull()
            val offlineMessage = when (message) {
                is PluginHubResult.Offline -> PluginLogSanitizer.sanitize(message.message)
                is PluginHubResult.Failed -> PluginLogSanitizer.sanitize(message.message)
                is PluginHubResult.Available -> null
                null -> PluginLogSanitizer.sanitize(
                    result.exceptionOrNull()?.message ?: "The plugin hub repository isn't online yet."
                )
            }
            synchronized(lock) {
                _state.value = _state.value.copy(
                    hubLoading = false,
                    hubOfflineMessage = if (offlineMessage == null) {
                        null
                    } else {
                        offlineMessage.ifBlank {
                            "The plugin hub repository isn't online yet."
                        }
                    }
                )
            }
        }
    }

    fun togglePlugin(pluginId: String, enabled: Boolean) {
        val current = _state.value
        if (!current.plugins.any { it.id == pluginId }) return
        if (current.running && current.selectedPluginId == pluginId) return
        store.setEnabled(pluginId, enabled)
        synchronized(lock) {
            val ids = _state.value.enabledPluginIds.toMutableSet()
            if (enabled) ids.add(pluginId) else ids.remove(pluginId)
            _state.value = _state.value.copy(enabledPluginIds = ids)
        }
    }

    fun openPlugin(pluginId: String) {
        val current = _state.value
        if (current.running) return
        val descriptor = current.plugins.firstOrNull { it.id == pluginId } ?: return
        synchronized(lock) {
            _state.value = _state.value.copy(
                selectedPluginId = descriptor.id,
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
                    val schema = PluginRuntime.loadUi(context, descriptor.module)
                    val persisted = store.load(descriptor.module, schema)
                    val initial = PluginJson.optionsPayload(schema, persisted, emptyMap()).toMap()
                    Triple(schema, persisted, initial)
                }
            }
            loaded.onSuccess { (schema, persisted, initial) ->
                synchronized(lock) {
                    if (_state.value.selectedPluginId != descriptor.id) return@launch
                    _state.value = _state.value.copy(
                        schema = schema,
                        values = initial,
                        persistedValues = persisted,
                        loadingSchema = false,
                        errorMessage = null
                    )
                }
            }.onFailure { throwable ->
                val message = PluginLogSanitizer.sanitize(
                    throwable.message ?: "Unable to load plugin."
                ).ifBlank { "Unable to load plugin." }
                synchronized(lock) {
                    if (_state.value.selectedPluginId != descriptor.id) return@launch
                    _state.value = _state.value.copy(
                        loadingSchema = false,
                        schema = null,
                        errorMessage = message
                    )
                }
            }
        }
    }

    fun closePlugin() {
        if (_state.value.running) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                selectedPluginId = null,
                schema = null,
                values = emptyMap(),
                persistedValues = emptyMap(),
                loadingSchema = false,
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
    }

    fun updateField(key: String, value: JsonElement) {
        val schema = _state.value.schema ?: return
        val field = schema.settings[key] ?: return
        if (!PluginPersistenceCodec.isValidValue(field, value)) return
        val descriptor = selectedDescriptor() ?: return
        synchronized(lock) {
            val current = _state.value
            if (current.running) return
            val persistable = PluginPersistenceCodec.isPersistable(field)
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
                store.save(descriptor.module, schema, newPersisted)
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

    fun resetDefaults() {
        val schema = _state.value.schema ?: return
        val descriptor = selectedDescriptor() ?: return
        synchronized(lock) {
            if (_state.value.running) return
            store.clear(descriptor.module)
            val defaults = PluginJson.optionsPayload(schema, emptyMap(), emptyMap()).toMap()
            _state.value = _state.value.copy(
                values = defaults,
                persistedValues = emptyMap(),
                resultMessage = null,
                resultOk = null,
                errorMessage = null,
                profileView = null
            )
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
        // Reuse the existing normal read-only warm-up; one-shot guard prevents duplicates.
        sessionWarmUp.trigger()

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    PluginRuntime.runPlugin(
                        context = context,
                        moduleName = descriptor.module,
                        options = options,
                        onAction = { request ->
                            runBlocking(Dispatchers.IO) {
                                dispatcher.handle(
                                    request = request,
                                    approval = approval,
                                    hostLog = { message -> appendLog(message) }
                                )
                            }
                        },
                        onLog = { message -> appendLog(message) }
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
                appendLog("Plugin runtime error: $message")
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

    private fun appendLog(raw: String) {
        val text = PluginLogSanitizer.sanitize(raw)
        if (text.isBlank()) return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val current = _state.value
            val last = current.logs.lastOrNull()
            if (last != null && last.text == text && now - last.timestamp in 0..200) return
            val entry = PluginLogEntry(
                id = logId.incrementAndGet(),
                timestamp = now,
                text = text
            )
            _state.value = current.copy(logs = (current.logs + entry).takeLast(500))
        }
    }
}
