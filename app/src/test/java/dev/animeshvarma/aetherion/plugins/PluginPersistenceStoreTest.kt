package dev.animeshvarma.aetherion.plugins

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

class PluginPersistenceStoreTest {

    private class MemoryStore : PluginKeyValueStore {
        val values = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String) {
            values[key] = value
        }
        override fun remove(key: String) {
            values.remove(key)
        }
    }

    private fun schema(): PluginUiSchema = PluginUiSchema(
        title = "Synthetic plugin",
        settings = mapOf(
            "mode" to PluginUiField(
                type = "dropdown",
                label = "Mode",
                default = JsonPrimitive("read"),
                persistent = true,
                options = listOf("read", "create")
            ),
            "comments_enabled" to PluginUiField(
                type = "bool",
                label = "Comments",
                default = JsonPrimitive(true),
                persistent = true
            ),
            "text" to PluginUiField(
                type = "string",
                label = "Text",
                default = JsonPrimitive(""),
                persistent = false
            ),
            "count" to PluginUiField(
                type = "integer",
                label = "Count",
                default = JsonPrimitive(2),
                persistent = true,
                min = 1,
                max = 5
            ),
            "target" to PluginUiField(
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
        val persistence = PluginPersistenceStore(store)
        val schema = schema()
        persistence.save(
            "plugins.synthetic",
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
        val key = PluginPersistenceCodec.storageKey("plugins.synthetic")
        assertEquals("plugins.synthetic.values", key)
        assertNotNull(store.getString(key))
        val raw = PluginPersistenceCodec.decode(store.getString(key))!!
        assertFalse(raw.containsKey("text"))
        assertFalse(raw.containsKey("unknown"))
        assertEquals(
            setOf("mode", "comments_enabled", "count", "target"),
            raw.keys.toSet()
        )

        val loaded = persistence.load("plugins.synthetic", schema)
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
        val key = PluginPersistenceCodec.storageKey("plugins.synthetic")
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
        val loaded = PluginPersistenceStore(store).load("plugins.synthetic", schema())
        assertEquals(setOf("target"), loaded.keys)
        assertEquals("", (loaded["target"] as JsonPrimitive).content)
    }

    @Test
    fun malformedStoredJsonIsIgnoredAndClearRemovesValues() {
        val store = MemoryStore()
        val persistence = PluginPersistenceStore(store)
        val schema = schema()
        store.putString(PluginPersistenceCodec.storageKey("plugins.synthetic"), "{not-json")
        assertTrue(persistence.load("plugins.synthetic", schema).isEmpty())

        persistence.save(
            "plugins.synthetic",
            schema,
            mapOf("mode" to JsonPrimitive("create"))
        )
        assertNotNull(store.getString(PluginPersistenceCodec.storageKey("plugins.synthetic")))
        persistence.clear("plugins.synthetic")
        assertNull(store.getString(PluginPersistenceCodec.storageKey("plugins.synthetic")))
        assertTrue(persistence.load("plugins.synthetic", schema).isEmpty())
    }

    @Test
    fun musicPickerFieldNeverPersistsEvenWhenSchemaMarksPersistent() {
        val musicField = PluginUiField(
            type = "music_picker",
            label = "Music",
            persistent = true
        )
        assertFalse(PluginPersistenceCodec.isEphemeralField(PluginUiField(type = "string")))
        assertFalse(PluginPersistenceCodec.isPersistable(musicField))
        val schema = PluginUiSchema(
            title = "Synthetic",
            settings = mapOf(
                "music" to musicField,
                "visibility" to PluginUiField(
                    type = "dropdown",
                    label = "Share with",
                    options = listOf("Friends"),
                    default = JsonPrimitive("Friends"),
                    persistent = true
                )
            )
        )
        val store = MemoryStore()
        val persistence = PluginPersistenceStore(store)
        val musicValue = JsonObject(
            mapOf(
                "audio_asset_id" to JsonPrimitive("synthetic-asset"),
                "browse_session_id" to JsonPrimitive("synthetic-session"),
                "alacorn_session_id" to JsonPrimitive("synthetic-alacorn")
            )
        )
        persistence.save(
            "plugins.synthetic",
            schema,
            mapOf(
                "music" to musicValue,
                "visibility" to JsonPrimitive("Friends")
            )
        )
        val stored = PluginPersistenceCodec.decode(
            store.getString(PluginPersistenceCodec.storageKey("plugins.synthetic"))
        )!!
        assertFalse(stored.containsKey("music"))
        assertTrue(stored.containsKey("visibility"))

        store.putString(
            PluginPersistenceCodec.storageKey("plugins.synthetic"),
            JsonObject(
                mapOf(
                    "music" to musicValue,
                    "visibility" to JsonPrimitive("Friends")
                )
            ).toString()
        )
        val loaded = persistence.load("plugins.synthetic", schema)
        assertFalse(loaded.containsKey("music"))
        assertEquals("Friends", (loaded["visibility"] as JsonPrimitive).content)
    }

    @Test
    fun musicPickerPersistenceAcceptsObjectOrNullOnly() {
        val field = PluginUiField(type = "music_picker", label = "Music")
        assertTrue(
            PluginPersistenceCodec.isValidValue(
                field,
                JsonObject(mapOf("audio_asset_id" to JsonPrimitive("synthetic-asset")))
            )
        )
        assertTrue(PluginPersistenceCodec.isValidValue(field, JsonNull))
        assertFalse(PluginPersistenceCodec.isValidValue(field, JsonPrimitive("synthetic-asset")))
        assertFalse(PluginPersistenceCodec.isValidValue(field, JsonPrimitive(15)))
    }

    @Test
    fun persistenceMergeUsesDefaultsPersistedThenInputAndResetsNonPersistent() {
        val schema = schema()
        val persisted = mapOf(
            "mode" to JsonPrimitive("create"),
            "comments_enabled" to JsonPrimitive(false),
            "count" to JsonPrimitive(3)
        )
        val options = PluginJson.optionsPayload(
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

        val reset = PluginJson.optionsPayload(schema, emptyMap(), emptyMap())
        assertEquals("read", reset.getValue("mode").jsonPrimitive.content)
        assertEquals("true", reset.getValue("comments_enabled").jsonPrimitive.content)
        assertEquals("2", reset.getValue("count").jsonPrimitive.content)
    }

    @Test
    fun stylePickerValidatesStyleIdsAndPickerFieldsStayEphemeral() {
        val styleField = PluginUiField(
            type = "style_picker",
            label = "Style",
            default = JsonPrimitive("default"),
            persistent = true,
            styles = listOf(
                dev.animeshvarma.aetherion.plugins.PluginStyleOption(
                    id = "default",
                    label = "Default"
                ),
                dev.animeshvarma.aetherion.plugins.PluginStyleOption(
                    id = "mint",
                    label = "Mint",
                    backgroundHex = "#81fa8d",
                    textHex = "#132020"
                )
            )
        )
        assertTrue(PluginPersistenceCodec.isPersistable(styleField))
        assertTrue(PluginPersistenceCodec.isValidValue(styleField, JsonPrimitive("mint")))
        assertFalse(PluginPersistenceCodec.isValidValue(styleField, JsonPrimitive("unknown")))
        assertFalse(PluginPersistenceCodec.isValidValue(styleField, JsonPrimitive(1)))

        listOf("music_picker", "location_picker", "gif_picker").forEach { type ->
            val field = PluginUiField(type = type, label = type, persistent = true)
            assertTrue(
                PluginPersistenceCodec.isValidValue(
                    field,
                    JsonObject(mapOf("value" to JsonPrimitive("synthetic")))
                )
            )
            assertTrue(PluginPersistenceCodec.isValidValue(field, JsonNull))
            assertFalse(PluginPersistenceCodec.isValidValue(field, JsonPrimitive("raw")))
            assertFalse(PluginPersistenceCodec.isPersistable(field))
        }
    }

    @Test
    fun pluginEnabledFlagDefaultsTrueAndPersists() {
        val store = MemoryStore()
        val persistence = PluginPersistenceStore(store)
        assertFalse(persistence.isEnabled("set_note"))
        persistence.setEnabled("set_note", false)
        assertFalse(persistence.isEnabled("set_note"))
        assertFalse("plugins are disabled by default", persistence.isEnabled("profile_viewer"))
        persistence.setEnabled("set_note", true)
        assertTrue(persistence.isEnabled("set_note"))
        assertEquals("plugins.set_note.enabled", PluginPersistenceCodec.enabledKey("set_note"))
    }

}

class PluginSafetyTest {

    @Test
    fun resultPresenterOpensProfileAndSanitizesErrors() {
        val profileJson = JsonObject(
            mapOf(
                "username" to JsonPrimitive("synthetic_user"),
                "fullName" to JsonPrimitive("Synthetic User"),
                "biography" to JsonPrimitive("Synthetic bio")
            )
        )
        val opened = PluginResultPresenter.present(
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

        val note = PluginResultPresenter.present(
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

        val failed = PluginResultPresenter.present(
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

        val missingProfile = PluginResultPresenter.present(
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
        val sanitized = PluginLogSanitizer.sanitize(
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
        val sanitized = PluginLogSanitizer.sanitize(raw)
        assertFalse(sanitized.contains("12345678901234567"))
        assertFalse(sanitized.contains("syntheticSecretToken"))
        assertFalse(sanitized.contains("abcdef123456"))
        assertFalse(sanitized.contains("\n"))
        assertTrue(sanitized.length <= 220)
        assertTrue(sanitized.contains("note_id=<redacted>"))
    }

    @Test
    fun sanitizerRedactsApiKeysSecretsAndCredentials() {
        val raw = "api_key=syntheticShortKey client_secret:abc123 secret=xyz789 " +
            "password=pw123 credential=cred123 refresh_token=rt456 apikey=shortKey"
        val sanitized = PluginLogSanitizer.sanitize(raw)
        listOf(
            "syntheticShortKey", "abc123", "xyz789", "pw123", "cred123", "rt456", "shortKey"
        ).forEach { value ->
            assertFalse("leaked $value", sanitized.contains(value))
        }
        assertTrue(sanitized.contains("api_key=<redacted>"))
        assertTrue(sanitized.contains("client_secret=<redacted>"))
        assertTrue(sanitized.contains("refresh_token=<redacted>"))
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
        val summary = PluginResultSummary.summarize(rawResult)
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
        val readSummary = PluginResultSummary.summarize(readResult)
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
        val deleteSummary = PluginResultSummary.summarize(deleteResult)
        assertTrue(deleteSummary.contains("\"deleted_item_id_present\":true"))
        assertTrue(deleteSummary.contains("\"verified\":true"))
        assertFalse(deleteSummary.contains("raw-item-id"))

        assertEquals("No result returned.", PluginResultSummary.summarize(null))
        assertEquals(
            "Result unavailable (non-object response).",
            PluginResultSummary.summarize(JsonPrimitive("raw"))
        )
    }
}
