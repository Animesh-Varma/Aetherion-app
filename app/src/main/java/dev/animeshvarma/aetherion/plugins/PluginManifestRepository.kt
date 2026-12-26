package dev.animeshvarma.aetherion.plugins

import android.content.Context
import kotlinx.serialization.encodeToString

/**
 * Builds display descriptors from authoritative manifests only:
 * - bundled plugins: app-owned assets/plugins_manifest.json (Python constants are ignored)
 * - custom plugins: authoritative Hub manifest when available; otherwise Unofficial with file hash
 */
class PluginManifestRepository(
    private val context: Context,
    private val pluginFiles: PluginFiles,
    private val hubRegistry: HubPluginRegistry
) {
    private val bundled: List<PluginManifest> by lazy { loadBundledManifest() }

    private fun loadBundledManifest(): List<PluginManifest> {
        return runCatching {
            val raw = context.assets.open(BUNDLED_MANIFEST_ASSET).bufferedReader().use { it.readText() }
            PluginJson.parseManifestFile(raw).plugins
        }.getOrNull().orEmpty().filter { manifest ->
            validManifest(manifest) && manifest.source == "built-in" && !manifest.hubReviewed
        }
    }

    suspend fun resolveAll(discovered: List<DiscoveredPlugin>): List<PluginDescriptor> {
        val result = mutableListOf<PluginDescriptor>()
        for (item in discovered) {
            if (item.module.startsWith("custom.")) {
                val hash = pluginFiles.customFileHash(item.module) ?: continue
                val hubManifest = runCatching {
                    hubRegistry.resolve(item.module, hash)
                }.getOrNull()?.takeIf { manifest ->
                    validManifest(manifest) &&
                        manifest.module == item.module &&
                        manifest.hubReviewed &&
                        manifest.hash.equals(hash, ignoreCase = true)
                }
                if (hubManifest != null) {
                    result += hubManifest.toDescriptor(source = "hub", hubReviewed = true)
                } else {
                    result += unofficialDescriptor(
                        staged = StagedPluginImport(
                            moduleName = item.module,
                            stem = pluginFiles.customStem(item.module),
                            extension = "file",
                            tempFile = java.io.File("/dev/null"),
                            hash = hash
                        ),
                        permissions = item.declaredPermissions ?: PluginPermissions()
                    )
                }
            } else {
                val manifest = bundled.firstOrNull { it.module == item.module } ?: continue
                result += manifest.toDescriptor(source = "built-in", hubReviewed = false)
            }
        }
        return result
    }

    fun bundledManifest(): List<PluginManifest> = bundled

    fun unofficialDescriptor(
        staged: StagedPluginImport,
        permissions: PluginPermissions
    ): PluginDescriptor = PluginDescriptor(
        module = staged.moduleName,
        id = staged.moduleName,
        title = staged.stem,
        description = "Local custom plugin (unofficial; no Hub manifest).",
        version = "—",
        publisher = "",
        source = "unofficial",
        hubReviewed = false,
        hash = staged.hash,
        actionLabel = "Run",
        confirmRun = true,
        confirmTitle = "Run ${staged.stem}?",
        confirmMessage = "This unofficial plugin runs in-process with app permissions.",
        permissions = permissions
    )

    private fun PluginManifest.toDescriptor(
        source: String,
        hubReviewed: Boolean
    ): PluginDescriptor = PluginDescriptor(
        module = module,
        id = id,
        title = title,
        description = description,
        version = version,
        publisher = publisher,
        source = source,
        hubReviewed = hubReviewed,
        hash = hash,
        actionLabel = actionLabel.ifBlank { "Run" },
        confirmRun = confirmRun,
        confirmTitle = confirmTitle,
        confirmMessage = confirmMessage,
        permissions = permissions
    )

    private fun validManifest(manifest: PluginManifest): Boolean {
        if (!PLUGIN_ID_PATTERN.matches(manifest.id)) return false
        if (!MODULE_PATTERN.matches(manifest.module)) return false
        if (manifest.title.isBlank() || manifest.version.isBlank()) return false
        if (manifest.publisher.isBlank()) return false
        if (manifest.hash.isBlank()) return false
        return true
    }

    companion object {
        const val BUNDLED_MANIFEST_ASSET = "plugins_manifest.json"
        private val PLUGIN_ID_PATTERN = Regex("^[A-Za-z0-9_.-]{1,64}$")
        private val MODULE_PATTERN = Regex("^plugins\\.[A-Za-z_][A-Za-z0-9_]{0,63}$")
    }
}
