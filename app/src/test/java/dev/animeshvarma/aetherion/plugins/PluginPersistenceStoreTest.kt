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

        override fun allKeys(): Set<String> = values.keys.toSet()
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
    fun onlyPersistentGifPickerPersistsAndIsSanitizedToIdAndStickerOnly() {
        val gifField = PluginUiField(type = "gif_picker", label = "GIF", persistent = true)
        assertTrue(PluginPersistenceCodec.isPersistable(gifField))
        assertTrue(PluginPersistenceCodec.isPersistable(PluginUiField(type = "string", persistent = true)))
        assertFalse(PluginPersistenceCodec.isPersistable(PluginUiField(type = "gif_picker", label = "GIF")))
        assertFalse(PluginPersistenceCodec.isPersistable(PluginUiField(type = "music_picker", persistent = true)))
        assertFalse(PluginPersistenceCodec.isPersistable(PluginUiField(type = "location_picker", persistent = true)))
        val schema = PluginUiSchema(
            title = "Synthetic",
            settings = mapOf(
                "gif" to gifField,
                "music" to PluginUiField(type = "music_picker", persistent = true),
                "location" to PluginUiField(type = "location_picker", persistent = true),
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
        val gifValue = JsonObject(
            mapOf(
                "gif_media_id" to JsonPrimitive("synthetic-gif"),
                "is_sticker" to JsonPrimitive(false),
                "title" to JsonPrimitive("Synthetic title"),
                "preview_url" to JsonPrimitive("https://example.invalid/preview.gif")
            )
        )
        persistence.save(
            "plugins.synthetic",
            schema,
            mapOf(
                "gif" to gifValue,
                "music" to JsonObject(mapOf("audio_asset_id" to JsonPrimitive("synthetic-asset"))),
                "location" to JsonObject(mapOf("latitude" to JsonPrimitive(1.0))),
                "visibility" to JsonPrimitive("Friends")
            )
        )
        val stored = PluginPersistenceCodec.decode(
            store.getString(PluginPersistenceCodec.storageKey("plugins.synthetic"))
        )!!
        assertTrue(stored.containsKey("gif"))
        val storedGif = stored.getValue("gif") as JsonObject
        assertEquals(setOf("gif_media_id", "is_sticker"), storedGif.keys)
        assertEquals("synthetic-gif", (storedGif["gif_media_id"] as JsonPrimitive).content)
        assertFalse(stored.containsKey("music"))
        assertFalse(stored.containsKey("location"))
        assertTrue(stored.containsKey("visibility"))

        val loaded = persistence.load("plugins.synthetic", schema)
        assertEquals(setOf("gif_media_id", "is_sticker"), (loaded["gif"] as JsonObject).keys)
        assertFalse(loaded.containsKey("music"))
        assertFalse(loaded.containsKey("location"))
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
        }
        assertTrue(
            PluginPersistenceCodec.isPersistable(
                PluginUiField(type = "gif_picker", label = "GIF", persistent = true)
            )
        )
        assertFalse(
            PluginPersistenceCodec.isPersistable(
                PluginUiField(type = "gif_picker", label = "GIF", persistent = false)
            )
        )
        assertFalse(
            PluginPersistenceCodec.isPersistable(
                PluginUiField(type = "music_picker", label = "Music", persistent = true)
            )
        )
        assertFalse(
            PluginPersistenceCodec.isPersistable(
                PluginUiField(type = "location_picker", label = "Location", persistent = true)
            )
        )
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

class PluginConsentStorageTest {
    private class MemoryStore : PluginKeyValueStore {
        private val values = mutableMapOf<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String) {
            values[key] = value
        }
        override fun remove(key: String) {
            values.remove(key)
        }

        override fun allKeys(): Set<String> = values.keys.toSet()
    }

    @Test
    fun perPluginOptOutAndBackgroundOptInAreIndependentAndConsentIncludesSyncSeconds() {
        val store = MemoryStore()
        val persistence = PluginPersistenceStore(store)
        val perms = PluginPermissions(actions = listOf("notes.create"), backgroundWork = true)
        persistence.saveConsent("euterpe", "0.0.1", "hash-a", perms, 300)
        assertTrue(persistence.hasConsent("euterpe", "0.0.1", "hash-a", perms, 300))
        assertFalse(persistence.hasConsent("euterpe", "0.0.1", "hash-a", perms, 60))
        assertEquals(300, persistence.grantedBackgroundSyncSeconds("euterpe"))

        persistence.setHubUpdateOptOut("euterpe", true)
        persistence.setHubUpdateOptOut("set_note", false)
        assertTrue(persistence.isHubUpdateOptOut("euterpe"))
        assertFalse(persistence.isHubUpdateOptOut("set_note"))
        assertFalse(persistence.isHubUpdateOptOut("profile_viewer"))

        persistence.setBackgroundAutoOptIn("euterpe", true)
        persistence.setBackgroundAutoOptIn("set_note", true)
        assertTrue(persistence.isBackgroundAutoOptIn("euterpe"))
        assertTrue(persistence.isBackgroundAutoOptIn("set_note"))
        persistence.clearConsent("euterpe")
        assertFalse(persistence.isBackgroundAutoOptIn("euterpe"))
        assertTrue(persistence.isBackgroundAutoOptIn("set_note"))
        assertTrue(persistence.isHubUpdateOptOut("euterpe"))
        persistence.clearPluginState("euterpe", "plugins.euterpe")
        assertFalse(persistence.isHubUpdateOptOut("euterpe"))
    }

    @Test
    fun backgroundForegroundServiceEligibilityScansInstalledAutoOptInPlugins() {
        val store = MemoryStore()
        val persistence = PluginPersistenceStore(store)
        val perms = PluginPermissions(actions = listOf("notes.create"), backgroundWork = true)
        assertFalse(persistence.hasEnabledBackgroundAutoOptIn())

        persistence.saveConsent("euterpe", "0.0.1", "hash-a", perms, 300)
        persistence.setBackgroundAutoOptIn("euterpe", true)
        assertFalse("disabled plugin is not eligible", persistence.hasEnabledBackgroundAutoOptIn())

        persistence.setEnabled("euterpe", true)
        assertTrue("enabled + auto opt-in + consent is eligible", persistence.hasEnabledBackgroundAutoOptIn())

        persistence.setBackgroundAutoOptIn("euterpe", false)
        assertFalse(persistence.hasEnabledBackgroundAutoOptIn())

        persistence.setBackgroundAutoOptIn("euterpe", true)
        persistence.clearConsent("euterpe")
        assertFalse("cleared consent clears auto and eligibility", persistence.hasEnabledBackgroundAutoOptIn())
    }

    @Test
    fun rawSettingAndPluginMemoryPersistPerPluginAndClearOnDelete() {
        val store = MemoryStore()
        val persistence = PluginPersistenceStore(store)
        val schema = PluginUiSchema(
            title = "Synthetic",
            settings = mapOf(
                "poll_minutes" to PluginUiField(
                    type = "dropdown",
                    label = "Poll",
                    options = listOf("1 min", "5 min", "10 min"),
                    default = JsonPrimitive("5 min"),
                    persistent = true
                )
            )
        )
        persistence.save("custom.euterpe", schema, mapOf("poll_minutes" to JsonPrimitive("10 min")))
        assertEquals("10 min", (persistence.loadRawValue("custom.euterpe", "poll_minutes") as JsonPrimitive).content)
        assertTrue(persistence.saveMemory("euterpe", "last_listened_at_ms", JsonPrimitive(1700000000000L)))
        assertEquals(1700000000000L, (persistence.retrieveMemory("euterpe", "last_listened_at_ms") as JsonPrimitive).content.toLong())
        assertTrue(persistence.saveMemory("other", "last_listened_at_ms", JsonPrimitive(42L)))
        assertEquals(1700000000000L, (persistence.retrieveMemory("euterpe", "last_listened_at_ms") as JsonPrimitive).content.toLong())
        assertFalse(persistence.saveMemory("euterpe", "bad key!", JsonPrimitive(1)))
        assertFalse(persistence.saveMemory("euterpe", "huge", JsonPrimitive("x".repeat(20_000))))
        assertFalse(persistence.saveMemory("euterpe", "../bad", JsonPrimitive(1)))
        persistence.clearPluginState("euterpe", "custom.euterpe")
        assertTrue(persistence.retrieveMemory("euterpe", "last_listened_at_ms") == null)
        assertEquals(42L, (persistence.retrieveMemory("other", "last_listened_at_ms") as JsonPrimitive).content.toLong())
    }
}
