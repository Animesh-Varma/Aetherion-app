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
    val readme: String = "",
    val logo: String = ""
)

@Serializable
data class HubSnapshot(
    val schema: Int = 1,
    val updated: String = "",
    val plugins: List<HubPluginEntry> = emptyList()
)

/** Versioned wrapper tying the metadata cache to the bundled snapshot it was built against. */
@Serializable
internal data class HubCacheEnvelope(
    val cacheVersion: Int,
    val bundledSnapshotSha256: String,
    val snapshot: HubSnapshot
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

    /** Optional sanitized SVG snapshot for the matching Hub entry (empty = monogram fallback). */
    suspend fun resolveLogo(module: String, bundleHash: String): String = ""

    /** Latest Hub entry for a module regardless of installed bundle hash (update checks). */
    suspend fun resolveLatest(module: String): HubPluginEntry? = null
}

object HubSnapshotPolicy {
    private const val MANIFEST_PATH_PATTERN = "^plugins/[A-Za-z0-9_-]+/manifest\\.json$"
    private const val README_PATH_PATTERN = "^plugins/[A-Za-z0-9_-]+/README\\.md$"
    private const val LOGO_PATH_PATTERN = "^plugins/([A-Za-z0-9_-]+)/logo\\.svg$"
    private const val MAX_LOGO_BYTES = 64_000

    fun safeManifestPath(path: String): Boolean = Regex(MANIFEST_PATH_PATTERN).matches(path)
    fun safeReadmePath(path: String): Boolean = Regex(README_PATH_PATTERN).matches(path)
    fun safePluginFolder(id: String): Boolean = Regex("^[A-Za-z0-9_-]+$").matches(id)

    fun safeLogoPath(pluginId: String, path: String): Boolean {
        val match = Regex(LOGO_PATH_PATTERN).matchEntire(path) ?: return false
        return match.groupValues[1] == pluginId
    }

    /** Only tiny static SVG documents using the app's tiny renderer subset are cached. */
    fun sanitizeLogoSvg(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > MAX_LOGO_BYTES) return null
        if (!text.startsWith("<svg")) return null
        if (!text.endsWith("</svg>")) return null
        val lower = text.lowercase()
        val forbidden = listOf(
            "<script", "<style", "<foreignobject", "<image", "<use", "<iframe",
            "<!doctype", "<!entity", "href=", "onload=", "onerror=", "javascript:",
            "data:", "<animate", "<set", "<audio", "<video"
        )
        if (forbidden.any { it in lower }) return null
        if (Regex("<[^>]{2048,}>").containsMatchIn(text)) return null
        return text
    }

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
            return "Downloaded plugin did not match its Hub manifest hash. Sync the Hub and try again."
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
            (manifest.logo.isBlank() || safeLogoPath(manifest.id, manifest.logo)) &&
            PluginManifestRepository.validManifest(manifest)

    fun parseSnapshot(raw: String): HubSnapshot? {
        val snapshot = runCatching {
            PluginJson.json.decodeFromString(HubSnapshot.serializer(), raw)
        }.getOrNull() ?: return null
        return sanitizeSnapshot(snapshot)
    }

    internal fun sanitizeSnapshot(snapshot: HubSnapshot): HubSnapshot? {
        if (snapshot.schema != 1) return null
        val entries = snapshot.plugins.mapNotNull { entry ->
            val normalizedPermissions = entry.manifest.permissions.normalizedOrNull()
                ?: return@mapNotNull null
            if (entry.manifest.logo.isNotBlank() &&
                !safeLogoPath(entry.id, entry.manifest.logo)
            ) {
                return@mapNotNull null
            }
            val logo = if (entry.manifest.logo.isBlank()) {
                ""
            } else {
                sanitizeLogoSvg(entry.logo).orEmpty()
            }
            entry.copy(
                manifest = entry.manifest.copy(permissions = normalizedPermissions),
                logo = logo
            )
        }
        return snapshot.copy(plugins = entries)
    }

    /** Reject cached snapshots with invalid, duplicate or non-Hub entries. */
    internal fun isSafeCachedSnapshot(snapshot: HubSnapshot): Boolean {
        if (snapshot.schema != 1 || snapshot.plugins.isEmpty()) return false
        val seen = mutableSetOf<String>()
        val hashPattern = Regex("^[0-9a-fA-F]{64}$")
        return snapshot.plugins.all { entry ->
            val manifest = entry.manifest
            if (!safePluginFolder(entry.id) || !seen.add(entry.id)) return@all false
            if (!manifest.hash.matches(hashPattern)) return@all false
            val index = HubIndexEntry(
                id = entry.id,
                version = manifest.version,
                manifest = "",
                readme = "",
                hash = manifest.hash
            )
            isUsableEntry(index, manifest) && manifest.id == entry.id
        }
    }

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

/** Versioned cache policy: old/unmarked caches fall back to the bundled snapshot. */
internal object HubCachePolicy {
    const val CACHE_VERSION = 2

    fun encode(snapshot: HubSnapshot, bundledDigest: String): String =
        PluginJson.json.encodeToString(
            HubCacheEnvelope(
                cacheVersion = CACHE_VERSION,
                bundledSnapshotSha256 = bundledDigest,
                snapshot = snapshot
            )
        )

    fun decode(raw: String, bundledDigest: String): HubSnapshot? {
        if (bundledDigest.isBlank()) return null
        val envelope = runCatching {
            PluginJson.json.decodeFromString(HubCacheEnvelope.serializer(), raw)
        }.getOrNull() ?: return null
        if (envelope.cacheVersion != CACHE_VERSION) return null
        if (!envelope.bundledSnapshotSha256.equals(bundledDigest, ignoreCase = true)) return null
        val cleaned = HubSnapshotPolicy.sanitizeSnapshot(envelope.snapshot) ?: return null
        if (cleaned.plugins.size != envelope.snapshot.plugins.size) return null
        if (!HubSnapshotPolicy.isSafeCachedSnapshot(cleaned)) return null
        return cleaned
    }
}

/**
 * Local-first Hub repository:
 * - metadata snapshot in APK assets shows Hub plugins without any download;
 * - synced metadata cache (manifest + README only, never .py bundles) is loaded next launch;
 * - sync() fetches plugins/index.json and per-plugin manifest/README from the public Hub.
 */
class CachedPluginHubRepository internal constructor(
    private val bundledRaw: String?,
    private val cacheFile: File,
    private val fetcher: HubTextFetcher
) : PluginHubRepository {
    constructor(context: Context, fetcher: HubTextFetcher) : this(
        bundledRaw = loadBundledRaw(context),
        cacheFile = File(context.applicationContext.filesDir, CACHE_FILE),
        fetcher = fetcher
    )

    private val lock = Any()
    private val bundledSnapshot: HubSnapshot =
        bundledRaw?.let { HubSnapshotPolicy.parseSnapshot(it) } ?: HubSnapshot()
    private val bundledDigest: String =
        bundledRaw?.let { HubSnapshotPolicy.sha256(it.toByteArray(Charsets.UTF_8)) }.orEmpty()
    private var snapshot: HubSnapshot
    @Volatile private var fromCache: Boolean

    init {
        val cached = readCache()
        snapshot = cached ?: bundledSnapshot
        fromCache = cached != null
    }

    override fun localSnapshot(): HubSnapshot = synchronized(lock) { snapshot }

    override fun isFromCache(): Boolean = fromCache

    private fun readCache(): HubSnapshot? {
        if (!cacheFile.isFile) return null
        val raw = runCatching { cacheFile.readText() }.getOrNull()
        val parsed = raw?.let { HubCachePolicy.decode(it, bundledDigest) }
        if (parsed == null) {
            // Drop caches from older builds or with invalid/stale entries; never delete data
            // silently without falling back to the bundled snapshot.
            runCatching { cacheFile.delete() }
            return null
        }
        return parsed
    }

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
            val decodedManifest = runCatching {
                PluginJson.json.decodeFromString(PluginManifest.serializer(), manifestText)
            }.getOrNull() ?: continue
            val normalizedPermissions = decodedManifest.permissions.normalizedOrNull() ?: continue
            val manifest = decodedManifest.copy(permissions = normalizedPermissions)
            if (!HubSnapshotPolicy.isUsableEntry(item, manifest)) continue
            if (manifest.logo.isNotBlank() &&
                !HubSnapshotPolicy.safeLogoPath(item.id, manifest.logo)
            ) {
                continue
            }
            val readme = if (item.readme.isNotBlank()) {
                fetcher.get(BASE_URL + item.readme).orEmpty()
            } else {
                ""
            }
            val logo = if (manifest.logo.isNotBlank()) {
                HubSnapshotPolicy.sanitizeLogoSvg(fetcher.get(BASE_URL + manifest.logo)).orEmpty()
            } else {
                ""
            }
            entries += HubPluginEntry(
                id = item.id,
                manifest = manifest,
                readme = readme,
                logo = logo
            )
        }
        if (entries.isEmpty()) {
            return HubSyncOutcome.Failure("Plugin Hub returned no usable plugins.")
        }
        val next = HubSnapshot(schema = 1, updated = index.updated, plugins = entries)
        runCatching {
            cacheFile.parentFile?.mkdirs()
            val payload = HubCachePolicy.encode(next, bundledDigest)
            val parent = cacheFile.parentFile
            if (parent != null) {
                val temp = File(parent, "${cacheFile.name}.tmp")
                temp.writeText(payload)
                if (!temp.renameTo(cacheFile)) {
                    cacheFile.writeText(payload)
                    temp.delete()
                }
            } else {
                cacheFile.writeText(payload)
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

    override suspend fun resolve(module: String, bundleHash: String): PluginManifest? =
        matchingEntry(module, bundleHash)?.manifest

    override suspend fun resolveLogo(module: String, bundleHash: String): String {
        val entry = matchingEntry(module, bundleHash) ?: return ""
        return HubSnapshotPolicy.sanitizeLogoSvg(entry.logo).orEmpty()
    }

    override suspend fun resolveLatest(module: String): HubPluginEntry? =
        localSnapshot().plugins.firstOrNull { entry ->
            val manifest = entry.manifest
            manifest.module == module &&
                manifest.hubReviewed &&
                manifest.source == "hub" &&
                PluginManifestRepository.validManifest(manifest)
        }

    private fun matchingEntry(module: String, bundleHash: String): HubPluginEntry? =
        localSnapshot().plugins.firstOrNull { entry ->
            val manifest = entry.manifest
            manifest.module == module &&
                manifest.hubReviewed &&
                manifest.source == "hub" &&
                manifest.hash.equals(bundleHash, ignoreCase = true) &&
                PluginManifestRepository.validManifest(manifest)
        }

    companion object {
        const val SNAPSHOT_ASSET = "hub_snapshot.json"
        const val CACHE_FILE = "hub_cache.json"
        const val BASE_URL = "https://raw.githubusercontent.com/Animesh-Varma/Aetherion-hub/master/"

        private fun loadBundledRaw(context: Context): String? = runCatching {
            context.applicationContext.assets.open(SNAPSHOT_ASSET)
                .bufferedReader().use { it.readText() }
        }.getOrNull()
    }
}
