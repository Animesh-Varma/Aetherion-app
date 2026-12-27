package dev.animeshvarma.aetherion.plugins

/** User-facing compatibility messages for sandbox/static validation failures. */
object PluginCompatibilityPolicy {
    const val HUB_UPDATE_REQUIRED =
        "This installed Hub plugin is incompatible with this version of Aetherion. Update it from the Hub."
    const val HUB_REINSTALL_REQUIRED =
        "This installed Hub plugin is incompatible with this version of Aetherion. Reinstall it from the Hub."
    const val LOCAL_INCOMPATIBLE =
        "This plugin is incompatible with this version of Aetherion's sandbox. Update it or remove it."
    const val HUB_BUNDLE_INCOMPATIBLE =
        "This Hub plugin is not compatible with this version of Aetherion. Sync the Hub and try again."
    const val STALE_HUB_CARD =
        "Incompatible installed version — update from the Hub or reinstall it."
    const val UNMATCHED_HUB_CARD =
        "This plugin could not be validated for this version of Aetherion. Delete it and reinstall it from the Hub."
    const val INVALID_LOCAL_CARD =
        "This plugin could not be validated for this version of Aetherion. Update it or remove it."

    private val SANDBOX_MARKERS = listOf(
        "plugin sandbox",
        "sandbox validation",
        "private/dunder attribute",
        "attribute is not allowed",
        "attribute not allowed in sandbox",
        "attribute not available in sandbox",
        "module attribute not allowed in sandbox",
        "relative imports are not allowed",
        "wildcard imports are not allowed",
        "class definitions are not allowed",
        "cannot read plugin source",
        "plugin source is too large",
        "plugin source must be text",
        "expected a python module",
        "syntax error: line",
        "plugin must define a top-level",
        "custom plugin inspection requires",
        "plugin file not found",
        "compiled plugin bundles cannot be loaded by the sandbox",
        "bundled plugin must be a sandboxable",
        "plugins cannot modify imported modules"
    )

    fun isSandboxFailure(raw: String?): Boolean {
        val text = raw?.lowercase().orEmpty()
        if (text.isBlank()) return false
        return SANDBOX_MARKERS.any { it in text }
    }

    fun installFailureMessage(raw: String?, fallback: String): String {
        val safe = PluginLogSanitizer.sanitize(raw).ifBlank { fallback }
        return if (isSandboxFailure(raw ?: safe)) HUB_BUNDLE_INCOMPATIBLE else safe
    }

    fun userMessage(
        raw: String?,
        descriptor: PluginDescriptor,
        updateAvailable: Boolean,
        fallback: String
    ): String {
        val safe = PluginLogSanitizer.sanitize(raw).ifBlank { fallback }
        if (!isSandboxFailure(raw ?: safe)) return safe
        return when {
            descriptor.source == "hub" && descriptor.hubReviewed && updateAvailable ->
                HUB_UPDATE_REQUIRED
            descriptor.source == "hub" && descriptor.hubReviewed ->
                HUB_REINSTALL_REQUIRED
            else -> LOCAL_INCOMPATIBLE
        }
    }
}
