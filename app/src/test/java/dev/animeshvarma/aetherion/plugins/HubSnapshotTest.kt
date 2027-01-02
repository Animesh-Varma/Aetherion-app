package dev.animeshvarma.aetherion.plugins

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubSnapshotTest {

    @Test
    fun bundledSnapshotHasThreeHubReadmesAndManifests() {
        val raw = File("src/main/assets/hub_snapshot.json").readText()
        val snapshot = HubSnapshotPolicy.parseSnapshot(raw)
        assertNotNull(snapshot)
        assertEquals(1, snapshot!!.schema)
        assertEquals(listOf("profile_viewer", "set_note", "euterpe"), snapshot.plugins.map { it.id })
        snapshot.plugins.forEach { entry ->
            assertEquals("hub", entry.manifest.source)
            assertTrue(entry.manifest.hubReviewed)
            assertEquals("custom.${entry.id}", entry.manifest.module)
            assertTrue("README for ${entry.id}", entry.readme.length > 100)
        }
        assertEquals("0.0.1", snapshot.plugins.first { it.id == "profile_viewer" }.manifest.version)
        assertEquals("0.0.1", snapshot.plugins.first { it.id == "set_note" }.manifest.version)
        val euterpe = snapshot.plugins.first { it.id == "euterpe" }
        assertEquals("1.0.0", euterpe.manifest.version)
        assertTrue(euterpe.readme.contains("**Version:** `1.0.0`"))
        assertTrue("media.read" in euterpe.manifest.permissions.actions)
        assertTrue("notes.read" in euterpe.manifest.permissions.actions)
        assertEquals(300, euterpe.manifest.backgroundSyncSeconds)
        assertEquals(0, snapshot.plugins.first { it.id == "set_note" }.manifest.backgroundSyncSeconds)
        assertEquals("plugins/euterpe/logo.svg", euterpe.manifest.logo)
        assertTrue("Euterpe logo SVG cached", euterpe.logo.contains("<svg"))
        assertTrue(euterpe.logo.contains("<path"))
        assertTrue(euterpe.logo.contains("#2f7d5a"))
        snapshot.plugins.filter { it.id != "euterpe" }.forEach { entry ->
            assertEquals("", entry.manifest.logo)
            assertEquals("", entry.logo)
        }
    }

    @Test
    fun parseSnapshotDropsUnsafeLogoPathsAndStripsUnsafeLogoMarkup() {
        val badPath = """
            {"schema":1,"updated":"2026-12-27","plugins":[
              {"id":"euterpe","manifest":{"id":"euterpe","module":"custom.euterpe","title":"Euterpe","version":"1.0.0","publisher":"Animesh Varma","source":"hub","hub_reviewed":true,"hash":"abc","logo":"plugins/../euterpe/logo.svg"},"readme":"x","logo":""}
            ]}
        """.trimIndent()
        assertEquals(0, HubSnapshotPolicy.parseSnapshot(badPath)!!.plugins.size)

        val badMarkup = """
            {"schema":1,"updated":"2026-12-27","plugins":[
              {"id":"euterpe","manifest":{"id":"euterpe","module":"custom.euterpe","title":"Euterpe","version":"1.0.0","publisher":"Animesh Varma","source":"hub","hub_reviewed":true,"hash":"abc","logo":"plugins/euterpe/logo.svg"},"readme":"x","logo":"<svg><script>alert(1)</script></svg>"}
            ]}
        """.trimIndent()
        val cleaned = HubSnapshotPolicy.parseSnapshot(badMarkup)!!.plugins.single()
        assertEquals("", cleaned.logo)
    }

    @Test
    fun parseSnapshotDropsEntriesWithInvalidPermissionScopesOrHosts() {
        val raw = """
            {"schema":1,"updated":"2026-12-27","plugins":[
              {"id":"wild","manifest":{"id":"wild","module":"custom.wild","title":"Wild","version":"0.0.1","publisher":"Publisher","source":"hub","hub_reviewed":true,"hash":"abc","permissions":{"actions":["profile.read"],"network_domains":["*.example.com"]}},"readme":"x","logo":""},
              {"id":"badscope","manifest":{"id":"badscope","module":"custom.badscope","title":"Bad","version":"0.0.1","publisher":"Publisher","source":"hub","hub_reviewed":true,"hash":"abc","permissions":{"actions":["notes.unknown"],"network_domains":[]}},"readme":"x","logo":""},
              {"id":"good","manifest":{"id":"good","module":"custom.good","title":"Good","version":"0.0.1","publisher":"Publisher","source":"hub","hub_reviewed":true,"hash":"abc","permissions":{"actions":["PROFILE.READ"],"network_domains":["API.Example.com"]}},"readme":"x","logo":""}
            ]}
        """.trimIndent()
        val snapshot = HubSnapshotPolicy.parseSnapshot(raw)
        assertNotNull(snapshot)
        assertEquals(listOf("good"), snapshot!!.plugins.map { it.id })
        assertEquals(listOf("profile.read"), snapshot.plugins.single().manifest.permissions.actions)
        assertEquals(listOf("api.example.com"), snapshot.plugins.single().manifest.permissions.networkDomains)
    }

    @Test
    fun hubSyncPathsRestrictToPluginFoldersAndRejectTraversal() {
        assertTrue(HubSnapshotPolicy.safeManifestPath("plugins/euterpe/manifest.json"))
        assertTrue(HubSnapshotPolicy.safeReadmePath("plugins/euterpe/README.md"))
        assertFalse(HubSnapshotPolicy.safeManifestPath("plugins/../secrets.json"))
        assertFalse(HubSnapshotPolicy.safeManifestPath("plugins/../manifest.json"))
        assertFalse(HubSnapshotPolicy.safeManifestPath("plugins/./manifest.json"))
        assertFalse(HubSnapshotPolicy.safeReadmePath("plugins/../README.md"))
        assertFalse(HubSnapshotPolicy.safeManifestPath("bundles/euterpe.py"))
        assertFalse(HubSnapshotPolicy.safeReadmePath("plugins/euterpe/euterpe.py"))
        assertFalse(HubSnapshotPolicy.safeManifestPath("/plugins/euterpe/manifest.json"))
    }

    @Test
    fun hubEntryValidationRequiresMatchingHashVersionAndReviewFlags() {
        val manifest = PluginManifest(
            id = "euterpe",
            module = "custom.euterpe",
            title = "Euterpe",
            version = "1.0.0",
            publisher = "Animesh Varma",
            source = "hub",
            hubReviewed = true,
            hash = "abc123"
        )
        val entry = HubIndexEntry(
            id = "euterpe",
            version = "1.0.0",
            manifest = "plugins/euterpe/manifest.json",
            readme = "plugins/euterpe/README.md",
            hash = "abc123"
        )
        assertTrue(HubSnapshotPolicy.isUsableEntry(entry, manifest))
        assertFalse(HubSnapshotPolicy.isUsableEntry(entry.copy(hash = "other"), manifest))
        assertFalse(HubSnapshotPolicy.isUsableEntry(entry, manifest.copy(source = "included")))
        assertFalse(HubSnapshotPolicy.isUsableEntry(entry, manifest.copy(hubReviewed = false)))
        assertFalse(HubSnapshotPolicy.isUsableEntry(entry, manifest.copy(version = "0.0.3")))
        assertFalse(HubSnapshotPolicy.isUsableEntry(entry, manifest.copy(module = "custom.other")))
        val withLogo = manifest.copy(logo = "plugins/euterpe/logo.svg")
        assertTrue(HubSnapshotPolicy.isUsableEntry(entry, withLogo))
        assertFalse(HubSnapshotPolicy.isUsableEntry(entry, withLogo.copy(logo = "plugins/other/logo.svg")))
    }
}
