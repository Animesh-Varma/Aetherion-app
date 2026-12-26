package dev.animeshvarma.aetherion.plugins

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledPluginManifestTest {

    private fun manifest(): PluginManifestFile {
        val raw = File("src/main/assets/plugins_manifest.json").readText()
        return PluginJson.parseManifestFile(raw)
    }

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }

    @Test
    fun bundledManifestIsAppOwnedAndMatchesPythonFiles() {
        val manifest = manifest()
        assertEquals(1, manifest.version)
        assertEquals(listOf("profile_viewer", "set_note", "euterpe"), manifest.plugins.map { it.id })
        for (plugin in manifest.plugins) {
            assertTrue("built-in source", plugin.source == "built-in")
            assertFalse("built-ins are not hub-reviewed", plugin.hubReviewed)
            assertEquals("Animesh Varma", plugin.publisher)
            assertEquals(plugin.module, "plugins.${plugin.id}")
            val file = File("src/main/python/plugins/${plugin.id}.py")
            assertTrue("python file exists: ${plugin.id}", file.isFile)
            assertEquals("manifest hash for ${plugin.id}", sha256(file), plugin.hash)
        }
    }

    @Test
    fun euterpeIsNamedForLastFmAndDeclaresExpectedScopes() {
        val euterpe = manifest().plugins.first { it.id == "euterpe" }
        assertEquals("Euterpe", euterpe.title)
        assertTrue(euterpe.description.contains("scrobbled") || euterpe.description.contains("Last.fm"))
        assertEquals("0.0.1", euterpe.version)
        assertEquals(300, euterpe.backgroundSyncSeconds)
        assertEquals(listOf("media.read", "notes.read", "notes.create"), euterpe.permissions.actions)
        assertEquals(listOf("lfm.xiffy.nl"), euterpe.permissions.networkDomains)
        assertTrue("Euterpe requests background work", euterpe.permissions.backgroundWork)
        assertTrue(euterpe.permissions.storage)
        assertTrue("Euterpe is username-only", euterpe.permissions.secrets.isEmpty())
        assertFalse("Euterpe wants automatic native steps", euterpe.permissions.noStep)
        assertEquals("0.0.1", manifest().plugins.first { it.id == "set_note" }.version)
        assertEquals(0, manifest().plugins.first { it.id == "set_note" }.backgroundSyncSeconds)
        assertEquals(0, manifest().plugins.first { it.id == "profile_viewer" }.backgroundSyncSeconds)
    }

    @Test
    fun builtInPluginsDeclareNoUndeclaredNetworkOrSecretScopes() {
        val plugins = manifest().plugins.associateBy { it.id }
        assertEquals(listOf("profile.read"), plugins.getValue("profile_viewer").permissions.actions)
        assertEquals(listOf("notes.create"), plugins.getValue("set_note").permissions.actions)
        assertTrue(plugins.getValue("profile_viewer").permissions.networkDomains.isEmpty())
        assertTrue(plugins.getValue("profile_viewer").permissions.secrets.isEmpty())
        assertTrue(plugins.getValue("set_note").permissions.networkDomains.isEmpty())
        assertTrue(plugins.getValue("set_note").permissions.secrets.isEmpty())
        assertFalse(plugins.getValue("profile_viewer").permissions.backgroundWork)
        assertFalse(plugins.getValue("set_note").permissions.backgroundWork)
    }
}
