package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.AppForegroundState
import dev.animeshvarma.aetherion.media.NowPlayingState
import dev.animeshvarma.aetherion.network.ExternalJsonClient
import dev.animeshvarma.aetherion.network.ExternalJsonHttpResponse
import dev.animeshvarma.aetherion.network.ExternalJsonTransport
import dev.animeshvarma.aetherion.network.ExternalTextClient
import dev.animeshvarma.aetherion.network.models.HighlightsTrayResponse
import dev.animeshvarma.aetherion.network.models.ProfileUserDetail
import dev.animeshvarma.aetherion.network.models.UserFeedResponse
import dev.animeshvarma.aetherion.network.models.UserProfileResponse
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesApi
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesGraphQlHttpResult
import dev.animeshvarma.aetherion.notes.NotesGraphQlTransport
import dev.animeshvarma.aetherion.notes.NotesPickerClient
import dev.animeshvarma.aetherion.notes.NotesPickerTransport
import dev.animeshvarma.aetherion.notes.PickerHttpResponse
import dev.animeshvarma.aetherion.profile.ProfileViewClient
import dev.animeshvarma.aetherion.profile.ProfileViewTransport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class PluginActionScopeEnforcementTest {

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

    private class FakeExternalTransport : ExternalJsonTransport {
        val urls = mutableListOf<String>()
        override suspend fun get(url: String): ExternalJsonHttpResponse {
            urls += url
            return ExternalJsonHttpResponse(200, """{"ok":true}""")
        }
    }

    private class FakeProfileTransport : ProfileViewTransport {
        val calls = mutableListOf<String>()
        override suspend fun usernameInfo(username: String): Response<UserProfileResponse> {
            calls += "usernameInfo"
            return Response.success(
                UserProfileResponse(
                    user = ProfileUserDetail(
                        pk = 12345678901L,
                        pk_id = "12345678901",
                        username = username,
                        full_name = "Synthetic User",
                        biography = "Synthetic bio",
                        follower_count = 1,
                        following_count = 2,
                        media_count = 0
                    ),
                    status = "ok"
                )
            )
        }

        override suspend fun highlightsTray(userId: String): Response<HighlightsTrayResponse> {
            calls += "highlightsTray"
            return Response.success(HighlightsTrayResponse(tray = emptyList(), status = "ok"))
        }

        override suspend fun userInfo(userId: String): Response<UserProfileResponse> {
            calls += "userInfo"
            return Response.success(UserProfileResponse(user = null, status = "ok"))
        }

        override suspend fun userFeed(userId: String): Response<UserFeedResponse> {
            calls += "userFeed"
            return Response.success(UserFeedResponse(items = emptyList(), status = "ok"))
        }
    }

    private class FakeNotesTransport : NotesGraphQlTransport {
        val calls = mutableListOf<String>()
        override suspend fun post(
            friendlyName: String,
            rootField: String,
            docId: String,
            variablesJson: String,
            clientEndpoint: String?
        ): NotesGraphQlHttpResult {
            calls += friendlyName
            return when (friendlyName) {
                NotesApi.Operations.CREATE_ITEM -> NotesGraphQlHttpResult(200, createSuccessBody())
                NotesApi.Operations.DELETE_ITEM -> NotesGraphQlHttpResult(
                    200,
                    """{"data":{"xdt_delete_inbox_tray_item":null}}"""
                )
                else -> NotesGraphQlHttpResult(200, emptyTrayBody())
            }
        }

        private fun emptyTrayBody(): String =
            """{"data":{"xdt_get_inbox_tray_items":{"inbox_tray_items":[],"inbox_tray_metadata":null}}}"""

        private fun createSuccessBody(): String = """
            {
              "data": {
                "xdt_create_inbox_tray_item": {
                  "inbox_tray_item": {
                    "inbox_tray_item_type": "note",
                    "inbox_tray_item_id": "item-synthetic-1",
                    "note_dict": {
                      "note_id": "item-synthetic-1",
                      "text": "synthetic text",
                      "note_style": 0,
                      "audience": 0,
                      "author_id": "1001",
                      "created_at": 1999913600,
                      "expires_at": 2000000000,
                      "note_response_info": {"music_note_response_info": null}
                    },
                    "is_sparse_item": false
                  },
                  "inbox_tray_metadata": null,
                  "success": true,
                  "exception_message": null,
                  "exception_cause": null
                }
              }
            }
        """.trimIndent()
    }

    private class FakePickerTransport : NotesPickerTransport {
        override suspend fun musicBrowser(uuid: String, browseSessionId: String) =
            PickerHttpResponse(500, "")

        override suspend fun musicSearchV2(
            product: String,
            uuid: String,
            browseSessionId: String,
            query: String,
            searchSessionId: String
        ) = PickerHttpResponse(
            200,
            """
            {
              "alacorn_session_id": "alacorn-synthetic",
              "items": [{
                "track": {
                  "audio_asset_id": "asset-1",
                  "audio_cluster_id": "cluster-1",
                  "title": "Synthetic Song",
                  "display_artist": "Synthetic Artist",
                  "highlight_start_times_in_ms": [1500]
                }
              }]
            }
            """.trimIndent()
        )

        override suspend fun placeSearch(variablesJson: String) = PickerHttpResponse(500, "")

        override suspend fun gifSearch(requestSurface: String, query: String, mediaTypes: String) =
            PickerHttpResponse(500, "")

        override suspend fun closeFriendsMembers(
            isListCreation: String,
            paginationEnabled: String,
            pageSize: String
        ) = PickerHttpResponse(500, "")
    }

    private class Harness(foreground: Boolean) {
        val externalTransport = FakeExternalTransport()
        val profileTransport = FakeProfileTransport()
        val notesTransport = FakeNotesTransport()
        val logs = mutableListOf<String>()
        val foregroundState = AppForegroundState(initial = foreground)
        private val persistence = PluginPersistenceStore(MemoryStore())
        val dispatcher: PluginActionDispatcher

        init {
            val notesClient = NotesClient(
                transport = notesTransport,
                selfUserIdProvider = { "1001" },
                selfUsernameProvider = { "synthetic_user" }
            ).also { it.rememberOwnNoteId("item-synthetic-1") }
            val picker = NotesPickerClient(
                transport = FakePickerTransport(),
                deviceIdProvider = { "device-synthetic" },
                newBrowseSessionId = { "browse-synthetic" },
                newSearchSessionId = { "search-synthetic" }
            )
            dispatcher = PluginActionDispatcher(
                handler = NotesActionHandler(notesClient),
                profileClient = ProfileViewClient(profileTransport),
                notesPickerClient = picker,
                externalJsonClient = ExternalJsonClient(externalTransport),
                externalTextClient = ExternalTextClient(externalTransport),
                nowPlayingState = NowPlayingState(),
                logSink = { logs += it },
                foregroundState = foregroundState,
                persistenceStore = persistence
            )
        }
    }

    private fun request(action: String, payload: Map<String, String> = emptyMap()) =
        PluginActionRequest(
            requestId = "req-$action",
            action = action,
            actionType = "WRITE",
            priority = "STANDARD",
            payload = JsonObject(payload.mapValues { JsonPrimitive(it.value) })
        )

    private data class ScopeCase(
        val action: String,
        val payload: Map<String, String> = emptyMap(),
        val allowedPermissions: PluginPermissions,
        val deniedPermissions: PluginPermissions,
        val approval: PluginRunApproval = PluginRunApproval.None
    )

    private val allScopes = listOf(
        "profile.read",
        "media.read",
        "notes.read",
        "notes.create",
        "notes.delete"
    )

    private fun scoped(name: String) = PluginPermissions(actions = listOf(name), noStep = true)

    private fun withoutScope(name: String) = PluginPermissions(
        actions = allScopes.filter { it != name },
        networkDomains = listOf("other.example.com"),
        storage = name == "profile.read",
        noStep = true
    )

    private val actionCases: List<ScopeCase> = listOf(
        ScopeCase(
            action = PluginActionDispatcher.ACTION_PROFILE_GET,
            payload = mapOf("username" to "synthetic_user"),
            allowedPermissions = scoped("profile.read"),
            deniedPermissions = withoutScope("profile.read")
        ),
        ScopeCase(
            action = PluginActionDispatcher.ACTION_INFO_PROFILE_ID,
            payload = mapOf("username" to "synthetic_user"),
            allowedPermissions = scoped("profile.read"),
            deniedPermissions = withoutScope("profile.read")
        ),
        ScopeCase(
            action = PluginActionDispatcher.ACTION_MEDIA_NOW_PLAYING,
            allowedPermissions = scoped("media.read"),
            deniedPermissions = withoutScope("media.read")
        ),
        ScopeCase(
            action = "notes.parse",
            payload = mapOf("scope" to "profile", "target_user_id" to "1001"),
            allowedPermissions = scoped("notes.read"),
            deniedPermissions = withoutScope("notes.read")
        ),
        ScopeCase(
            action = PluginActionDispatcher.ACTION_NOTES_FIND_MUSIC,
            payload = mapOf("query" to "Synthetic Song"),
            allowedPermissions = scoped("notes.read"),
            deniedPermissions = withoutScope("notes.read")
        ),
        ScopeCase(
            action = "notes.create",
            payload = mapOf("text" to "hello"),
            allowedPermissions = scoped("notes.create"),
            deniedPermissions = withoutScope("notes.create"),
            approval = PluginRunApproval.PerRunApproved
        ),
        ScopeCase(
            action = "notes.delete",
            payload = mapOf("note_id" to "item-synthetic-1"),
            allowedPermissions = scoped("notes.delete"),
            deniedPermissions = withoutScope("notes.delete"),
            approval = PluginRunApproval.PerRunApproved
        ),
        ScopeCase(
            action = PluginActionDispatcher.ACTION_NET_GET_JSON,
            payload = mapOf("url" to "https://api.example.com/data"),
            allowedPermissions = PluginPermissions(
                networkDomains = listOf("api.example.com"),
                noStep = true
            ),
            deniedPermissions = PluginPermissions(
                actions = allScopes,
                networkDomains = listOf("other.example.com"),
                storage = true,
                noStep = true
            )
        ),
        ScopeCase(
            action = PluginActionDispatcher.ACTION_NET_GET_TEXT,
            payload = mapOf("url" to "https://feed.example.com/user"),
            allowedPermissions = PluginPermissions(
                networkDomains = listOf("feed.example.com"),
                noStep = true
            ),
            deniedPermissions = PluginPermissions(
                actions = allScopes,
                networkDomains = listOf("other.example.com"),
                storage = true,
                noStep = true
            )
        ),
        ScopeCase(
            action = PluginActionDispatcher.ACTION_MEMORY_SAVE,
            payload = mapOf("key" to "synthetic_key", "value" to "synthetic_value"),
            allowedPermissions = PluginPermissions(storage = true, noStep = true),
            deniedPermissions = PluginPermissions(
                actions = allScopes,
                networkDomains = listOf("other.example.com"),
                storage = false,
                noStep = true
            )
        ),
        ScopeCase(
            action = PluginActionDispatcher.ACTION_MEMORY_RETRIEVE,
            payload = mapOf("key" to "synthetic_key"),
            allowedPermissions = PluginPermissions(storage = true, noStep = true),
            deniedPermissions = PluginPermissions(
                actions = allScopes,
                networkDomains = listOf("other.example.com"),
                storage = false,
                noStep = true
            )
        ),
        ScopeCase(
            action = PluginActionDispatcher.ACTION_LOG_INFO,
            payload = mapOf("message" to "synthetic status"),
            allowedPermissions = PluginPermissions(noStep = true),
            deniedPermissions = PluginPermissions(noStep = true)
        ),
        ScopeCase(
            action = PluginActionDispatcher.ACTION_LOG_ERROR,
            payload = mapOf("message" to "synthetic error"),
            allowedPermissions = PluginPermissions(noStep = true),
            deniedPermissions = PluginPermissions(noStep = true)
        )
    )

    @Test
    fun everySupportedHostActionIsAllowedWithItsScopeAndDeniedWithoutIt() = runBlocking {
        // Local log actions intentionally need no declared scope; every other supported action
        // is checked against its required scope (or exact network host for net actions).
        assertEquals(11, PluginActionDispatcher.SUPPORTED_HOST_ACTIONS.size)
        assertEquals(
            PluginActionDispatcher.SUPPORTED_HOST_ACTIONS + PluginActionDispatcher.LOCAL_LOG_ACTIONS,
            actionCases.map { it.action }.toSet()
        )
        for (case in actionCases) {
            val allowedHarness = Harness(foreground = true)
            val allowed = allowedHarness.dispatcher.handle(
                request(case.action, case.payload),
                permissions = case.allowedPermissions,
                approval = case.approval,
                pluginId = "euterpe"
            )
            assertEquals(
                "allowed ${case.action}: $allowed",
                "SUCCESS",
                allowed.getValue("status").jsonPrimitive.content
            )

            if (case.action in PluginActionDispatcher.LOCAL_LOG_ACTIONS) {
                // Logs are local-only, scope-free and never reach plugin handler clients.
                assertTrue(allowedHarness.logs.isNotEmpty())
                assertTrue(allowedHarness.externalTransport.urls.isEmpty())
                assertTrue(allowedHarness.profileTransport.calls.isEmpty())
                assertTrue(allowedHarness.notesTransport.calls.isEmpty())
                continue
            }

            val deniedHarness = Harness(foreground = true)
            val denied = deniedHarness.dispatcher.handle(
                request(case.action, case.payload),
                permissions = case.deniedPermissions,
                approval = case.approval,
                pluginId = "euterpe"
            )
            assertEquals(
                "denied ${case.action}",
                "FAILED",
                denied.getValue("status").jsonPrimitive.content
            )
            assertEquals(
                "denied ${case.action}",
                PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
                denied.getValue("error_message").jsonPrimitive.content
            )
            assertTrue(deniedHarness.externalTransport.urls.isEmpty())
            assertTrue(deniedHarness.profileTransport.calls.isEmpty())
            assertTrue(deniedHarness.notesTransport.calls.isEmpty())
        }
    }

    @Test
    fun notesWritesRequireBothScopeAndExplicitPerRunApproval() = runBlocking {
        for ((action, payload) in listOf(
            "notes.create" to mapOf("text" to "hello"),
            "notes.delete" to mapOf("note_id" to "item-synthetic-1")
        )) {
            val scope = if (action == "notes.create") "notes.create" else "notes.delete"
            val noApproval = Harness(foreground = true).dispatcher.handle(
                request(action, payload),
                permissions = scoped(scope),
                approval = PluginRunApproval.None,
                pluginId = "euterpe"
            )
            assertEquals("FAILED", noApproval.getValue("status").jsonPrimitive.content)
            assertTrue(
                noApproval.getValue("error_message").jsonPrimitive.content
                    .contains("approval", ignoreCase = true)
            )

            val deniedApproval = Harness(foreground = true).dispatcher.handle(
                request(action, payload),
                permissions = scoped(scope),
                approval = PluginRunApproval(approved = false),
                pluginId = "euterpe"
            )
            assertEquals("FAILED", deniedApproval.getValue("status").jsonPrimitive.content)

            val noScope = Harness(foreground = true).dispatcher.handle(
                request(action, payload),
                permissions = withoutScope(scope),
                approval = PluginRunApproval.PerRunApproved,
                pluginId = "euterpe"
            )
            assertEquals(
                PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
                noScope.getValue("error_message").jsonPrimitive.content
            )
        }
    }

    @Test
    fun foregroundGateAppliesToEveryHostActionAndCanBeDisabledOnlyByBackgroundWork() = runBlocking {
        val background = Harness(foreground = false)
        val foregroundOnlyRequest = request(
            "notes.parse",
            mapOf("scope" to "profile", "target_user_id" to "1001")
        )
        val denied = background.dispatcher.handle(
            foregroundOnlyRequest,
            permissions = PluginPermissions(actions = listOf("notes.read"), noStep = true),
            pluginId = "euterpe"
        )
        assertEquals(
            PluginActionDispatcher.FOREGROUND_ONLY_MESSAGE,
            denied.getValue("error_message").jsonPrimitive.content
        )
        assertTrue(background.notesTransport.calls.isEmpty())

        val backgroundAllowed = background.dispatcher.handle(
            foregroundOnlyRequest,
            permissions = PluginPermissions(
                actions = listOf("notes.read"),
                backgroundWork = true,
                noStep = true
            ),
            pluginId = "euterpe"
        )
        assertEquals("SUCCESS", backgroundAllowed.getValue("status").jsonPrimitive.content)
        assertTrue(background.notesTransport.calls.isNotEmpty())

        // Logs are foreground-gated too but never scope-gated.
        val logRequest = request(PluginActionDispatcher.ACTION_LOG_INFO, mapOf("message" to "bg"))
        val logDenied = background.dispatcher.handle(
            logRequest,
            permissions = PluginPermissions(),
            pluginId = "euterpe"
        )
        assertEquals(
            PluginActionDispatcher.FOREGROUND_ONLY_MESSAGE,
            logDenied.getValue("error_message").jsonPrimitive.content
        )
        val logAllowed = background.dispatcher.handle(
            logRequest,
            permissions = PluginPermissions(backgroundWork = true),
            pluginId = "euterpe"
        )
        assertEquals("SUCCESS", logAllowed.getValue("status").jsonPrimitive.content)
    }

    @Test
    fun unsupportedActionsAlwaysFailClosedEvenWithAllScopesAndApproval() = runBlocking {
        val unsupported = listOf(
            "profile.follow",
            "account.block",
            "feed.scroll",
            "misc.safely_stop",
            "notes.unsupported_mutation",
            "",
            "Notes.Create"
        )
        for (action in unsupported) {
            val harness = Harness(foreground = true)
            val response = harness.dispatcher.handle(
                request(action, mapOf("text" to "synthetic")),
                permissions = PluginPermissions(
                    actions = allScopes,
                    networkDomains = listOf("api.example.com"),
                    storage = true,
                    backgroundWork = true,
                    noStep = true
                ),
                approval = PluginRunApproval.PerRunApproved,
                pluginId = "euterpe"
            )
            assertEquals("FAILED", response.getValue("status").jsonPrimitive.content)
            assertEquals(
                PluginActionDispatcher.UNSUPPORTED_ACTION_MESSAGE,
                response.getValue("error_message").jsonPrimitive.content
            )
            assertFalse(response.toString().contains("synthetic"))
            assertTrue(harness.externalTransport.urls.isEmpty())
            assertTrue(harness.notesTransport.calls.isEmpty())
            assertTrue(harness.profileTransport.calls.isEmpty())
        }
    }
}
