package dev.animeshvarma.aetherion.plugins

import android.content.Context

/**
 * Builds display descriptors from authoritative manifests only:
 * - included plugins: app-owned assets/plugins_manifest.json (Python constants are ignored;
 *   empty in v0.0.1, where all plugins install from the Hub)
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
            validManifest(manifest) && manifest.source == "included" && !manifest.hubReviewed && manifest.module.startsWith("plugins.")
        }
    }

    suspend fun resolveAll(discovered: List<DiscoveredPlugin>): List<PluginDescriptor> {
        val result = mutableListOf<PluginDescriptor>()
        val reservedIds = bundled.map { it.id }.toSet()
        val usedIds = mutableSetOf<String>()
        for (item in discovered) {
            if (item.module.startsWith("custom.")) {
                val hash = pluginFiles.customFileHash(item.module) ?: continue
                val hubManifest = runCatching {
                    hubRegistry.resolve(item.module, hash)
                }.getOrNull()?.takeIf { manifest ->
                    isAuthoritativeHubManifest(
                        manifest = manifest,
                        module = item.module,
                        bundleHash = hash,
                        reservedIds = reservedIds
                    ) && manifest.id !in usedIds
                }
                if (hubManifest != null) {
                    usedIds += hubManifest.id
                    val logo = runCatching { hubRegistry.resolveLogo(item.module, hash) }
                        .getOrDefault("")
                    result += hubManifest.toDescriptor(
                        source = "hub",
                        hubReviewed = true,
                        logo = logo
                    )
                } else {
                    // Legacy/local compiled .pyc files are not rendered as unofficial: they
                    // need an authoritative Hub manifest to declare scopes.
                    if (!isUnofficialSourceFile(pluginFiles.customFilePath(item.module))) continue
                    val moduleId = item.module
                    if (!usedIds.add(moduleId)) continue
                    result += unofficialDescriptor(
                        staged = StagedPluginImport(
                            moduleName = moduleId,
                            stem = pluginFiles.customStem(moduleId),
                            extension = "file",
                            tempFile = java.io.File("/dev/null"),
                            hash = hash
                        ),
                        permissions = item.declaredPermissions ?: PluginPermissions()
                    )
                }
            } else {
                val manifest = bundled.firstOrNull { it.module == item.module } ?: continue
                if (!usedIds.add(manifest.id)) continue
                result += manifest.toDescriptor(source = "included", hubReviewed = false)
            }
        }
        return result
    }

    fun bundledManifest(): List<PluginManifest> = bundled

    fun hubDescriptor(manifest: PluginManifest, logo: String = ""): PluginDescriptor =
        manifest.toDescriptor(source = "hub", hubReviewed = true, logo = logo)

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
        permissions = permissions,
        backgroundSyncSeconds = 0
    )

    private fun PluginManifest.toDescriptor(
        source: String,
        hubReviewed: Boolean,
        logo: String = ""
    ): PluginDescriptor = PluginDescriptor(
        module = module,
        id = id,
        title = title,
        description = description,
        version = version,
        publisher = publisher,
        source = source,
        hubReviewed = hubReviewed,
        logo = logo,
        hash = hash,
        actionLabel = actionLabel.ifBlank { "Run" },
        confirmRun = confirmRun,
        confirmTitle = confirmTitle,
        confirmMessage = confirmMessage,
        permissions = permissions,
        backgroundSyncSeconds = backgroundSyncSeconds.coerceAtLeast(0)
    )

    companion object {
        const val BUNDLED_MANIFEST_ASSET = "plugins_manifest.json"
        private val PLUGIN_ID_PATTERN = Regex("^[A-Za-z0-9_.-]{1,64}$")
        private val MODULE_PATTERN = Regex("^(plugins|custom)\\.[A-Za-z_][A-Za-z0-9_]{0,63}$")

        internal fun isUnofficialSourceFile(file: java.io.File?): Boolean =
            file != null && file.extension.equals("py", ignoreCase = true)

        fun validManifest(manifest: PluginManifest): Boolean {
            if (!PLUGIN_ID_PATTERN.matches(manifest.id)) return false
            if (!MODULE_PATTERN.matches(manifest.module)) return false
            if (manifest.title.isBlank() || manifest.version.isBlank()) return false
            if (manifest.publisher.isBlank()) return false
            if (manifest.hash.isBlank()) return false
            return true
        }

        /**
         * Sanity checks before trusting a Hub manifest. The Hub registry hook is responsible for
         * authoritative fetch/hash/signature/allowlist verification; signature/allowlist
         * verification is not implemented while the Hub is offline.
         */
        internal fun isAuthoritativeHubManifest(
            manifest: PluginManifest,
            module: String,
            bundleHash: String,
            reservedIds: Set<String>
        ): Boolean {
            if (!validManifest(manifest)) return false
            if (manifest.source != "hub") return false
            if (!manifest.hubReviewed) return false
            if (manifest.module != module) return false
            if (!manifest.hash.equals(bundleHash, ignoreCase = true)) return false
            if (manifest.id in reservedIds) return false
            return true
        }
    }
}
