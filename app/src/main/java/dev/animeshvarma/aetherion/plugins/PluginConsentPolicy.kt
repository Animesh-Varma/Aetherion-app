package dev.animeshvarma.aetherion.plugins

/** Snapshot of what the user approved for an unofficial/custom plugin in this session. */
data class UnofficialConsentSnapshot(
    val hash: String,
    val permissions: PluginPermissions
)

/**
 * Pure consent decisions used by the plugin manager. Kept separate so opt-out, permission
 * expansion, and unofficial snapshot matching can be unit-tested without Android.
 */
object PluginConsentPolicy {
    fun unofficialGrantMatches(
        grant: UnofficialConsentSnapshot?,
        currentHash: String,
        currentPermissions: PluginPermissions
    ): Boolean {
        if (grant == null) return false
        val granted = grant.permissions.normalizedOrNull() ?: return false
        val current = currentPermissions.normalizedOrNull() ?: return false
        return grant.hash == currentHash && granted.signature() == current.signature()
    }

    fun unofficialConsentRequired(
        grant: UnofficialConsentSnapshot?,
        currentHash: String,
        currentPermissions: PluginPermissions
    ): Boolean = !unofficialGrantMatches(grant, currentHash, currentPermissions)

    fun unofficialExpanded(
        grant: UnofficialConsentSnapshot?,
        currentPermissions: PluginPermissions
    ): Boolean {
        if (grant == null) return false
        val granted = grant.permissions.normalizedOrNull() ?: return true
        val current = currentPermissions.normalizedOrNull() ?: return true
        return current.expandedFrom(granted)
    }

    /**
     * Per-plugin Hub opt-out only skips repeat consent for an already-consented Hub plugin whose
     * scopes and background_sync_seconds have not changed. Brand-new Hub installs (no previous
     * grant), expanded scopes, and background-sync changes still require consent.
     */
    fun hubConsentRequired(
        optOut: Boolean,
        previouslyGranted: PluginPermissions?,
        hasStoredConsent: Boolean,
        currentPermissions: PluginPermissions,
        previousBackgroundSyncSeconds: Int? = null,
        currentBackgroundSyncSeconds: Int = 0
    ): Boolean {
        val current = currentPermissions.normalizedOrNull() ?: return true
        if (previouslyGranted != null) {
            val previous = previouslyGranted.normalizedOrNull() ?: return true
            if (current.expandedFrom(previous)) return true
            if (previousBackgroundSyncSeconds != currentBackgroundSyncSeconds) return true
        }
        if (optOut && previouslyGranted != null) {
            return false
        }
        return !hasStoredConsent
    }
}

/** Pure consent-flow rules: three review pages, then an immediate explicit confirmation. */
object PluginConsentFlowPolicy {
    const val LAST_STEP = 2

    fun isFinalStep(step: Int): Boolean = step == LAST_STEP

    fun confirmEnabled(action: PluginConsentAction, step: Int): Boolean =
        step == LAST_STEP

    fun confirmLabel(action: PluginConsentAction): String = when (action) {
        PluginConsentAction.INSTALL -> "Install"
        PluginConsentAction.ENABLE -> "Enable"
        PluginConsentAction.OPEN -> "Continue"
        PluginConsentAction.HUB_INSTALL -> "Install"
        PluginConsentAction.BACKGROUND -> "Allow"
    }
}
