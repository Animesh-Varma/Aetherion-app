package dev.animeshvarma.aetherion.plugins

/** Result of checking the plugin hub repository. */
sealed interface PluginHubResult {
    data class Offline(val message: String) : PluginHubResult
    data class Available(val message: String, val entries: List<String> = emptyList()) : PluginHubResult
    data class Failed(val message: String) : PluginHubResult
}

/** Source for hub plugins. The hub repository is not online yet. */
interface PluginHubRepository {
    suspend fun load(): PluginHubResult
}

class OfflinePluginHubRepository(
    private val message: String = "The plugin hub repository isn't online yet."
) : PluginHubRepository {
    override suspend fun load(): PluginHubResult = PluginHubResult.Offline(message)
}
