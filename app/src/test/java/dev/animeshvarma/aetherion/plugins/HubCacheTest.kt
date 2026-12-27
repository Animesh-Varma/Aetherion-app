package dev.animeshvarma.aetherion.plugins

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubCacheTest {

    private val bundledRaw: String
        get() = File("src/main/assets/hub_snapshot.json").readText()

    private fun digest(raw: String): String =
        HubSnapshotPolicy.sha256(raw.toByteArray(Charsets.UTF_8))

    private fun manifest(
        id: String = "hub_tool",
        hash: String = "a".repeat(64),
        version: String = "0.0.1",
        source: String = "hub",
        reviewed: Boolean = true
    ) = PluginManifest(
        id = id,
        module = "custom.$id",
        title = "Hub Tool",
        version = version,
        publisher = "Animesh Varma",
        source = source,
        hubReviewed = reviewed,
        hash = hash
    )

    private fun entry(
        id: String = "hub_tool",
        hash: String = "a".repeat(64),
        version: String = "0.0.1"
    ) = HubPluginEntry(
        id = id,
        manifest = manifest(id = id, hash = hash, version = version),
        readme = "# Hub Tool\n\nTest README",
        logo = ""
    )

    private fun snapshot(vararg entries: HubPluginEntry) = HubSnapshot(
        schema = 1,
        updated = "2026-12-27",
        plugins = entries.toList()
    )

    private class FakeFetcher(
        private val pages: Map<String, String>
    ) : HubTextFetcher {
        var calls = 0
        override suspend fun get(url: String): String? {
            calls++
            return pages[url]
        }
    }

    private fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("aetherion-hub-cache").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun oldRawCacheWithoutMarkerIsDiscardedForBundledSnapshot() {
        withTempDir { dir ->
            val cacheFile = File(dir, "hub_cache.json")
            val stale = snapshot(
                entry("profile_viewer", hash = "1".repeat(64)),
                entry("set_note", hash = "2".repeat(64)),
                entry("euterpe", hash = "3".repeat(64))
            )
            cacheFile.writeText(PluginJson.json.encodeToString(HubSnapshot.serializer(), stale))

            val fetched = FakeFetcher(emptyMap())
            val repo = CachedPluginHubRepository(bundledRaw, cacheFile, fetched)

            assertFalse("old cache without marker must not be used", repo.isFromCache())
            val bundled = HubSnapshotPolicy.parseSnapshot(bundledRaw)!!
            assertEquals(bundled, repo.localSnapshot())
            assertTrue("stale cache file is deleted", !cacheFile.exists())
            assertEquals(0, fetched.calls)
        }
    }

    @Test
    fun cacheWithMismatchedBundledDigestIsIgnoredAndDeleted() {
        withTempDir { dir ->
            val cacheFile = File(dir, "hub_cache.json")
            cacheFile.writeText(HubCachePolicy.encode(snapshot(entry()), "0".repeat(64)))

            val repo = CachedPluginHubRepository(bundledRaw, cacheFile, FakeFetcher(emptyMap()))

            assertFalse(repo.isFromCache())
            assertEquals(HubSnapshotPolicy.parseSnapshot(bundledRaw), repo.localSnapshot())
            assertTrue(!cacheFile.exists())
        }
    }

    @Test
    fun freshCacheWithCurrentDigestIsReusedOnNextLaunch() {
        withTempDir { dir ->
            val cacheFile = File(dir, "hub_cache.json")
            val cached = snapshot(
                entry("hub_tool", hash = "b".repeat(64), version = "0.0.2")
            )
            cacheFile.writeText(HubCachePolicy.encode(cached, digest(bundledRaw)))

            val fetched = FakeFetcher(emptyMap())
            val repo = CachedPluginHubRepository(bundledRaw, cacheFile, fetched)

            assertTrue(repo.isFromCache())
            assertEquals("hub_tool", repo.localSnapshot().plugins.single().id)
            assertEquals("0.0.2", repo.localSnapshot().plugins.single().manifest.version)
            assertEquals(0, fetched.calls)
            assertTrue(cacheFile.exists())
        }
    }

    @Test
    fun cacheAfterSyncPersistsCurrentBundleDigestAndIsReused() = withTempDir { dir ->
        val cacheFile = File(dir, "hub_cache.json")
        val manifestJson = PluginJson.json.encodeToString(
            PluginManifest.serializer(),
            manifest("hub_tool", hash = "b".repeat(64), version = "0.0.2")
        )
        val index = HubIndex(
            schema = 1,
            updated = "2026-12-27",
            plugins = listOf(
                HubIndexEntry(
                    id = "hub_tool",
                    version = "0.0.2",
                    manifest = "plugins/hub_tool/manifest.json",
                    readme = "plugins/hub_tool/README.md",
                    hash = "b".repeat(64)
                )
            )
        )
        val base = CachedPluginHubRepository.BASE_URL
        val pages = mapOf(
            base + "plugins/index.json" to PluginJson.json.encodeToString(HubIndex.serializer(), index),
            base + "plugins/hub_tool/manifest.json" to manifestJson,
            base + "plugins/hub_tool/README.md" to "# Hub Tool\n\nSynced README"
        )
        val fetcher = FakeFetcher(pages)
        val repo = CachedPluginHubRepository(bundledRaw, cacheFile, fetcher)
        assertFalse(repo.isFromCache())

        val outcome = runBlocking { repo.sync() }
        assertTrue(outcome is HubSyncOutcome.Success)
        assertTrue(repo.isFromCache())
        assertTrue(cacheFile.exists())

        val raw = cacheFile.readText()
        assertTrue("cache envelope stores bundled digest", raw.contains(digest(bundledRaw)))
        val decoded = HubCachePolicy.decode(raw, digest(bundledRaw))
        assertNotNull(decoded)
        assertEquals("hub_tool", decoded!!.plugins.single().id)
        assertEquals("0.0.2", decoded.plugins.single().manifest.version)
        assertEquals("# Hub Tool\n\nSynced README", decoded.plugins.single().readme)

        val nextLaunchFetcher = FakeFetcher(emptyMap())
        val nextLaunch = CachedPluginHubRepository(bundledRaw, cacheFile, nextLaunchFetcher)
        assertTrue(nextLaunch.isFromCache())
        assertEquals("hub_tool", nextLaunch.localSnapshot().plugins.single().id)
        assertEquals(0, nextLaunchFetcher.calls)
    }

    @Test
    fun corruptWrongSchemaAndInvalidEntriesFallBackToBundled() {
        val digest = digest(bundledRaw)
        val invalidSnapshots = listOf(
            snapshot(entry("hub_tool", hash = "not-a-sha256")),
            snapshot(entry("hub_tool").copy(manifest = manifest(source = "included"))),
            snapshot(entry("hub_tool").copy(manifest = manifest(reviewed = false))),
            snapshot(entry("hub_tool").copy(manifest = manifest(id = "other"))),
            snapshot(entry("hub_tool").copy(manifest = manifest().copy(module = "custom.other"))),
            snapshot(
                entry("hub_tool"),
                entry("hub_tool", hash = "c".repeat(64))
            ),
            HubSnapshot(schema = 1, updated = "2026-12-27", plugins = emptyList())
        )
        for (bad in invalidSnapshots) {
            val raw = HubCachePolicy.encode(bad, digest)
            assertNull("invalid cached snapshot must be rejected", HubCachePolicy.decode(raw, digest))
            withTempDir { dir ->
                val cacheFile = File(dir, "hub_cache.json")
                cacheFile.writeText(raw)
                val repo = CachedPluginHubRepository(bundledRaw, cacheFile, FakeFetcher(emptyMap()))
                assertFalse(repo.isFromCache())
                assertEquals(HubSnapshotPolicy.parseSnapshot(bundledRaw), repo.localSnapshot())
                assertTrue(!cacheFile.exists())
            }
        }
        val wrongSchema = HubCachePolicy.encode(
            HubSnapshot(schema = 2, updated = "2026-12-27", plugins = listOf(entry())),
            digest
        )
        assertNull(HubCachePolicy.decode(wrongSchema, digest))
        assertNull(HubCachePolicy.decode("{not json", digest))
        assertNull(HubCachePolicy.decode(HubCachePolicy.encode(snapshot(entry()), digest), ""))
    }

    @Test
    fun bundleHashMismatchGuidesUserToSyncAndMatchingBundleSucceeds() = withTempDir { dir ->
        val base = CachedPluginHubRepository.BASE_URL
        val downloaded = "plugin source bytes"
        val fetcher = FakeFetcher(mapOf(base + "plugins/hub_tool/hub_tool.py" to downloaded))
        val repo = CachedPluginHubRepository(bundledRaw, File(dir, "hub_cache.json"), fetcher)
        val staleManifest = manifest("hub_tool", hash = "d".repeat(64))

        val mismatch = runBlocking { repo.fetchBundle(staleManifest) }
        assertTrue(mismatch is HubBundleOutcome.Failure)
        val message = (mismatch as HubBundleOutcome.Failure).message
        assertTrue(message.contains("hash"))
        assertTrue(message.contains("Sync the Hub"))

        val goodManifest = staleManifest.copy(
            hash = HubSnapshotPolicy.sha256(downloaded.toByteArray(Charsets.UTF_8))
        )
        val success = runBlocking { repo.fetchBundle(goodManifest) }
        assertTrue(success is HubBundleOutcome.Success)
        assertEquals(downloaded, String((success as HubBundleOutcome.Success).bytes))
    }
}
