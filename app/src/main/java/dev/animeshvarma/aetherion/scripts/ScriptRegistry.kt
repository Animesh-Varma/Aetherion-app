package dev.animeshvarma.aetherion.scripts

/** Allowlisted app-hosted scripts; module names are never arbitrary UI input. */
data class ScriptDescriptor(
    val id: String,
    val moduleName: String,
    val title: String,
    val description: String
)

object ScriptRegistry {
    val notesTest = ScriptDescriptor(
        id = "notes_test",
        moduleName = "scripts.notes_test",
        title = "Notes test",
        description = "Read, create, or delete Instagram Notes through the Aetherion SDK."
    )

    val scripts: List<ScriptDescriptor> = listOf(notesTest)

    fun default(): ScriptDescriptor = scripts.first()

    fun find(id: String?): ScriptDescriptor? = scripts.firstOrNull { it.id == id }
}
