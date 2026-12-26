package dev.animeshvarma.aetherion.plugins

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

data class PluginLogLine(
    val id: Long,
    val timestamp: Long,
    val plugin: String,
    val message: String
)

/** Process-wide, sanitized plugin activity log shown in the Logs tab (plugins only). */
@Singleton
class PluginLogCenter @Inject constructor() {
    private val lock = Any()
    private val nextId = AtomicLong(0)
    private val _logs = MutableStateFlow<List<PluginLogLine>>(emptyList())
    val logs: StateFlow<List<PluginLogLine>> = _logs.asStateFlow()

    fun append(plugin: String, raw: String) {
        val message = PluginLogSanitizer.sanitize(raw)
        if (message.isBlank()) return
        val label = PluginLogSanitizer.sanitize(plugin).ifBlank { "Plugin" }
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val current = _logs.value
            val last = current.lastOrNull()
            if (last != null && last.plugin == label && last.message == message && now - last.timestamp in 0..200) {
                return
            }
            _logs.value = (current + PluginLogLine(
                id = nextId.incrementAndGet(),
                timestamp = now,
                plugin = label,
                message = message
            )).takeLast(500)
        }
    }

    fun clear() {
        synchronized(lock) { _logs.value = emptyList() }
    }
}
