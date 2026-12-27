package dev.animeshvarma.aetherion.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.animeshvarma.aetherion.plugins.PluginReviewPolicy
import dev.animeshvarma.aetherion.plugins.PluginTag
import dev.animeshvarma.aetherion.plugins.PluginTagCategory

data class PluginTagColors(val background: Color, val text: Color)

@Composable
fun pluginTagColors(category: PluginTagCategory): PluginTagColors {
    val dark = isSystemInDarkTheme()
    return when (category) {
        PluginTagCategory.ACTION ->
            if (dark) PluginTagColors(Color(0xFF1E2B22), Color(0xFF8FD694))
            else PluginTagColors(Color(0xFFE8F4EC), Color(0xFF17603A))
        PluginTagCategory.NETWORK ->
            if (dark) PluginTagColors(Color(0xFF152A44), Color(0xFFA9CCFF))
            else PluginTagColors(Color(0xFFE6F0FF), Color(0xFF1B4B86))
        PluginTagCategory.BACKGROUND ->
            if (dark) PluginTagColors(Color(0xFF2A1D40), Color(0xFFD3BCFF))
            else PluginTagColors(Color(0xFFF0E8FF), Color(0xFF55318C))
        PluginTagCategory.STORAGE ->
            if (dark) PluginTagColors(Color(0xFF202020), Color(0xFFA6A6A6))
            else PluginTagColors(Color(0xFFF1F1EE), Color(0xFF555555))
        PluginTagCategory.WARNING ->
            if (dark) PluginTagColors(Color(0xFF332711), Color(0xFFF0D48A))
            else PluginTagColors(Color(0xFFFFF5DF), Color(0xFF73510A))
        PluginTagCategory.MUTED ->
            if (dark) PluginTagColors(Color(0xFF202020), Color(0xFFA6A6A6))
            else PluginTagColors(Color(0xFFF1F1EE), Color(0xFF666666))
    }
}

@Composable
fun PluginTagChip(tag: PluginTag, modifier: Modifier = Modifier) {
    val colors = pluginTagColors(tag.category)
    val detail = if (tag.detail.isBlank()) tag.label else "${tag.label} — ${tag.detail}"
    Surface(
        modifier = modifier.semantics {
            contentDescription = "plugin-tag:${tag.category.name.lowercase()}:$detail"
        },
        shape = RoundedCornerShape(50),
        color = colors.background
    ) {
        Text(
            text = tag.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PluginTagChips(
    tags: List<PluginTag>,
    modifier: Modifier = Modifier,
    maxTags: Int? = null
) {
    if (tags.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val shown = if (maxTags != null) tags.take(maxTags) else tags
        shown.forEach { PluginTagChip(it) }
        if (maxTags != null && tags.size > maxTags) {
            PluginTagChip(
                PluginTag(
                    category = PluginTagCategory.MUTED,
                    label = "+${tags.size - maxTags} more"
                )
            )
        }
    }
}

/** Separate Reviewed tag (never merged into source/version strings). */
@Composable
fun ReviewedTag(
    modifier: Modifier = Modifier,
    description: String = "Reviewed — ${PluginReviewPolicy.DESCRIPTION}"
) {
    Surface(
        modifier = modifier.semantics { contentDescription = description },
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Text(
            text = PluginReviewPolicy.TAG_LABEL,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
