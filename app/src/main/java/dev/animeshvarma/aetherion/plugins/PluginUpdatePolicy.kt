package dev.animeshvarma.aetherion.plugins

/** Update availability derived from the installed descriptor vs the latest Hub snapshot entry. */
data class PluginUpdateInfo(
    val pluginId: String,
    val installedVersion: String,
    val latestVersion: String,
    val versionChanged: Boolean,
    val hashChanged: Boolean
)

object PluginUpdatePolicy {
    /**
     * Only Hub-installed reviewed plugins are eligible (unofficial/local files are untouched).
     * A different manifest version or bundle hash marks an update; same version + hash is current.
     */
    fun updateInfo(installed: PluginDescriptor, hubEntry: HubPluginEntry?): PluginUpdateInfo? {
        if (installed.source != "hub" || installed.isUnofficial) return null
        val manifest = hubEntry?.manifest ?: return null
        if (manifest.id != installed.id ||
            manifest.source != "hub" ||
            !manifest.hubReviewed ||
            !PluginManifestRepository.validManifest(manifest)
        ) {
            return null
        }
        val versionChanged = manifest.version != installed.version
        val hashChanged = !manifest.hash.equals(installed.hash, ignoreCase = true)
        if (!versionChanged && !hashChanged) return null
        return PluginUpdateInfo(
            pluginId = installed.id,
            installedVersion = installed.version,
            latestVersion = manifest.version,
            versionChanged = versionChanged,
            hashChanged = hashChanged
        )
    }

    fun summary(info: PluginUpdateInfo): String = when {
        info.versionChanged ->
            "Update available: v${info.installedVersion} → v${info.latestVersion}"
        else ->
            "Update available: bundle changed (v${info.installedVersion})"
    }
}


/** Pure validation for recognizing an outdated Hub-installed bundle for update checking. */
object PluginHubInstallProvenance {
    fun matches(
        module: String,
        bundleHash: String,
        manifest: PluginManifest?,
        storedVersionHash: Pair<String, String>?,
        reservedIds: Set<String>,
        usedIds: Set<String>
    ): Boolean {
        if (manifest == null || storedVersionHash == null) return false
        if (!manifest.module.startsWith("custom.")) return false
        if (manifest.module != module) return false
        if (manifest.id != module.removePrefix("custom.")) return false
        if (manifest.source != "hub" || !manifest.hubReviewed) return false
        if (!PluginManifestRepository.validManifest(manifest)) return false
        if (manifest.id in reservedIds || manifest.id in usedIds) return false
        return storedVersionHash.first.isNotBlank() &&
            storedVersionHash.second.equals(bundleHash, ignoreCase = true)
    }
}
