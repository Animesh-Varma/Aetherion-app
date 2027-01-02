package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginConsentPolicyTest {

    private val base = PluginPermissions(
        actions = listOf("notes.create"),
        networkDomains = listOf("ws.audioscrobbler.com"),
        storage = true,
        secrets = listOf("api_key")
    )

    @Test
    fun unofficialSnapshotRequiresSameHashAndPermissionSignature() {
        val grant = UnofficialConsentSnapshot(hash = "hash-a", permissions = base)
        assertFalse(
            PluginConsentPolicy.unofficialConsentRequired(grant, "hash-a", base)
        )
        assertTrue(
            PluginConsentPolicy.unofficialConsentRequired(grant, "hash-b", base)
        )
        assertTrue(
            PluginConsentPolicy.unofficialConsentRequired(
                grant,
                "hash-a",
                base.copy(actions = base.actions + "notes.delete")
            )
        )
        assertTrue(
            PluginConsentPolicy.unofficialConsentRequired(null, "hash-a", base)
        )
    }

    @Test
    fun unofficialExpansionDetectsNewPermissions() {
        val grant = UnofficialConsentSnapshot(hash = "hash-a", permissions = base)
        assertFalse(PluginConsentPolicy.unofficialExpanded(grant, base))
        assertTrue(
            PluginConsentPolicy.unofficialExpanded(
                grant,
                base.copy(networkDomains = listOf("ws.audioscrobbler.com", "example.com"))
            )
        )
        assertTrue(
            PluginConsentPolicy.unofficialExpanded(
                grant,
                base.copy(secrets = listOf("api_key", "session_token"))
            )
        )
        assertTrue(
            PluginConsentPolicy.unofficialExpanded(
                grant,
                base.copy(storage = true).copy(actions = listOf("profile.read"))
            )
        )
        assertTrue(
            PluginConsentPolicy.unofficialExpanded(
                grant,
                base.copy(backgroundWork = true)
            )
        )
    }

    @Test
    fun hubOptOutIsPerPluginSkipsOnlyUnchangedUpdatesAndPromptsOnScopeOrIntervalChange() {
        // Brand-new Hub plugin: opt-out set from a previous plugin, no previous grant -> consent.
        assertTrue(
            PluginConsentPolicy.hubConsentRequired(
                optOut = true,
                previouslyGranted = null,
                hasStoredConsent = false,
                currentPermissions = base,
                previousBackgroundSyncSeconds = 0,
                currentBackgroundSyncSeconds = 0
            )
        )
        // Already-consented Hub plugin, unchanged scopes -> opt-out skips repeat consent.
        assertFalse(
            PluginConsentPolicy.hubConsentRequired(
                optOut = true,
                previouslyGranted = base,
                hasStoredConsent = true,
                currentPermissions = base,
                previousBackgroundSyncSeconds = 0,
                currentBackgroundSyncSeconds = 0
            )
        )
        // Expanded scopes re-prompt even with opt-out.
        assertTrue(
            PluginConsentPolicy.hubConsentRequired(
                optOut = true,
                previouslyGranted = base,
                hasStoredConsent = true,
                currentPermissions = base.copy(actions = base.actions + "notes.delete"),
                previousBackgroundSyncSeconds = 0,
                currentBackgroundSyncSeconds = 0
            )
        )
        // Without opt-out, stored consent still decides.
        assertTrue(
            PluginConsentPolicy.hubConsentRequired(
                optOut = false,
                previouslyGranted = base,
                hasStoredConsent = false,
                currentPermissions = base,
                previousBackgroundSyncSeconds = 0,
                currentBackgroundSyncSeconds = 0
            )
        )
        assertFalse(
            PluginConsentPolicy.hubConsentRequired(
                optOut = false,
                previouslyGranted = base,
                hasStoredConsent = true,
                currentPermissions = base,
                previousBackgroundSyncSeconds = 0,
                currentBackgroundSyncSeconds = 0
            )
        )
        // Background sync interval change re-prompts even with opt-out.
        assertTrue(
            PluginConsentPolicy.hubConsentRequired(
                optOut = true,
                previouslyGranted = base,
                hasStoredConsent = true,
                currentPermissions = base,
                previousBackgroundSyncSeconds = 300,
                currentBackgroundSyncSeconds = 60
            )
        )
        assertTrue(
            PluginConsentPolicy.hubConsentRequired(
                optOut = true,
                previouslyGranted = base,
                hasStoredConsent = true,
                currentPermissions = base,
                previousBackgroundSyncSeconds = null,
                currentBackgroundSyncSeconds = 0
            )
        )
    }


    @Test
    fun invalidNetworkDomainPermissionsNeverMatchConsentOrSkipReprompting() {
        val invalid = base.copy(networkDomains = listOf("*.example.com"))
        val invalidGrant = UnofficialConsentSnapshot(hash = "hash-a", permissions = invalid)
        assertFalse(
            PluginConsentPolicy.unofficialGrantMatches(invalidGrant, "hash-a", invalid)
        )
        assertTrue(
            PluginConsentPolicy.unofficialConsentRequired(invalidGrant, "hash-a", invalid)
        )
        assertTrue(
            PluginConsentPolicy.unofficialExpanded(
                UnofficialConsentSnapshot(hash = "hash-a", permissions = base),
                invalid
            )
        )
        assertTrue(
            PluginConsentPolicy.hubConsentRequired(
                optOut = true,
                previouslyGranted = base,
                hasStoredConsent = true,
                currentPermissions = invalid,
                previousBackgroundSyncSeconds = 0,
                currentBackgroundSyncSeconds = 0
            )
        )
        // Case/duplicate changes normalize to the same consent snapshot.
        val uppercase = base.copy(
            actions = listOf("NOTES.CREATE", "notes.create"),
            networkDomains = listOf("WS.Audioscrobbler.com", "ws.audioscrobbler.com")
        )
        assertTrue(
            PluginConsentPolicy.unofficialGrantMatches(
                UnofficialConsentSnapshot(hash = "hash-a", permissions = base),
                "hash-a",
                uppercase
            )
        )
        assertFalse(
            PluginConsentPolicy.hubConsentRequired(
                optOut = true,
                previouslyGranted = base,
                hasStoredConsent = true,
                currentPermissions = uppercase,
                previousBackgroundSyncSeconds = 0,
                currentBackgroundSyncSeconds = 0
            )
        )
    }

    @Test
    fun finalInstallStepIsImmediateForHubAndLocalInstalls() {
        assertTrue(PluginConsentFlowPolicy.isFinalStep(PluginConsentFlowPolicy.LAST_STEP))
        assertTrue(PluginConsentFlowPolicy.confirmEnabled(
            PluginConsentAction.HUB_INSTALL, PluginConsentFlowPolicy.LAST_STEP
        ))
        assertTrue(PluginConsentFlowPolicy.confirmEnabled(
            PluginConsentAction.INSTALL, PluginConsentFlowPolicy.LAST_STEP
        ))
        assertFalse(PluginConsentFlowPolicy.confirmEnabled(PluginConsentAction.HUB_INSTALL, 0))
        assertFalse(PluginConsentFlowPolicy.confirmEnabled(PluginConsentAction.HUB_INSTALL, 1))
        assertFalse(PluginConsentFlowPolicy.isFinalStep(0))
        org.junit.Assert.assertEquals("Install", PluginConsentFlowPolicy.confirmLabel(PluginConsentAction.HUB_INSTALL))
        org.junit.Assert.assertEquals("Install", PluginConsentFlowPolicy.confirmLabel(PluginConsentAction.INSTALL))
    }
}
