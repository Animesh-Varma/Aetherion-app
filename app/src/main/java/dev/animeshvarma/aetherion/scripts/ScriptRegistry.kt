package dev.animeshvarma.aetherion.scripts

/** Allowlisted app-hosted scripts; module names are never arbitrary UI input. */
data class ScriptDescriptor(
    val id: String,
    val moduleName: String,
    val title: String,
    val description: String,
    val actionLabel: String,
    val requiresApproval: Boolean = false,
    val approvalTitle: String = "",
    val approvalMessage: String = ""
)

object ScriptRegistry {
    val profileViewer = ScriptDescriptor(
        id = "profile_viewer",
        moduleName = "scripts.profile_viewer",
        title = "View profile",
        description = "Open any Instagram profile inside Aetherion.",
        actionLabel = "Open profile"
    )

    val setNote = ScriptDescriptor(
        id = "set_note",
        moduleName = "scripts.set_note",
        title = "Set note",
        description = "Share a note on your account, with optional music.",
        actionLabel = "Share note",
        requiresApproval = true,
        approvalTitle = "Share this note?",
        approvalMessage = "This replaces your current note on the account."
    )

    val scripts: List<ScriptDescriptor> = listOf(profileViewer, setNote)

    fun default(): ScriptDescriptor = scripts.first()

    fun find(id: String?): ScriptDescriptor? = scripts.firstOrNull { it.id == id }
}
