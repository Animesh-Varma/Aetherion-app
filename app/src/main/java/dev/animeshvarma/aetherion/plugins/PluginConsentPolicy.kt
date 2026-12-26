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
    ): Boolean = grant != null &&
        grant.hash == currentHash &&
        grant.permissions.signature() == currentPermissions.signature()

    fun unofficialConsentRequired(
        grant: UnofficialConsentSnapshot?,
        currentHash: String,
        currentPermissions: PluginPermissions
    ): Boolean = !unofficialGrantMatches(grant, currentHash, currentPermissions)

    fun unofficialExpanded(
        grant: UnofficialConsentSnapshot?,
        currentPermissions: PluginPermissions
    ): Boolean = grant != null && currentPermissions.expandedFrom(grant.permissions)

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
        if (previouslyGranted != null) {
            if (currentPermissions.expandedFrom(previouslyGranted)) return true
            if (previousBackgroundSyncSeconds != currentBackgroundSyncSeconds) return true
        }
        if (optOut && previouslyGranted != null) {
            return false
        }
        return !hasStoredConsent
    }
}
