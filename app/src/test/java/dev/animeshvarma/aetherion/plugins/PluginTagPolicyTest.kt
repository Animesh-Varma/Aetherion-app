package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginTagPolicyTest {

    @Test
    fun scopeTagsUseStableLabelsAndCategories() {
        val tags = PluginTagPolicy.tags(
            permissions = PluginPermissions(
                actions = listOf("media.read", "notes.create"),
                networkDomains = listOf("lfm.xiffy.nl"),
                storage = true,
                secrets = listOf("api_key"),
                backgroundWork = true,
                noStep = true
            ),
            backgroundSyncSeconds = 300
        )
        assertEquals(
            listOf(
                PluginTagCategory.ACTION,
                PluginTagCategory.ACTION,
                PluginTagCategory.NETWORK,
                PluginTagCategory.BACKGROUND,
                PluginTagCategory.STORAGE,
                PluginTagCategory.WARNING,
                PluginTagCategory.MUTED
            ),
            tags.map { it.category }
        )
        assertEquals(
            listOf("See now playing", "Write note", "lfm.xiffy.nl", "Background · base 300s", "Local settings", "Secrets: api_key", "Skips host preparation"),
            tags.map { it.label }
        )
    }

    @Test
    fun foregroundAndScopeLessPluginsGetMutedTags() {
        val foreground = PluginTagPolicy.tags(
            permissions = PluginPermissions(actions = listOf("profile.read"))
        )
        assertEquals(PluginTagCategory.MUTED, foreground.last().category)
        assertEquals("Foreground only", foreground.last().label)

        val empty = PluginTagPolicy.tags(PluginPermissions())
        assertEquals(1, empty.size)
        assertEquals("Foreground only", empty.single().label)
        assertEquals(PluginTagCategory.MUTED, empty.single().category)
    }


    @Test
    fun reviewedLabelIsSeparateFromSourceAndVersionWording() {
        assertEquals("Reviewed", PluginReviewPolicy.TAG_LABEL)
        assertEquals("Source: Aetherion Hub", PluginReviewPolicy.sourceLabel(hubReviewed = true, included = false))
        assertEquals("Source: Included app plugin", PluginReviewPolicy.sourceLabel(hubReviewed = false, included = true))
        assertEquals("Source: Local file", PluginReviewPolicy.sourceLabel(hubReviewed = false, included = false))
        assertTrue(PluginReviewPolicy.DESCRIPTION.contains("Looked over for safety before listing"))
        assertTrue(PluginReviewPolicy.DESCRIPTION.contains("not a guarantee"))
        assertTrue(PluginReviewPolicy.DESCRIPTION.contains("your own diligence"))
        assertTrue(!PluginReviewPolicy.DESCRIPTION.contains("security audit"))
        assertTrue(!PluginReviewPolicy.DESCRIPTION.contains("Reviewed in Hub"))
    }
}
