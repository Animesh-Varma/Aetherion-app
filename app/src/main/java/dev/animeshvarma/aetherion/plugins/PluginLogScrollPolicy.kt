package dev.animeshvarma.aetherion.plugins

/** Tracks log identity so the plugin settings page only auto-scrolls for genuinely new run logs. */
data class PluginLogScrollState(
    val count: Int = 0,
    val lastId: Long? = null
)

object PluginLogScrollPolicy {
    fun initial(count: Int, lastId: Long?): PluginLogScrollState =
        PluginLogScrollState(count = count, lastId = lastId)

    /**
     * Returns the next state and whether to scroll to the bottom. Initial/pre-existing logs never
     * scroll, and logs appended outside a user-visible run never yank the page.
     */
    fun onLogsUpdated(
        state: PluginLogScrollState,
        count: Int,
        lastId: Long?,
        isRunning: Boolean
    ): Pair<PluginLogScrollState, Boolean> {
        val appended = count > state.count
        val replaced = lastId != null && lastId != state.lastId && count >= state.count
        val changed = appended || replaced
        val shouldScroll = isRunning && changed && count > 0
        return PluginLogScrollState(count = count, lastId = lastId) to shouldScroll
    }
}
