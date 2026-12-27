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
    val message: String,
    val isWarmup: Boolean = false,
    val warmupAction: String? = null
)

/** Process-wide, sanitized plugin activity log shown in the Logs tab (plugins only). */
@Singleton
class PluginLogCenter @Inject constructor() {
    private val lock = Any()
    private val nextId = AtomicLong(0)
    private val _logs = MutableStateFlow<List<PluginLogLine>>(emptyList())
    val logs: StateFlow<List<PluginLogLine>> = _logs.asStateFlow()

    fun append(
        plugin: String,
        raw: String,
        isWarmup: Boolean = false,
        warmupAction: String? = null
    ) {
        val message = PluginLogSanitizer.sanitize(raw)
        if (message.isBlank()) return
        val label = PluginLogSanitizer.sanitize(plugin).ifBlank { "Plugin" }
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val current = _logs.value
            val last = current.lastOrNull()
            val action = if (isWarmup) warmupAction else null
            if (last != null && last.plugin == label && last.message == message &&
                last.isWarmup == isWarmup && last.warmupAction == action && now - last.timestamp in 0..200
            ) {
                return
            }
            _logs.value = (current + PluginLogLine(
                id = nextId.incrementAndGet(),
                timestamp = now,
                plugin = label,
                message = message,
                isWarmup = isWarmup,
                warmupAction = action
            )).takeLast(MAX_LOGS)
        }
    }

    fun clear() {
        synchronized(lock) { _logs.value = emptyList() }
    }

    companion object {
        const val MAX_LOGS = 200
    }
}
