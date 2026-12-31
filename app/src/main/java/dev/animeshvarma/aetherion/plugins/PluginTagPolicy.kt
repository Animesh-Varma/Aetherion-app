package dev.animeshvarma.aetherion.plugins

/**
 * Deterministic scope chips shared by the Hub/storefront presentation and the app UI.
 * Each category maps to one colour role so plugins never get random per-plugin colours.
 */
enum class PluginTagCategory {
    ACTION,
    NETWORK,
    BACKGROUND,
    STORAGE,
    WARNING,
    MUTED
}

data class PluginTag(
    val category: PluginTagCategory,
    val label: String,
    val detail: String = ""
)

object PluginTagPolicy {
    private val ACTION_LABELS = mapOf(
        "notes.read" to "Read notes",
        "notes.create" to "Write note",
        "notes.delete" to "Delete note",
        "profile.read" to "View profiles",
        "media.read" to "See now playing"
    )

    fun actionLabel(action: String): String =
        ACTION_LABELS[action.lowercase()] ?: action

    fun tags(
        permissions: PluginPermissions,
        backgroundSyncSeconds: Int = 0
    ): List<PluginTag> {
        val chips = mutableListOf<PluginTag>()
        for (action in permissions.actions) {
            val label = actionLabel(action)
            chips += PluginTag(
                category = PluginTagCategory.ACTION,
                label = label,
                detail = action
            )
        }
        for (domain in permissions.networkDomains) {
            chips += PluginTag(
                category = PluginTagCategory.NETWORK,
                label = domain,
                detail = "Allowed HTTPS host"
            )
        }
        if (permissions.backgroundWork) {
            val label = if (backgroundSyncSeconds > 0) {
                "Background · base ${backgroundSyncSeconds}s"
            } else {
                "Background"
            }
            chips += PluginTag(
                category = PluginTagCategory.BACKGROUND,
                label = label,
                detail = "Background work allowed"
            )
        } else {
            chips += PluginTag(
                category = PluginTagCategory.MUTED,
                label = "Foreground only",
                detail = "Cannot run or act while Aetherion is in the background"
            )
        }
        if (permissions.storage) {
            chips += PluginTag(
                category = PluginTagCategory.STORAGE,
                label = "Local settings",
                detail = "May persist settings and plugin memory on this device"
            )
        }
        if (permissions.secrets.isNotEmpty()) {
            chips += PluginTag(
                category = PluginTagCategory.WARNING,
                label = "Secrets: ${permissions.secrets.joinToString(", ")}",
                detail = "Stored encrypted via Android Keystore"
            )
        }
        if (permissions.noStep) {
            chips += PluginTag(
                category = PluginTagCategory.MUTED,
                label = "Skips host preparation",
                detail = "no_step: host automatic read-only preparation skipped"
            )
        }
        return chips
    }
}

/** Consistent user-facing source and review wording for app cards/details. */
object PluginReviewPolicy {
    const val TAG_LABEL = "Reviewed"
    const val DESCRIPTION =
        "Looked over for safety before listing; not a guarantee — check permissions and do your own diligence"

    fun sourceLabel(hubReviewed: Boolean, included: Boolean): String = when {
        hubReviewed -> "Source: Aetherion Hub"
        included -> "Source: Included app plugin"
        else -> "Source: Local file"
    }
}
