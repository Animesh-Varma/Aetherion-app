package dev.animeshvarma.aetherion.util

import java.util.Locale

/**
 * Builds `x-ig-nav-chain` from Aetherion's own navigation state.
 *
 * Entry grammar (eight colon-separated fields):
 * `ScreenClass:module_name:index:source:created_ts:::updated_ts`
 * where timestamps are epoch seconds plus an un-padded fractional millisecond part.
 */
class NavChainTracker(
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    data class Entry(
        val screenClass: String,
        val moduleName: String,
        val index: Int,
        val source: String,
        val createdAtMs: Long,
        val updatedAtMs: Long
    )

    private val entries = mutableListOf<Entry>()

    @Synchronized
    fun record(
        screenClass: String,
        moduleName: String,
        source: String,
        timestampMs: Long = nowMs()
    ) {
        entries += Entry(
            screenClass = sanitizeClassToken(screenClass),
            moduleName = sanitizeSnakeToken(moduleName),
            index = entries.size + 1,
            source = sanitizeSnakeToken(source),
            createdAtMs = timestampMs,
            updatedAtMs = timestampMs
        )
        if (entries.size > MAX_STORED_ENTRIES) {
            entries.removeAt(0)
        }
    }

    @Synchronized
    fun currentChain(): String {
        if (entries.isEmpty()) {
            record("MainActivity", "aetherion_login", "app_launch")
        }
        return format(entries)
    }

    internal fun format(sourceEntries: List<Entry>): String {
        if (sourceEntries.isEmpty()) return ""
        val parts = mutableListOf<String>()
        if (sourceEntries.size > MAX_DISPLAY_ENTRIES) {
            val omitted = sourceEntries.size - MAX_DISPLAY_ENTRIES
            sourceEntries.take(3).forEach { parts += formatEntry(it) }
            parts += "TRUNCATEDx$omitted"
            sourceEntries.takeLast(7).forEach { parts += formatEntry(it) }
        } else {
            sourceEntries.forEach { parts += formatEntry(it) }
        }
        return parts.joinToString(",")
    }

    private fun formatEntry(entry: Entry): String {
        val created = formatTimestamp(entry.createdAtMs)
        val updated = formatTimestamp(entry.updatedAtMs)
        return "${entry.screenClass}:${entry.moduleName}:${entry.index}:${entry.source}:" +
            "$created:::$updated"
    }

    private fun sanitizeClassToken(raw: String): String {
        val cleaned = raw.trim().filter { it.isLetterOrDigit() || it == '_' }
        return cleaned.ifBlank { "MainActivity" }
    }

    private fun sanitizeSnakeToken(raw: String): String {
        val cleaned = raw.trim().lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
        return cleaned.ifBlank { "unknown" }
    }

    companion object {
        private const val MAX_DISPLAY_ENTRIES = 10
        private const val MAX_STORED_ENTRIES = 64

        internal fun formatTimestamp(epochMs: Long): String {
            val seconds = epochMs / 1000L
            val millis = epochMs % 1000L
            return "$seconds.$millis"
        }
    }
}
