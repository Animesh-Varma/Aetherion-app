package dev.animeshvarma.aetherion.notes

import android.content.Context
import java.io.File

/**
 * Removes the legacy app-private Note history file left by older builds.
 * Called once on app start; the removed feature no longer records or reads this file.
 */
object LegacyNoteHistoryCleanup {
    const val FILE_NAME = "note_history.json"

    fun clear(context: Context): Boolean = clear(context.applicationContext.filesDir)

    internal fun clear(filesDir: File): Boolean {
        var removed = false
        for (name in listOf(FILE_NAME, "$FILE_NAME.tmp")) {
            runCatching {
                val file = File(filesDir, name)
                if (file.isFile && file.delete()) removed = true
            }
        }
        return removed
    }
}
