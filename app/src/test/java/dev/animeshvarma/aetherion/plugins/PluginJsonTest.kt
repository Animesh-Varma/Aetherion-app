package dev.animeshvarma.aetherion.plugins

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
    fun explicitlyPersistentPickerFieldsRemainPersistent() {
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
        assertTrue(normalized.settings.getValue("music").persistent)
        val plain = PluginJson.parseUiSchema(raw.replace("\"music_picker\"", "\"string\""))
        assertTrue(plain.settings.getValue("music").persistent)
        val defaultNotPersistent = PluginJson.parseUiSchema(raw.replace("\"persistent\": true", "\"persistent\": false"))
        assertFalse(defaultNotPersistent.settings.getValue("music").persistent)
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
    fun parseDiscoveredPluginsUsesOnlyModuleAndDeclaredScopes() {
        val raw = """
            [
              {
                "module": "plugins.set_note",
                "title": "Spoofed title",
                "author": "Someone Else",
                "version": "9.9.9",
                "declared_permissions": {
                  "actions": ["notes.create"],
                  "network_domains": [],
                  "storage": true,
                  "secrets": []
                }
              },
              {
                "module": "scripts.bad_prefix",
                "title": "Bad"
              },
              {
                "module": "plugins.set_note",
                "title": "Duplicate"
              },
              {
                "module": "plugins.bad id",
                "title": "Bad id"
              },
              {
                "module": "custom.my_plugin",
                "declared_permissions": {
                  "actions": ["profile.read"],
                  "network_domains": ["WS.AUDIOSCROBBLER.COM"],
                  "storage": false,
                  "secrets": ["api_key"]
                }
              }
            ]
        """.trimIndent()
        val parsed = PluginJson.parseDiscoveredPlugins(raw)
        assertEquals(listOf("plugins.set_note", "custom.my_plugin"), parsed.map { it.module })
        assertEquals(1, parsed.count { it.module == "plugins.set_note" })
        assertEquals(listOf("notes.create"), parsed[0].declaredPermissions?.actions)
        assertEquals(listOf("profile.read"), parsed[1].declaredPermissions?.actions)
        assertEquals(listOf("ws.audioscrobbler.com"), parsed[1].declaredPermissions?.networkDomains)
        assertEquals(listOf("api_key"), parsed[1].declaredPermissions?.secrets)
        assertTrue(PluginJson.parseDiscoveredPlugins("not-json").isEmpty())
    }

    @Test
    fun permissionPolicyAcceptsExactHostsNormalizesLowercaseAndRejectsMalformedValues() {
        val valid = PluginPermissionPolicy.normalizeDomains(
            listOf(
                "lfm.xiffy.nl",
                "WS.Audioscrobbler.com",
                "api.last.fm",
                "sub.domain.example.co.uk",
                "api.last.fm"
            )
        )
        assertEquals(
            listOf(
                "lfm.xiffy.nl",
                "ws.audioscrobbler.com",
                "api.last.fm",
                "sub.domain.example.co.uk"
            ),
            valid
        )
        assertEquals(
            listOf("profile.read", "notes.create"),
            PluginPermissionPolicy.normalizeActions(
                listOf("PROFILE.READ", "profile.read", "notes.create")
            )
        )
        val invalid = listOf(
            "",
            " ",
            " example.com",
            "example.com ",
            "exa mple.com",
            "https://example.com",
            "https://example.com/path",
            "example.com/path",
            "example.com:443",
            "user@example.com",
            "user:pass@example.com",
            "*.example.com",
            "*",
            ".example.com",
            "example.com.",
            "example..com",
            "-example.com",
            "example-.com",
            "exa_mple.com",
            "localhost",
            "127.0.0.1"
        )
        for (domain in invalid) {
            try {
                PluginPermissionPolicy.normalizeDomain(domain)
                fail("Expected rejection for $domain")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().contains("hostname") ||
                    e.message.orEmpty().contains("IP") ||
                    e.message.orEmpty().contains("empty"))
                assertFalse(e.message.orEmpty().contains("secret"))
            }
        }
        for (scope in listOf("", " notes.read", "notes.read ", "notes.unknown", "*")) {
            try {
                PluginPermissionPolicy.normalizeActions(listOf(scope))
                fail("Expected rejection for $scope")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().contains("actions"))
            }
        }
    }

    @Test
    fun permissionsSignatureAndManifestParsingUseCanonicalValidatedPermissions() {
        val upper = PluginPermissions(
            actions = listOf("PROFILE.READ", "profile.read"),
            networkDomains = listOf("WS.Audioscrobbler.com", "ws.audioscrobbler.com")
        )
        val lower = PluginPermissions(
            actions = listOf("profile.read"),
            networkDomains = listOf("ws.audioscrobbler.com")
        )
        assertTrue(upper.isValid())
        assertEquals(lower.normalizedOrNull(), upper.normalizedOrNull())
        assertEquals(lower.signature(), upper.signature())
        assertEquals("profile.read", upper.normalizedOrNull()?.actions?.single())
        assertEquals("ws.audioscrobbler.com", upper.normalizedOrNull()?.networkDomains?.single())

        val invalid = PluginPermissions(networkDomains = listOf("*.example.com"))
        assertFalse(invalid.isValid())
        assertFalse(invalid.signature() == lower.signature())
        assertTrue(invalid.signature().startsWith("invalid|"))

        val raw = """
            {
              "version": 1,
              "plugins": [{
                "id": "tool",
                "module": "custom.tool",
                "title": "Tool",
                "version": "1.0.0",
                "publisher": "Publisher",
                "hash": "abc123",
                "source": "hub",
                "hub_reviewed": true,
                "permissions": {
                  "actions": ["PROFILE.READ", "profile.read"],
                  "network_domains": ["API.Example.com", "api.example.com"]
                }
              }]
            }
        """.trimIndent()
        val parsed = PluginJson.parseManifestFile(raw).plugins.single()
        assertEquals(listOf("profile.read"), parsed.permissions.actions)
        assertEquals(listOf("api.example.com"), parsed.permissions.networkDomains)
        assertTrue(PluginManifestRepository.validManifest(parsed))
        assertFalse(PluginManifestRepository.validManifest(parsed.copy(permissions = invalid)))

        val badManifest = raw.replace("API.Example.com", "*.example.com")
        try {
            PluginJson.parseManifestFile(badManifest)
            fail("Expected invalid manifest permissions rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("manifest permissions"))
        }
    }

    @Test
    fun parseDiscoveredPluginsDropsEntriesWithInvalidDeclaredPermissions() {
        val raw = """
            [
              {
                "module": "custom.good",
                "declared_permissions": {
                  "actions": ["PROFILE.READ"],
                  "network_domains": ["API.Example.com", "api.example.com"],
                  "storage": false,
                  "secrets": []
                }
              },
              {
                "module": "custom.bad_host",
                "declared_permissions": {
                  "actions": ["profile.read"],
                  "network_domains": ["*.example.com"],
                  "storage": false,
                  "secrets": []
                }
              },
              {
                "module": "custom.bad_scope",
                "declared_permissions": {
                  "actions": ["notes.unknown"],
                  "network_domains": [],
                  "storage": false,
                  "secrets": []
                }
              }
            ]
        """.trimIndent()
        val parsed = PluginJson.parseDiscoveredPlugins(raw)
        assertEquals(listOf("custom.good"), parsed.map { it.module })
        assertEquals(listOf("profile.read"), parsed.single().declaredPermissions?.actions)
        assertEquals(listOf("api.example.com"), parsed.single().declaredPermissions?.networkDomains)
    }

    @Test
    fun manifestAndPermissionsExpansionAreAuthoritativeAndDeterministic() {
        val raw = """
            {
              "version": 1,
              "plugins": [
                {
                  "id": "euterpe",
                  "module": "plugins.euterpe",
                  "title": "Euterpe",
                  "version": "1.0.0",
                  "publisher": "Animesh Varma",
                  "description": "Last.fm notes.",
                  "source": "included",
                  "hub_reviewed": false,
                  "action_label": "Update note",
                  "confirm_run": true,
                  "confirm_title": "Update your note?",
                  "confirm_message": "Replaces your note.",
                  "hash": "abc123",
                  "permissions": {
                    "actions": ["notes.read", "notes.create"],
                    "network_domains": ["ws.audioscrobbler.com"],
                    "storage": true,
                    "secrets": ["api_key"],
                    "background_work": false
                  }
                }
              ]
            }
        """.trimIndent()
        val manifest = PluginJson.parseManifestFile(raw).plugins.single()
        assertEquals("Euterpe", manifest.title)
        assertEquals("Animesh Varma", manifest.publisher)
        assertFalse(manifest.hubReviewed)
        assertEquals(listOf("ws.audioscrobbler.com"), manifest.permissions.networkDomains)
        assertTrue(manifest.permissions.storage)
        assertFalse(manifest.permissions.backgroundWork)

        val base = manifest.permissions
        assertFalse(base.expandedFrom(base))
        assertTrue(base.copy(networkDomains = base.networkDomains + "api.last.fm").expandedFrom(base))
        assertTrue(base.copy(secrets = base.secrets + "session").expandedFrom(base))
        assertTrue(base.copy(actions = base.actions + "notes.delete").expandedFrom(base))
        assertTrue(base.copy(storage = true).expandedFrom(base.copy(storage = false)))
        assertTrue(base.copy(backgroundWork = true).expandedFrom(base))
        assertFalse(base.copy(backgroundWork = true).expandedFrom(base.copy(backgroundWork = true)))
    }

    @Test
    fun explicitPickerPersistenceIsPreservedAndOtherFieldsValidate() {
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
        assertTrue(schema.settings.getValue("music").persistent)
        assertTrue(schema.settings.getValue("location").persistent)
        assertTrue(schema.settings.getValue("gif").persistent)
        assertTrue(schema.settings.getValue("style").persistent)
        assertEquals("default", schema.settings.getValue("style").styles?.single()?.id)
    }

}
