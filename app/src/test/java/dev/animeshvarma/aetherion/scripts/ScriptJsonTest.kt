package dev.animeshvarma.aetherion.scripts

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptJsonTest {

    private fun schemaRaw(): String =
        checkNotNull(javaClass.getResourceAsStream("/notes_test_schema.json"))
            .bufferedReader().use { it.readText() }

    @Test
    fun parsesRealNotesTestSchemaFromPython() {
        val schema = ScriptJson.parseUiSchema(schemaRaw())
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
        val normalized = ScriptJson.parseUiSchema(raw)
        assertFalse(normalized.settings.getValue("music").persistent)
        val plain = ScriptJson.parseUiSchema(raw.replace("\"music_picker\"", "\"string\""))
        assertTrue(plain.settings.getValue("music").persistent)
    }

    @Test
    fun optionsPayloadStartsFromDefaultsAndPersistsOnlyPersistentFields() {
        val schema = ScriptJson.parseUiSchema(schemaRaw())
        val options = ScriptJson.optionsPayload(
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
        val request = ScriptJson.parseRequest(raw)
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

        val response = ScriptJson.successResponse(
            request.requestId,
            JsonObject(mapOf("mocked" to JsonPrimitive(true)))
        )
        assertEquals("req-1", response.getValue("request_id").jsonPrimitive.content)
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)

        val failed = ScriptJson.failedResponse(
            "req-2",
            "Bearer IGT:2:syntheticSecretToken1234567890"
        )
        assertEquals("FAILED", failed.getValue("status").jsonPrimitive.content)
        assertFalse(failed.getValue("error_message").jsonPrimitive.content.contains("syntheticSecretToken"))
    }
}
