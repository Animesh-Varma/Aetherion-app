package dev.animeshvarma.aetherion.media

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class MusicAppOption(
    val packageName: String,
    val label: String,
    val observed: Boolean = false
)

/**
 * Lists installed music-capable apps plus packages observed providing media sessions.
 *
 * Uses only safe package visibility (manifest <queries> for MediaBrowserService / music
 * launcher intents) and catches package-manager failures; no QUERY_ALL_PACKAGES permission.
 */
@Singleton
class MusicAppCatalog @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val packageManager: PackageManager
        get() = context.packageManager

    fun availableApps(observedPackages: Set<String> = emptySet()): List<MusicAppOption> {
        val packages = linkedSetOf<String>()
        packages.addAll(queryMusicServices())
        packages.addAll(observedPackages)
        for (known in KNOWN_MUSIC_PACKAGES) {
            if (isInstalled(known)) packages.add(known)
        }
        val options = mutableListOf<MusicAppOption>()
        for (packageName in packages) {
            if (packageName.isBlank() || packageName == context.packageName) continue
            val label = appLabel(packageName)
            if (label == null && packageName !in observedPackages) continue
            options += MusicAppOption(
                packageName = packageName,
                label = label ?: packageName,
                observed = packageName in observedPackages
            )
        }
        return options.sortedWith(
            compareByDescending<MusicAppOption> { it.observed }.thenBy { it.label.lowercase() }
        )
    }

    private fun queryMusicServices(): Set<String> {
        val result = linkedSetOf<String>()
        val musicIntent = Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.APP_MUSIC")
        runCatching {
            packageManager.queryIntentActivities(musicIntent, 0).forEach { info ->
                info.activityInfo?.packageName?.let { result += it }
            }
        }
        return result
    }

    private fun isInstalled(packageName: String): Boolean = runCatching {
        packageManager.getApplicationInfo(packageName, 0)
        true
    }.getOrDefault(false)

    private fun appLabel(packageName: String): String? = runCatching {
        val info = packageManager.getApplicationInfo(packageName, 0)
        packageManager.getApplicationLabel(info).toString().trim().ifBlank { null }
    }.getOrNull()

    companion object {
        private val KNOWN_MUSIC_PACKAGES = listOf(
            "com.google.android.apps.youtube.music",
            "com.spotify.music",
            "com.apple.android.music",
            "com.soundcloud.android",
            "deezer.android.app",
            "com.aspiro.tidal",
            "com.amazon.mp3",
            "com.oplus.music",
            "com.coloros.music",
            "com.miui.player"
        )
    }
}
