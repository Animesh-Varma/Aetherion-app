package dev.animeshvarma.aetherion.plugins

import android.content.Context
import dev.animeshvarma.aetherion.network.ExternalTextClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File

@Serializable
data class HubPluginEntry(
    val id: String = "",
    val manifest: PluginManifest = PluginManifest(),
    val readme: String = ""
)

@Serializable
data class HubSnapshot(
    val schema: Int = 1,
    val updated: String = "",
    val plugins: List<HubPluginEntry> = emptyList()
)

@Serializable
internal data class HubIndexEntry(
    val id: String = "",
    val version: String = "",
    val manifest: String = "",
    val readme: String = "",
    val hash: String = ""
)

@Serializable
internal data class HubIndex(
    val schema: Int = 1,
    val updated: String = "",
    val plugins: List<HubIndexEntry> = emptyList()
)

sealed interface HubSyncOutcome {
    data class Success(val snapshot: HubSnapshot) : HubSyncOutcome
    data class Failure(val message: String) : HubSyncOutcome
}

sealed interface HubBundleOutcome {
    data class Success(val bytes: ByteArray, val hash: String) : HubBundleOutcome
    data class Failure(val message: String) : HubBundleOutcome
}

interface HubTextFetcher {
    suspend fun get(url: String): String?
}

class RawGithubTextFetcher(private val client: ExternalTextClient) : HubTextFetcher {
    override suspend fun get(url: String): String? {
        val result = client.getText(url)
        return if (result.ok) result.text else null
    }
}

/** Source for Hub metadata (manifest+README cache; never downloads .py bundles). */
interface PluginHubRepository : HubPluginRegistry {
    fun localSnapshot(): HubSnapshot
    fun isFromCache(): Boolean
    suspend fun sync(): HubSyncOutcome

    /** Explicit on-demand bundle fetch only; metadata [sync] never downloads `.py` code. */
    suspend fun fetchBundle(manifest: PluginManifest): HubBundleOutcome
}

/** Resolves authoritative Hub manifests for plugin bundles from the local/cache snapshot. */
interface HubPluginRegistry {
    suspend fun resolve(module: String, bundleHash: String): PluginManifest?
}

object HubSnapshotPolicy {
    private const val MANIFEST_PATH_PATTERN = "^plugins/[A-Za-z0-9_-]+/manifest\\.json$"
    private const val README_PATH_PATTERN = "^plugins/[A-Za-z0-9_-]+/README\\.md$"

    fun safeManifestPath(path: String): Boolean = Regex(MANIFEST_PATH_PATTERN).matches(path)
    fun safeReadmePath(path: String): Boolean = Regex(README_PATH_PATTERN).matches(path)
    fun safePluginFolder(id: String): Boolean = Regex("^[A-Za-z0-9_-]+$").matches(id)

    /** Explicit bundle validation; only called from the on-demand install path, never sync(). */
    fun validateManifest(manifest: PluginManifest): String? {
        if (!PluginManifestRepository.validManifest(manifest) ||
            manifest.source != "hub" ||
            !manifest.hubReviewed ||
            manifest.module != "custom.${manifest.id}"
        ) {
            return "This Hub entry cannot be installed as a separate plugin."
        }
        if (bundlePath(manifest.id) == null) return "Hub plugin path is not allowed."
        return null
    }

    fun validateBundle(manifest: PluginManifest, bytes: ByteArray): String? {
        validateManifest(manifest)?.let { return it }
        if (bytes.isEmpty() || bytes.size > PluginFiles.MAX_PLUGIN_BYTES) {
            return "Hub plugin bundle was empty or too large."
        }
        val hash = sha256(bytes)
        if (!hash.equals(manifest.hash, ignoreCase = true)) {
            return "Downloaded plugin did not match its Hub manifest hash."
        }
        return null
    }

    fun bundlePath(id: String): String? =
        if (safePluginFolder(id)) "plugins/$id/$id.py" else null

    fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    internal fun isUsableEntry(entry: HubIndexEntry, manifest: PluginManifest): Boolean =
        manifest.id == entry.id &&
            manifest.version == entry.version &&
            manifest.source == "hub" &&
            manifest.hubReviewed &&
            manifest.module == "custom.${manifest.id}" &&
            manifest.hash.equals(entry.hash, ignoreCase = true) &&
            PluginManifestRepository.validManifest(manifest)

    fun parseSnapshot(raw: String): HubSnapshot? =
        runCatching { PluginJson.json.decodeFromString(HubSnapshot.serializer(), raw) }
            .getOrNull()
            ?.takeIf { it.schema == 1 }

    internal fun parseIndex(raw: String): HubIndex? =
        runCatching { PluginJson.json.decodeFromString(HubIndex.serializer(), raw) }
            .getOrNull()
            ?.takeIf { it.schema == 1 }

    internal fun indexEntries(raw: String): List<Triple<String, List<String>, String>>? {
        val index = parseIndex(raw) ?: return null
        return index.plugins.map { entry ->
            Triple(entry.id, listOf(entry.manifest, entry.readme), entry.hash)
        }
    }
}

/**
 * Local-first Hub repository:
 * - metadata snapshot in APK assets shows Hub plugins without any download;
 * - synced metadata cache (manifest + README only, never .py bundles) is loaded next launch;
 * - sync() fetches plugins/index.json and per-plugin manifest/README from the public Hub.
 */
class CachedPluginHubRepository(
    private val context: Context,
    private val fetcher: HubTextFetcher
) : PluginHubRepository {
    private val lock = Any()
    private var snapshot: HubSnapshot = loadLocal()
    @Volatile private var fromCache: Boolean = readCache() != null

    override fun localSnapshot(): HubSnapshot = synchronized(lock) { snapshot }

    override fun isFromCache(): Boolean = fromCache

    private fun loadBundled(): HubSnapshot {
        return runCatching {
            val raw = context.assets.open(SNAPSHOT_ASSET).bufferedReader().use { it.readText() }
            HubSnapshotPolicy.parseSnapshot(raw) ?: HubSnapshot()
        }.getOrDefault(HubSnapshot())
    }

    private fun readCache(): HubSnapshot? = runCatching {
        val file = cacheFile()
        if (!file.isFile) return null
        HubSnapshotPolicy.parseSnapshot(file.readText())
    }.getOrNull()?.takeIf { snapshot ->
        // Ignore stale caches from earlier builds where the three plugins were bundled.
        snapshot.plugins.isNotEmpty() && snapshot.plugins.all { entry ->
            entry.manifest.source == "hub" &&
                entry.manifest.hubReviewed &&
                entry.manifest.module.startsWith(PluginFiles.CUSTOM_PREFIX)
        }
    }

    private fun loadLocal(): HubSnapshot = readCache() ?: loadBundled()

    private fun cacheFile(): File = File(context.filesDir, CACHE_FILE)

    override suspend fun sync(): HubSyncOutcome {
        val indexText = fetcher.get(BASE_URL + "plugins/index.json")
            ?: return HubSyncOutcome.Failure("Could not reach the Plugin Hub.")
        val index = HubSnapshotPolicy.parseIndex(indexText)
            ?: return HubSyncOutcome.Failure("Plugin Hub index was not valid.")
        val entries = mutableListOf<HubPluginEntry>()
        val seenIds = mutableSetOf<String>()
        for (item in index.plugins) {
            if (!seenIds.add(item.id)) continue
            if (!HubSnapshotPolicy.safeManifestPath(item.manifest)) continue
            if (item.readme.isNotBlank() && !HubSnapshotPolicy.safeReadmePath(item.readme)) continue
            val manifestText = fetcher.get(BASE_URL + item.manifest) ?: continue
            val manifest = runCatching {
                PluginJson.json.decodeFromString(PluginManifest.serializer(), manifestText)
            }.getOrNull() ?: continue
            if (!HubSnapshotPolicy.isUsableEntry(item, manifest)) continue
            val readme = if (item.readme.isNotBlank()) {
                fetcher.get(BASE_URL + item.readme).orEmpty()
            } else {
                ""
            }
            entries += HubPluginEntry(id = item.id, manifest = manifest, readme = readme)
        }
        if (entries.isEmpty()) {
            return HubSyncOutcome.Failure("Plugin Hub returned no usable plugins.")
        }
        val next = HubSnapshot(schema = 1, updated = index.updated, plugins = entries)
        runCatching {
            val file = cacheFile()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(PluginJson.json.encodeToString(next))
            if (!temp.renameTo(file)) {
                file.writeText(PluginJson.json.encodeToString(next))
                temp.delete()
            }
        }
        synchronized(lock) {
            snapshot = next
            fromCache = true
        }
        return HubSyncOutcome.Success(next)
    }


    override suspend fun fetchBundle(manifest: PluginManifest): HubBundleOutcome {
        HubSnapshotPolicy.validateManifest(manifest)?.let { error ->
            return HubBundleOutcome.Failure(error)
        }
        val path = HubSnapshotPolicy.bundlePath(manifest.id)
            ?: return HubBundleOutcome.Failure("Hub plugin path is not allowed.")
        val text = fetcher.get(BASE_URL + path)
            ?: return HubBundleOutcome.Failure("Could not download the plugin bundle from the Hub.")
        val bytes = text.toByteArray(Charsets.UTF_8)
        val error = HubSnapshotPolicy.validateBundle(manifest, bytes)
            ?: return HubBundleOutcome.Success(bytes, HubSnapshotPolicy.sha256(bytes))
        return HubBundleOutcome.Failure(error)
    }

    override suspend fun resolve(module: String, bundleHash: String): PluginManifest? {
        val current = localSnapshot()
        return current.plugins.map { it.manifest }.firstOrNull { manifest ->
            manifest.module == module &&
                manifest.hubReviewed &&
                manifest.source == "hub" &&
                manifest.hash.equals(bundleHash, ignoreCase = true) &&
                PluginManifestRepository.validManifest(manifest)
        }
    }

    companion object {
        const val SNAPSHOT_ASSET = "hub_snapshot.json"
        const val CACHE_FILE = "hub_cache.json"
        const val BASE_URL = "https://raw.githubusercontent.com/Animesh-Varma/Aetherion-hub/master/"
    }
}
