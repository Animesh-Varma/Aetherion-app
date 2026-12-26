package dev.animeshvarma.aetherion.scripts

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.animeshvarma.aetherion.network.SessionWarmUp
import dev.animeshvarma.aetherion.notes.MusicPickerSelection
import dev.animeshvarma.aetherion.notes.NotesOutcome
import dev.animeshvarma.aetherion.notes.NotesPickerClient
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

data class ScriptLogEntry(
    val id: Long,
    val timestamp: Long,
    val text: String
)

data class ScriptsUiState(
    val scripts: List<ScriptDescriptor> = ScriptRegistry.scripts,
    val selectedScriptId: String = ScriptRegistry.default().id,
    val schema: ScriptUiSchema? = null,
    val values: Map<String, JsonElement> = emptyMap(),
    val persistedValues: Map<String, JsonElement> = emptyMap(),
    val loading: Boolean = true,
    val running: Boolean = false,
    val logs: List<ScriptLogEntry> = emptyList(),
    val resultMessage: String? = null,
    val resultOk: Boolean? = null,
    val errorMessage: String? = null,
    val profileView: ViewedProfile? = null,
    val musicPickerFieldKey: String? = null,
    val musicTracks: List<MusicPickerSelection> = emptyList(),
    val musicTracksLoading: Boolean = false,
    val musicTracksError: String? = null
)

@HiltViewModel
class ScriptsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatcher: ScriptActionDispatcher,
    private val store: ScriptPersistenceStore,
    private val sessionWarmUp: SessionWarmUp,
    private val notesPickerClient: NotesPickerClient
) : ViewModel() {

    private val _state = MutableStateFlow(ScriptsUiState())
    val state: StateFlow<ScriptsUiState> = _state.asStateFlow()

    private val lock = Any()
    private val logId = AtomicLong(0)

    init {
        loadSelectedScript()
    }

    fun reload() {
        loadSelectedScript()
    }

    fun selectScript(id: String) {
        val descriptor = ScriptRegistry.find(id) ?: return
        if (_state.value.running || _state.value.selectedScriptId == descriptor.id) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                selectedScriptId = descriptor.id,
                logs = emptyList()
            )
        }
        loadSelectedScript()
    }

    private fun loadSelectedScript() {
        val descriptor = ScriptRegistry.find(_state.value.selectedScriptId)
            ?: ScriptRegistry.default()
        synchronized(lock) {
            _state.value = _state.value.copy(
                selectedScriptId = descriptor.id,
                schema = null,
                values = emptyMap(),
                persistedValues = emptyMap(),
                loading = true,
                resultMessage = null,
                resultOk = null,
                errorMessage = null,
                profileView = null,
                musicPickerFieldKey = null,
                musicTracks = emptyList(),
                musicTracksLoading = false,
                musicTracksError = null
            )
        }
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val schema = ScriptRuntime.loadUi(context, descriptor.moduleName)
                    val persisted = store.load(descriptor.moduleName, schema)
                    val initial = ScriptJson.optionsPayload(schema, persisted, emptyMap()).toMap()
                    Triple(schema, persisted, initial)
                }
            }
            loaded.onSuccess { (schema, persisted, initial) ->
                synchronized(lock) {
                    _state.value = _state.value.copy(
                        schema = schema,
                        values = initial,
                        persistedValues = persisted,
                        loading = false,
                        errorMessage = null
                    )
                }
            }.onFailure { throwable ->
                val message = ScriptLogSanitizer.sanitize(
                    throwable.message ?: "Unable to load script schema."
                ).ifBlank { "Unable to load script schema." }
                synchronized(lock) {
                    _state.value = _state.value.copy(
                        loading = false,
                        schema = null,
                        errorMessage = message
                    )
                }
            }
        }
    }

    fun updateField(key: String, value: JsonElement) {
        val schema = _state.value.schema ?: return
        val field = schema.settings[key] ?: return
        if (!ScriptPersistenceCodec.isValidValue(field, value)) return
        val descriptor = ScriptRegistry.find(_state.value.selectedScriptId) ?: return
        synchronized(lock) {
            val current = _state.value
            if (current.running) return
            val persistable = ScriptPersistenceCodec.isPersistable(field)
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
                store.save(descriptor.moduleName, schema, newPersisted)
            }
        }
    }

    fun openMusicPicker(fieldKey: String) {
        val schema = _state.value.schema ?: return
        val field = schema.settings[fieldKey] ?: return
        if (field.type.lowercase() != "music_picker") return
        if (_state.value.running) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                musicPickerFieldKey = fieldKey,
                musicTracks = emptyList(),
                musicTracksLoading = true,
                musicTracksError = null
            )
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                notesPickerClient.fetchMusicTracks()
            }
            synchronized(lock) {
                val current = _state.value
                if (current.musicPickerFieldKey != fieldKey) return@launch
                when (outcome) {
                    is NotesOutcome.Success -> {
                        _state.value = current.copy(
                            musicTracks = outcome.value,
                            musicTracksLoading = false,
                            musicTracksError = null
                        )
                    }
                    is NotesOutcome.Failure -> {
                        val message = ScriptLogSanitizer.sanitize(outcome.error.message)
                            .ifBlank { "Could not load music." }
                        _state.value = current.copy(
                            musicTracks = emptyList(),
                            musicTracksLoading = false,
                            musicTracksError = message
                        )
                    }
                }
            }
        }
    }

    fun retryMusicPicker() {
        _state.value.musicPickerFieldKey?.let(::openMusicPicker)
    }

    fun selectMusicTrack(track: MusicPickerSelection) {
        val fieldKey = _state.value.musicPickerFieldKey ?: return
        if (_state.value.running) return
        updateField(fieldKey, track.toFieldJson())
        closeMusicPicker()
    }

    fun clearMusicField(fieldKey: String) {
        if (_state.value.running) return
        updateField(fieldKey, JsonNull)
    }

    fun closeMusicPicker() {
        synchronized(lock) {
            _state.value = _state.value.copy(
                musicPickerFieldKey = null,
                musicTracks = emptyList(),
                musicTracksLoading = false,
                musicTracksError = null
            )
        }
    }

    fun closeProfileView() {
        synchronized(lock) {
            _state.value = _state.value.copy(profileView = null)
        }
    }

    fun resetDefaults() {
        val schema = _state.value.schema ?: return
        val descriptor = ScriptRegistry.find(_state.value.selectedScriptId) ?: return
        synchronized(lock) {
            if (_state.value.running) return
            store.clear(descriptor.moduleName)
            val defaults = ScriptJson.optionsPayload(schema, emptyMap(), emptyMap()).toMap()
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

    fun runScript(approval: ScriptRunApproval = ScriptRunApproval.None) {
        val current = _state.value
        val schema = current.schema ?: return
        val descriptor = ScriptRegistry.find(current.selectedScriptId) ?: return
        if (current.running) return
        val options = ScriptJson.optionsPayload(schema, current.persistedValues, current.values)
        synchronized(lock) {
            if (_state.value.running) return
            _state.value = _state.value.copy(
                running = true,
                resultMessage = null,
                resultOk = null,
                errorMessage = null,
                profileView = null,
                musicPickerFieldKey = null,
                musicTracks = emptyList(),
                musicTracksLoading = false,
                musicTracksError = null
            )
        }
        // Reuse the existing normal read-only warm-up; one-shot guard prevents duplicates.
        sessionWarmUp.trigger()

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    ScriptRuntime.runScript(
                        context = context,
                        moduleName = descriptor.moduleName,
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
                val presented = ScriptResultPresenter.present(runOutcome.result)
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
                val message = ScriptLogSanitizer.sanitize(
                    throwable.message ?: throwable.javaClass.simpleName
                ).ifBlank { "Script execution failed." }
                appendLog("Script runtime error: $message")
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

    private fun appendLog(raw: String) {
        val text = ScriptLogSanitizer.sanitize(raw)
        if (text.isBlank()) return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val current = _state.value
            val last = current.logs.lastOrNull()
            if (last != null && last.text == text && now - last.timestamp in 0..200) return
            val entry = ScriptLogEntry(
                id = logId.incrementAndGet(),
                timestamp = now,
                text = text
            )
            _state.value = current.copy(logs = (current.logs + entry).takeLast(500))
        }
    }
}
