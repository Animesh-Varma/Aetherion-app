package dev.animeshvarma.aetherion.scripts

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptPersistenceStoreTest {

    private class MemoryStore : ScriptKeyValueStore {
        val values = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String) {
            values[key] = value
        }
        override fun remove(key: String) {
            values.remove(key)
        }
    }

    private fun schema(): ScriptUiSchema = ScriptUiSchema(
        title = "Synthetic script",
        settings = mapOf(
            "mode" to ScriptUiField(
                type = "dropdown",
                label = "Mode",
                default = JsonPrimitive("read"),
                persistent = true,
                options = listOf("read", "create")
            ),
            "comments_enabled" to ScriptUiField(
                type = "bool",
                label = "Comments",
                default = JsonPrimitive(true),
                persistent = true
            ),
            "text" to ScriptUiField(
                type = "string",
                label = "Text",
                default = JsonPrimitive(""),
                persistent = false
            ),
            "count" to ScriptUiField(
                type = "integer",
                label = "Count",
                default = JsonPrimitive(2),
                persistent = true,
                min = 1,
                max = 5
            ),
            "target" to ScriptUiField(
                type = "string",
                label = "Target",
                default = JsonPrimitive(""),
                persistent = true
            )
        )
    )

    @Test
    fun savesOnlyValidPersistentFieldsAndRestoresThem() {
        val store = MemoryStore()
        val persistence = ScriptPersistenceStore(store)
        val schema = schema()
        persistence.save(
            "scripts.synthetic",
            schema,
            mapOf(
                "mode" to JsonPrimitive("create"),
                "comments_enabled" to JsonPrimitive(false),
                "text" to JsonPrimitive("not persistent"),
                "count" to JsonPrimitive(4),
                "target" to JsonPrimitive("synthetic_user"),
                "unknown" to JsonPrimitive("ignored")
            )
        )
        val key = ScriptPersistenceCodec.storageKey("scripts.synthetic")
        assertEquals("scripts.synthetic.values", key)
        assertNotNull(store.getString(key))
        val raw = ScriptPersistenceCodec.decode(store.getString(key))!!
        assertFalse(raw.containsKey("text"))
        assertFalse(raw.containsKey("unknown"))
        assertEquals(
            setOf("mode", "comments_enabled", "count", "target"),
            raw.keys.toSet()
        )

        val loaded = persistence.load("scripts.synthetic", schema)
        assertEquals(setOf("mode", "comments_enabled", "count", "target"), loaded.keys)
        assertEquals("create", (loaded["mode"] as JsonPrimitive).content)
        assertEquals(false, (loaded["comments_enabled"] as JsonPrimitive).content.toBoolean())
        assertEquals(4, (loaded["count"] as JsonPrimitive).content.toInt())
        assertEquals("synthetic_user", (loaded["target"] as JsonPrimitive).content)
        assertNull(loaded["text"])
    }

    @Test
    fun invalidOrStaleStoredValuesAreDroppedOnLoad() {
        val store = MemoryStore()
        val key = ScriptPersistenceCodec.storageKey("scripts.synthetic")
        store.putString(
            key,
            JsonObject(
                mapOf(
                    "mode" to JsonPrimitive("bogus_option"),
                    "comments_enabled" to JsonPrimitive("true"),
                    "text" to JsonPrimitive("non-persistent"),
                    "count" to JsonPrimitive(99),
                    "target" to JsonPrimitive(""),
                    "unknown" to JsonPrimitive("drop")
                )
            ).toString()
        )
        val loaded = ScriptPersistenceStore(store).load("scripts.synthetic", schema())
        assertEquals(setOf("target"), loaded.keys)
        assertEquals("", (loaded["target"] as JsonPrimitive).content)
    }

    @Test
    fun malformedStoredJsonIsIgnoredAndClearRemovesValues() {
        val store = MemoryStore()
        val persistence = ScriptPersistenceStore(store)
        val schema = schema()
        store.putString(ScriptPersistenceCodec.storageKey("scripts.synthetic"), "{not-json")
        assertTrue(persistence.load("scripts.synthetic", schema).isEmpty())

        persistence.save(
            "scripts.synthetic",
            schema,
            mapOf("mode" to JsonPrimitive("create"))
        )
        assertNotNull(store.getString(ScriptPersistenceCodec.storageKey("scripts.synthetic")))
        persistence.clear("scripts.synthetic")
        assertNull(store.getString(ScriptPersistenceCodec.storageKey("scripts.synthetic")))
        assertTrue(persistence.load("scripts.synthetic", schema).isEmpty())
    }

    @Test
    fun musicPickerFieldNeverPersistsEvenWhenSchemaMarksPersistent() {
        val musicField = ScriptUiField(
            type = "music_picker",
            label = "Music",
            persistent = true
        )
        assertFalse(ScriptPersistenceCodec.isEphemeralField(ScriptUiField(type = "string")))
        assertFalse(ScriptPersistenceCodec.isPersistable(musicField))
        val schema = ScriptUiSchema(
            title = "Synthetic",
            settings = mapOf(
                "music" to musicField,
                "visibility" to ScriptUiField(
                    type = "dropdown",
                    label = "Share with",
                    options = listOf("Friends"),
                    default = JsonPrimitive("Friends"),
                    persistent = true
                )
            )
        )
        val store = MemoryStore()
        val persistence = ScriptPersistenceStore(store)
        val musicValue = JsonObject(
            mapOf(
                "audio_asset_id" to JsonPrimitive("synthetic-asset"),
                "browse_session_id" to JsonPrimitive("synthetic-session"),
                "alacorn_session_id" to JsonPrimitive("synthetic-alacorn")
            )
        )
        persistence.save(
            "scripts.synthetic",
            schema,
            mapOf(
                "music" to musicValue,
                "visibility" to JsonPrimitive("Friends")
            )
        )
        val stored = ScriptPersistenceCodec.decode(
            store.getString(ScriptPersistenceCodec.storageKey("scripts.synthetic"))
        )!!
        assertFalse(stored.containsKey("music"))
        assertTrue(stored.containsKey("visibility"))

        store.putString(
            ScriptPersistenceCodec.storageKey("scripts.synthetic"),
            JsonObject(
                mapOf(
                    "music" to musicValue,
                    "visibility" to JsonPrimitive("Friends")
                )
            ).toString()
        )
        val loaded = persistence.load("scripts.synthetic", schema)
        assertFalse(loaded.containsKey("music"))
        assertEquals("Friends", (loaded["visibility"] as JsonPrimitive).content)
    }

    @Test
    fun musicPickerPersistenceAcceptsObjectOrNullOnly() {
        val field = ScriptUiField(type = "music_picker", label = "Music")
        assertTrue(
            ScriptPersistenceCodec.isValidValue(
                field,
                JsonObject(mapOf("audio_asset_id" to JsonPrimitive("synthetic-asset")))
            )
        )
        assertTrue(ScriptPersistenceCodec.isValidValue(field, JsonNull))
        assertFalse(ScriptPersistenceCodec.isValidValue(field, JsonPrimitive("synthetic-asset")))
        assertFalse(ScriptPersistenceCodec.isValidValue(field, JsonPrimitive(15)))
    }

    @Test
    fun persistenceMergeUsesDefaultsPersistedThenInputAndResetsNonPersistent() {
        val schema = schema()
        val persisted = mapOf(
            "mode" to JsonPrimitive("create"),
            "comments_enabled" to JsonPrimitive(false),
            "count" to JsonPrimitive(3)
        )
        val options = ScriptJson.optionsPayload(
            schema = schema,
            persistedValues = persisted,
            input = mapOf(
                "mode" to JsonPrimitive("read"),
                "text" to JsonPrimitive("explicit")
            )
        )
        assertEquals("read", options.getValue("mode").jsonPrimitive.content)
        assertEquals("false", options.getValue("comments_enabled").jsonPrimitive.content)
        assertEquals("3", options.getValue("count").jsonPrimitive.content)
        assertEquals("explicit", options.getValue("text").jsonPrimitive.content)
        assertEquals("", options.getValue("target").jsonPrimitive.content)

        val reset = ScriptJson.optionsPayload(schema, emptyMap(), emptyMap())
        assertEquals("read", reset.getValue("mode").jsonPrimitive.content)
        assertEquals("true", reset.getValue("comments_enabled").jsonPrimitive.content)
        assertEquals("2", reset.getValue("count").jsonPrimitive.content)
    }
}

class ScriptSafetyTest {

    @Test
    fun resultPresenterOpensProfileAndSanitizesErrors() {
        val profileJson = JsonObject(
            mapOf(
                "username" to JsonPrimitive("synthetic_user"),
                "fullName" to JsonPrimitive("Synthetic User"),
                "biography" to JsonPrimitive("Synthetic bio")
            )
        )
        val opened = ScriptResultPresenter.present(
            JsonObject(
                mapOf(
                    "ok" to JsonPrimitive(true),
                    "view" to JsonPrimitive("profile"),
                    "profile" to profileJson,
                    "message" to JsonPrimitive("Profile loaded.")
                )
            )
        )
        assertTrue(opened.ok)
        assertEquals("Profile loaded.", opened.message)
        assertEquals("synthetic_user", opened.profile?.username)
        assertEquals("Synthetic User", opened.profile?.fullName)

        val note = ScriptResultPresenter.present(
            JsonObject(
                mapOf(
                    "ok" to JsonPrimitive(true),
                    "action" to JsonPrimitive("notes.create"),
                    "message" to JsonPrimitive("Note shared.")
                )
            )
        )
        assertTrue(note.ok)
        assertEquals("Note shared.", note.message)
        assertNull(note.profile)

        val failed = ScriptResultPresenter.present(
            JsonObject(
                mapOf(
                    "ok" to JsonPrimitive(false),
                    "error" to JsonPrimitive("Bearer IGT:2:syntheticSecretToken1234567890")
                )
            )
        )
        assertFalse(failed.ok)
        assertFalse(failed.message.contains("syntheticSecretToken"))
        assertTrue(failed.message.contains("<redacted>"))

        val missingProfile = ScriptResultPresenter.present(
            JsonObject(
                mapOf(
                    "ok" to JsonPrimitive(true),
                    "view" to JsonPrimitive("profile"),
                    "profile" to JsonNull
                )
            )
        )
        assertFalse(missingProfile.ok)
        assertEquals("Could not open that profile.", missingProfile.message)
        assertNull(missingProfile.profile)
    }

    @Test
    fun sanitizerRedactsUsernamesAndShortHandles() {
        val sanitized = ScriptLogSanitizer.sanitize(
            "Reading notes target_username=abc_123 username:foo"
        )
        assertFalse(sanitized.contains("abc_123"))
        assertFalse(sanitized.contains("foo"))
        assertTrue(sanitized.contains("target_username=<redacted>"))
        assertTrue(sanitized.contains("username=<redacted>"))
    }

    @Test
    fun sanitizerRedactsIdsTokensAndCapsLineLength() {
        val raw = "Deleting note (note_id=12345678901234567) Bearer " +
            "IGT:2:syntheticSecretTokenABCDEFGH1234567890\n" +
            "authorization=Bearer-syntheticToken cookie=sessionid=abcdef123456 " +
            "log " + "x".repeat(400)
        val sanitized = ScriptLogSanitizer.sanitize(raw)
        assertFalse(sanitized.contains("12345678901234567"))
        assertFalse(sanitized.contains("syntheticSecretToken"))
        assertFalse(sanitized.contains("abcdef123456"))
        assertFalse(sanitized.contains("\n"))
        assertTrue(sanitized.length <= 220)
        assertTrue(sanitized.contains("note_id=<redacted>"))
    }

    @Test
    fun resultSummaryNeverIncludesRawNoteTextIdsTokensOrUsers() {
        val rawResult = JsonObject(
            mapOf(
                "ok" to JsonPrimitive(true),
                "mode" to JsonPrimitive("create"),
                "action" to JsonPrimitive("notes.create"),
                "status" to JsonPrimitive("SUCCESS"),
                "note_id" to JsonPrimitive("12345678901234567"),
                "target_username" to JsonPrimitive("synthetic_target_user"),
                "response" to JsonObject(
                    mapOf(
                        "request_id" to JsonPrimitive("req-1"),
                        "status" to JsonPrimitive("SUCCESS"),
                        "error_message" to JsonNull,
                        "data" to JsonObject(
                            mapOf(
                                "note" to JsonObject(
                                    mapOf(
                                        "note_id" to JsonPrimitive("12345678901234567"),
                                        "text" to JsonPrimitive("secret synthetic note body"),
                                        "note_style" to JsonPrimitive(0),
                                        "audience" to JsonPrimitive(0),
                                        "has_music" to JsonPrimitive(false),
                                        "success" to JsonPrimitive(true),
                                        "authorization" to JsonPrimitive(
                                            "Bearer IGT:2:syntheticSecretTokenABCDEFGH1234567890"
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            )
        )
        val summary = ScriptResultSummary.summarize(rawResult)
        assertTrue(summary.contains("\"ok\":true"))
        assertTrue(summary.contains("\"action\":\"notes.create\""))
        assertTrue(summary.contains("\"has_note\":true"))
        assertTrue(summary.contains("\"note_id_present\":true"))
        assertTrue(summary.contains("\"text_len\":26"))
        assertTrue(summary.contains("\"target_username_present\":true"))
        assertFalse(summary.contains("secret synthetic note body"))
        assertFalse(summary.contains("12345678901234567"))
        assertFalse(summary.contains("synthetic_target_user"))
        assertFalse(summary.contains("syntheticSecretToken"))
        assertFalse(summary.contains("req-1"))
    }

    @Test
    fun resultSummaryShowsCountsForReadAndDeleteWithoutRawData() {
        val readResult = JsonObject(
            mapOf(
                "ok" to JsonPrimitive(true),
                "action" to JsonPrimitive("notes.parse"),
                "status" to JsonPrimitive("SUCCESS"),
                "response" to JsonObject(
                    mapOf(
                        "status" to JsonPrimitive("SUCCESS"),
                        "data" to JsonObject(
                            mapOf(
                                "notes" to kotlinx.serialization.json.JsonArray(
                                    listOf(
                                        JsonObject(
                                            mapOf(
                                                "note_id" to JsonPrimitive("raw-id"),
                                                "text" to JsonPrimitive("raw text")
                                            )
                                        )
                                    )
                                ),
                                "sparse_item_count" to JsonPrimitive(0),
                                "from_cache" to JsonPrimitive(false)
                            )
                        )
                    )
                )
            )
        )
        val readSummary = ScriptResultSummary.summarize(readResult)
        assertTrue(readSummary.contains("\"notes_count\":1"))
        assertFalse(readSummary.contains("raw-id"))
        assertFalse(readSummary.contains("raw text"))

        val deleteResult = JsonObject(
            mapOf(
                "ok" to JsonPrimitive(true),
                "action" to JsonPrimitive("notes.delete"),
                "status" to JsonPrimitive("SUCCESS"),
                "response" to JsonObject(
                    mapOf(
                        "status" to JsonPrimitive("SUCCESS"),
                        "data" to JsonObject(
                            mapOf(
                                "deleted_item_id" to JsonPrimitive("raw-item-id"),
                                "verified" to JsonPrimitive(true),
                                "already_absent" to JsonNull
                            )
                        )
                    )
                )
            )
        )
        val deleteSummary = ScriptResultSummary.summarize(deleteResult)
        assertTrue(deleteSummary.contains("\"deleted_item_id_present\":true"))
        assertTrue(deleteSummary.contains("\"verified\":true"))
        assertFalse(deleteSummary.contains("raw-item-id"))

        assertEquals("No result returned.", ScriptResultSummary.summarize(null))
        assertEquals(
            "Result unavailable (non-object response).",
            ScriptResultSummary.summarize(JsonPrimitive("raw"))
        )
    }
}
