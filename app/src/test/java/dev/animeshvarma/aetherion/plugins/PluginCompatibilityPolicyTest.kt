package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginCompatibilityPolicyTest {

    private fun descriptor(
        source: String = "hub",
        hubReviewed: Boolean = source == "hub"
    ) = PluginDescriptor(
        module = if (source == "hub") "custom.euterpe" else "custom.local",
        id = if (source == "hub") "euterpe" else "local",
        title = "Euterpe",
        description = "desc",
        version = "1.0.0",
        publisher = "Animesh Varma",
        source = source,
        hubReviewed = hubReviewed,
        hash = "old-hash"
    )

    @Test
    fun detectsSandboxValidationFailures() {
        assertTrue(PluginCompatibilityPolicy.isSandboxFailure(
            "euterpe.py:701: private/dunder attribute access is not allowed: __class__"
        ))
        assertTrue(PluginCompatibilityPolicy.isSandboxFailure(
            "import not allowed in plugin sandbox: os"
        ))
        assertTrue(PluginCompatibilityPolicy.isSandboxFailure("class definitions are not allowed in plugin sandbox"))
        assertTrue(PluginCompatibilityPolicy.isSandboxFailure("plugin failed sandbox validation"))
        assertFalse(PluginCompatibilityPolicy.isSandboxFailure("Could not reach the Plugin Hub."))
        assertFalse(PluginCompatibilityPolicy.isSandboxFailure("Downloaded plugin did not match its Hub manifest hash."))
    }

    @Test
    fun sandboxFailureMapsToActionableHubOrLocalMessage() {
        val raw = "profile_viewer.py:12: private/dunder attribute access is not allowed: __class__"
        assertEquals(
            PluginCompatibilityPolicy.HUB_UPDATE_REQUIRED,
            PluginCompatibilityPolicy.userMessage(
                raw, descriptor(), updateAvailable = true, fallback = "Unable to load plugin."
            )
        )
        assertEquals(
            PluginCompatibilityPolicy.HUB_REINSTALL_REQUIRED,
            PluginCompatibilityPolicy.userMessage(
                raw, descriptor(), updateAvailable = false, fallback = "Unable to load plugin."
            )
        )
        val local = PluginCompatibilityPolicy.userMessage(
            raw, descriptor(source = "unofficial"), updateAvailable = false, fallback = "Unable to load plugin."
        )
        assertEquals(PluginCompatibilityPolicy.LOCAL_INCOMPATIBLE, local)
        assertFalse(local.contains("__class__"))
        assertFalse(local.contains("private/dunder"))
    }

    @Test
    fun hubInstallSandboxFailureMapsToSyncGuidance() {
        val message = PluginCompatibilityPolicy.installFailureMessage(
            "import not allowed in plugin sandbox: os",
            "Plugin failed sandbox validation."
        )
        assertEquals(PluginCompatibilityPolicy.HUB_BUNDLE_INCOMPATIBLE, message)
        assertTrue(message.contains("Sync the Hub"))
        assertEquals(
            "Downloaded plugin did not match its Hub manifest hash. Sync the Hub and try again.",
            PluginCompatibilityPolicy.installFailureMessage(
                "Downloaded plugin did not match its Hub manifest hash. Sync the Hub and try again.",
                "fallback"
            )
        )
    }

    @Test
    fun nonSandboxErrorsRemainSanitizedAndUseFallbackWhenBlank() {
        val raw = "Could not reach token=abc123 secret"
        val message = PluginCompatibilityPolicy.userMessage(
            raw, descriptor(), updateAvailable = false, fallback = "Unable to load plugin."
        )
        assertTrue(message.startsWith("Could not reach"))
        assertFalse(message.contains("abc123"))
        assertEquals(
            "Unable to load plugin.",
            PluginCompatibilityPolicy.userMessage(
                null, descriptor(), updateAvailable = false, fallback = "Unable to load plugin."
            )
        )
    }
}
