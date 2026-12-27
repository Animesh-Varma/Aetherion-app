package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginLogDisplayPolicyTest {

    private fun line(
        id: Long,
        text: String,
        warmup: Boolean = false,
        action: String? = null
    ) = PluginLogLine(
        id = id,
        timestamp = id,
        plugin = "Euterpe",
        message = text,
        isWarmup = warmup,
        warmupAction = action
    )

    @Test
    fun consecutiveWarmupStepsCollapseAndPluginLogsStayVisible() {
        val items = PluginLogDisplayPolicy.group(
            items = listOf(
                line(1, "Using device now-playing."),
                line(2, "Refreshed viewer details", warmup = true, action = "notes.create"),
                line(3, "Composer ready.", warmup = true, action = "notes.create"),
                line(4, "Note updated."),
                line(5, "Loaded music shelf", warmup = true)
            ),
            isWarmup = { it.isWarmup },
            keyOf = { it.id.toString() },
            warmupActionOf = { it.warmupAction }
        )
        assertEquals(4, items.size)
        assertTrue(items[0] is PluginLogDisplayItem.Single<*>)
        val group = items[1] as PluginLogDisplayItem.WarmupGroup<PluginLogLine>
        assertEquals(2, group.values.size)
        assertEquals("notes.create", group.action)
        assertEquals(listOf("Refreshed viewer details", "Composer ready."), group.values.map { it.message })
        val last = items[2] as PluginLogDisplayItem.Single<PluginLogLine>
        assertEquals("Note updated.", last.value.message)
        val tailGroup = items[3] as PluginLogDisplayItem.WarmupGroup<PluginLogLine>
        assertEquals("Loaded music shelf", tailGroup.values.single().message)
        assertEquals(listOf(1L, 4L), items.filterIsInstance<PluginLogDisplayItem.Single<PluginLogLine>>().map { it.value.id })
    }

    @Test
    fun loneWarmupLinesStillGroupAndEmptyInputIsEmpty() {
        val lone = PluginLogDisplayPolicy.group(
            listOf(line(1, "Checked feed", warmup = true, action = "notes.find_music")),
            { it.isWarmup },
            { it.id.toString() },
            { it.warmupAction }
        )
        assertEquals(1, lone.size)
        val group = lone.single() as PluginLogDisplayItem.WarmupGroup<PluginLogLine>
        assertEquals("notes.find_music", group.action)
        assertTrue(PluginLogDisplayPolicy.group(emptyList<PluginLogLine>(), { it.isWarmup }, { it.id.toString() }).isEmpty())
    }
}
