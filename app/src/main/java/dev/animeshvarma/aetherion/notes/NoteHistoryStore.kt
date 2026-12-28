package dev.animeshvarma.aetherion.notes

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class NoteHistoryEntry(
    val timestamp: Long = 0L,
    val action: String = "",
    val plugin: String = "",
    val newText: String = "",
    val previousText: String? = null,
    val noteStyle: Int? = null,
    val audience: Int? = null,
    val hasMusic: Boolean = false,
    val hasGif: Boolean = false
)

/**
 * App-private bounded history of note writes (text + metadata only; never note/account IDs,
 * credentials, tokens or network data). Exported only by explicit user copy action.
 */
class NoteHistoryStore(
    private val file: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxEntries: Int = MAX_ENTRIES
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    @Synchronized
    fun load(): List<NoteHistoryEntry> {
        if (!file.isFile) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(NoteHistoryEntry.serializer()), file.readText())
        }.getOrDefault(emptyList()).takeLast(maxEntries)
    }

    @Synchronized
    fun record(entry: NoteHistoryEntry): NoteHistoryEntry {
        val existing = load()
        val previous = entry.previousText ?: existing.lastOrNull()?.newText
        val saved = sanitize(entry).copy(
            timestamp = if (entry.timestamp > 0L) entry.timestamp else clock(),
            previousText = previous?.let { trimText(it) }
        )
        val next = (existing + saved).takeLast(maxEntries)
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(ListSerializer(NoteHistoryEntry.serializer()), next))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(ListSerializer(NoteHistoryEntry.serializer()), next))
                tmp.delete()
            }
        }
        return saved
    }

    @Synchronized
    fun exportJson(): String =
        json.encodeToString(ListSerializer(NoteHistoryEntry.serializer()), load())

    private fun sanitize(entry: NoteHistoryEntry): NoteHistoryEntry = entry.copy(
        action = entry.action.takeIf { it.matches(Regex("[a-z.]{1,40}")) } ?: "notes.create",
        plugin = entry.plugin.replace(Regex("[^A-Za-z0-9_.-]"), "").take(48),
        newText = trimText(entry.newText),
        previousText = entry.previousText?.let { trimText(it) }
    )

    private fun trimText(raw: String): String =
        raw.replace("\u0000", "").take(MAX_TEXT_CHARS)

    companion object {
        const val MAX_ENTRIES = 100
        const val MAX_TEXT_CHARS = 2000
    }
}
