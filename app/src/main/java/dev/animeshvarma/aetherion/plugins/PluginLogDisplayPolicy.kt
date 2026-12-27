package dev.animeshvarma.aetherion.plugins

/** Display model for logs: consecutive host warm-up lines collapse into one group. */
sealed interface PluginLogDisplayItem<out T> {
    val key: String

    data class Single<T>(
        val value: T,
        override val key: String
    ) : PluginLogDisplayItem<T>

    data class WarmupGroup<T>(
        val values: List<T>,
        override val key: String,
        val action: String? = null
    ) : PluginLogDisplayItem<T>
}

object PluginLogDisplayPolicy {
    fun <T> group(
        items: List<T>,
        isWarmup: (T) -> Boolean,
        keyOf: (T) -> String,
        warmupActionOf: (T) -> String? = { null }
    ): List<PluginLogDisplayItem<T>> {
        val out = mutableListOf<PluginLogDisplayItem<T>>()
        val warmup = mutableListOf<T>()
        fun flush() {
            if (warmup.isEmpty()) return
            val firstKey = keyOf(warmup.first())
            val lastKey = keyOf(warmup.last())
            out += PluginLogDisplayItem.WarmupGroup(
                values = warmup.toList(),
                key = "warmup:$firstKey:$lastKey",
                action = warmup.firstNotNullOfOrNull(warmupActionOf)
            )
            warmup.clear()
        }
        for (item in items) {
            if (isWarmup(item)) {
                warmup += item
            } else {
                flush()
                out += PluginLogDisplayItem.Single(
                    value = item,
                    key = "single:${keyOf(item)}"
                )
            }
        }
        flush()
        return out
    }
}
