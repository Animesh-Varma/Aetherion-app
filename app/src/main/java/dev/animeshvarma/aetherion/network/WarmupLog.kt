package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.notes.NotesActionRegistry

/** Host-side warm-up log entry: action name plus a safe, payload-free message. */
data class WarmupLog(
    val action: String,
    val message: String
)

/** User-facing explanations of why Aetherion ran read-only native preparation before an SDK call. */
object WarmupLogPolicy {
    fun triggerLine(action: String): String = when (action) {
        NotesActionRegistry.CREATE ->
            "Triggered by SDK call notes.create — Aetherion warmed up the native composer with read-only steps before running it"
        "profile.get" ->
            "Triggered by SDK call profile.get — Aetherion refreshed profile and viewer details."
        "info.get_profile_id" ->
            "Triggered by SDK call info.get_profile_id — Aetherion refreshed profile and viewer details."
        "notes.find_music" ->
            "Triggered by SDK call notes.find_music — Aetherion checked listening activity and loaded music shelf/filters."
        NotesActionRegistry.DELETE ->
            "Triggered by SDK call notes.delete — Aetherion refreshed notes/viewer details."
        NotesActionRegistry.PARSE ->
            "Triggered by SDK call notes.parse — Aetherion refreshed notes/viewer details."
        else -> "Triggered by SDK call $action — Aetherion ran read-only preparation steps."
    }

    fun header(action: String?): String =
        if (action.isNullOrBlank()) "Aetherion warm up"
        else "Aetherion warm up · for $action (SDK call)"
}
