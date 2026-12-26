package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HubManifestPolicyTest {

    private fun manifest(
        id: String = "hub_tool",
        module: String = "custom.hub_tool",
        source: String = "hub",
        hubReviewed: Boolean = true,
        hash: String = "abc123",
        publisher: String = "Publisher"
    ) = PluginManifest(
        id = id,
        module = module,
        title = "Hub Tool",
        version = "1.0.0",
        publisher = publisher,
        source = source,
        hubReviewed = hubReviewed,
        hash = hash,
        permissions = PluginPermissions(actions = listOf("profile.read"))
    )

    @Test
    fun onlyPythonSourcesCanRenderAsUnofficialCustomPlugins() {
        org.junit.Assert.assertTrue(
            PluginManifestRepository.isUnofficialSourceFile(java.io.File("custom_plugins/legacy.py"))
        )
        org.junit.Assert.assertFalse(
            PluginManifestRepository.isUnofficialSourceFile(java.io.File("custom_plugins/legacy.pyc"))
        )
        org.junit.Assert.assertFalse(PluginManifestRepository.isUnofficialSourceFile(null))
    }

    @Test
    fun authoritativeHubManifestRequiresSourceReviewedHashModuleAndUniqueId() {
        val reserved = setOf("euterpe", "profile_viewer", "set_note")
        assertTrue(
            PluginManifestRepository.isAuthoritativeHubManifest(
                manifest(), "custom.hub_tool", "abc123", reserved
            )
        )
        assertFalse(
            PluginManifestRepository.isAuthoritativeHubManifest(
                manifest(source = "included"), "custom.hub_tool", "abc123", reserved
            )
        )
        assertFalse(
            PluginManifestRepository.isAuthoritativeHubManifest(
                manifest(hubReviewed = false), "custom.hub_tool", "abc123", reserved
            )
        )
        assertFalse(
            PluginManifestRepository.isAuthoritativeHubManifest(
                manifest(hash = "different"), "custom.hub_tool", "abc123", reserved
            )
        )
        assertFalse(
            PluginManifestRepository.isAuthoritativeHubManifest(
                manifest(), "custom.other_name", "abc123", reserved
            )
        )
        assertFalse(
            PluginManifestRepository.isAuthoritativeHubManifest(
                manifest(id = "euterpe"), "custom.hub_tool", "abc123", reserved
            )
        )
        assertFalse(
            PluginManifestRepository.isAuthoritativeHubManifest(
                manifest(publisher = " "), "custom.hub_tool", "abc123", reserved
            )
        )
    }
}
