package dev.animeshvarma.aetherion.plugins

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginJsonTest {

    private fun schemaRaw(): String =
        checkNotNull(javaClass.getResourceAsStream("/notes_test_schema.json"))
            .bufferedReader().use { it.readText() }

    @Test
    fun parsesRealNotesTestSchemaFromPython() {
        val schema = PluginJson.parseUiSchema(schemaRaw())
        assertEquals("Notes test", schema.title)
        assertEquals(27, schema.settings.size)

        val mode = schema.settings.getValue("mode")
        assertEquals("dropdown", mode.type)
        assertTrue(mode.persistent)
        assertEquals("read_profile", mode.default?.jsonPrimitive?.content)
        assertEquals(
            listOf("read_inbox_tray", "read_profile", "create", "delete"),
            mode.options
        )

        val comments = schema.settings.getValue("comments_enabled")
        assertEquals("bool", comments.type)
        assertTrue(comments.persistent)
        assertTrue(comments.default?.jsonPrimitive?.booleanOrNull == true)

        val target = schema.settings.getValue("target_username")
        assertEquals("string", target.type)
        assertFalse(target.persistent)
        assertEquals("", target.default?.jsonPrimitive?.content)
    }

    @Test
    fun musicPickerFieldsAreAlwaysNormalizedNonPersistent() {
        val raw = """
            {
              "plugin_title": "Note",
              "plugin_description": "Set a note.",
              "settings": {
                "music": {
                  "type": "music_picker",
                  "label": "Music",
                  "default": null,
                  "description": "Pick a song.",
                  "persistent": true
                }
              }
            }
        """.trimIndent()
        val normalized = PluginJson.parseUiSchema(raw)
        assertFalse(normalized.settings.getValue("music").persistent)
        val plain = PluginJson.parseUiSchema(raw.replace("\"music_picker\"", "\"string\""))
        assertTrue(plain.settings.getValue("music").persistent)
    }

    @Test
    fun optionsPayloadStartsFromDefaultsAndPersistsOnlyPersistentFields() {
        val schema = PluginJson.parseUiSchema(schemaRaw())
        val options = PluginJson.optionsPayload(
            schema = schema,
            persistedValues = mapOf(
                "mode" to JsonPrimitive("create"),
                "scope" to JsonPrimitive("own"),
                // Non-persistent field must NOT be restored even if stale value is present.
                "target_username" to JsonPrimitive("stale_user")
            ),
            input = mapOf("target_username" to JsonPrimitive("explicit_user"))
        )
        assertEquals("create", options.getValue("mode").jsonPrimitive.content)
        assertEquals("own", options.getValue("scope").jsonPrimitive.content)
        assertEquals("explicit_user", options.getValue("target_username").jsonPrimitive.content)
        assertEquals("ALL", options.getValue("visibility").jsonPrimitive.content)
        assertTrue(options.getValue("comments_enabled").jsonPrimitive.booleanOrNull == true)
    }

    @Test
    fun parsesSdkActionEnvelopeAndBuildsResponses() {
        val raw = """
            {
              "request_id": "req-1",
              "timestamp": 1790000000.5,
              "action": "notes.create",
              "action_type": "WRITE",
              "priority": "STANDARD",
              "payload": {"text": "hello", "color": {"text_color_hex": "#112233"}}
            }
        """.trimIndent()
        val request = PluginJson.parseRequest(raw)
        assertEquals("req-1", request.requestId)
        assertEquals("notes.create", request.action)
        assertEquals("WRITE", request.actionType)
        assertEquals("STANDARD", request.priority)
        assertEquals("hello", request.payload.getValue("text").jsonPrimitive.content)
        assertEquals(
            "#112233",
            request.payload.getValue("color").jsonObject.getValue("text_color_hex")
                .jsonPrimitive.content
        )

        val response = PluginJson.successResponse(
            request.requestId,
            JsonObject(mapOf("mocked" to JsonPrimitive(true)))
        )
        assertEquals("req-1", response.getValue("request_id").jsonPrimitive.content)
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)

        val failed = PluginJson.failedResponse(
            "req-2",
            "Bearer IGT:2:syntheticSecretToken1234567890"
        )
        assertEquals("FAILED", failed.getValue("status").jsonPrimitive.content)
        assertFalse(failed.getValue("error_message").jsonPrimitive.content.contains("syntheticSecretToken"))
    }
    @Test
    fun parsesPluginMetadataAndRejectsUnsafeEntries() {
        val raw = """
            [
              {
                "module": "plugins.set_note",
                "id": "set_note",
                "title": "  Set Note  ",
                "description": "Share a note.",
                "version": "1.0.0",
                "action_label": "Share note",
                "confirm_run": true,
                "confirm_title": "Share this note?",
                "confirm_message": "Replaces the note."
              },
              {
                "module": "scripts.bad_prefix",
                "id": "bad_prefix",
                "title": "Bad",
                "version": "1.0.0"
              },
              {
                "module": "plugins.set_note",
                "id": "set_note",
                "title": "Duplicate",
                "version": "9.9.9"
              },
              {
                "module": "plugins.bad id",
                "id": "bad_id",
                "title": "Bad id",
                "version": "1.0.0"
              },
              {
                "module": "plugins.missing_title",
                "id": "missing_title",
                "title": "   ",
                "version": "1.0.0"
              },
              {
                "module": "plugins.profile_viewer",
                "id": "profile_viewer",
                "title": "Profile Viewer",
                "description": "Open profiles.",
                "version": "1.0.0"
              }
            ]
        """.trimIndent()
        val parsed = PluginJson.parsePlugins(raw)
        assertEquals(listOf("set_note", "profile_viewer"), parsed.map { it.id })
        val setNote = parsed.first()
        assertEquals("plugins.set_note", setNote.module)
        assertEquals("Set Note", setNote.title)
        assertEquals("1.0.0", setNote.version)
        assertEquals("Share note", setNote.actionLabel)
        assertTrue(setNote.confirmRun)
        assertEquals("profile_viewer", parsed[1].id)
        assertEquals("Run", parsed[1].actionLabel)
        assertFalse(parsed[1].confirmRun)
        assertTrue(PluginJson.parsePlugins("not-json").isEmpty())
    }

    @Test
    fun allPickerFieldsAreNormalizedNonPersistent() {
        val raw = """
            {
              "plugin_title": "Pickers",
              "plugin_description": "All pickers.",
              "settings": {
                "music": {"type": "music_picker", "label": "Music", "persistent": true},
                "location": {"type": "location_picker", "label": "Location", "persistent": true},
                "gif": {"type": "gif_picker", "label": "GIF", "persistent": true},
                "style": {"type": "style_picker", "label": "Style", "persistent": true, "styles": [{"id": "default", "label": "Default"}]}
              }
            }
        """.trimIndent()
        val schema = PluginJson.parseUiSchema(raw)
        assertFalse(schema.settings.getValue("music").persistent)
        assertFalse(schema.settings.getValue("location").persistent)
        assertFalse(schema.settings.getValue("gif").persistent)
        assertTrue(schema.settings.getValue("style").persistent)
        assertEquals("default", schema.settings.getValue("style").styles?.single()?.id)
    }

}
