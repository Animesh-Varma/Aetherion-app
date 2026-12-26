package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.AppForegroundState

import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesActionRequest
import dev.animeshvarma.aetherion.notes.NotesActionRegistry
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesGraphQlHttpResult
import dev.animeshvarma.aetherion.notes.NotesGraphQlTransport
import dev.animeshvarma.aetherion.profile.ProfileViewClient
import dev.animeshvarma.aetherion.profile.ProfileViewTransport
import dev.animeshvarma.aetherion.network.models.ProfileUserDetail
import dev.animeshvarma.aetherion.network.models.UserFeedResponse
import dev.animeshvarma.aetherion.network.models.UserProfileResponse
import dev.animeshvarma.aetherion.network.models.HighlightsTrayResponse
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class ProfileActionsTest {

    private class FakeTransport : ProfileViewTransport {
        override suspend fun usernameInfo(username: String): Response<UserProfileResponse> =
            Response.success(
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

        override suspend fun highlightsTray(userId: String): Response<HighlightsTrayResponse> =
            Response.success(HighlightsTrayResponse(tray = emptyList(), status = "ok"))

        override suspend fun userInfo(userId: String): Response<UserProfileResponse> =
            Response.success(UserProfileResponse(user = null, status = "ok"))

        override suspend fun userFeed(userId: String): Response<UserFeedResponse> =
            Response.success(UserFeedResponse(items = emptyList(), status = "ok"))
    }

    private class FakeNotesTransport : NotesGraphQlTransport {
        var variablesJson: String? = null
        override suspend fun post(
            friendlyName: String,
            rootField: String,
            docId: String,
            variablesJson: String,
            clientEndpoint: String?
        ): NotesGraphQlHttpResult {
            this.variablesJson = variablesJson
            return NotesGraphQlHttpResult(
                200,
                """{"data":{"xdt_get_inbox_tray_items":{"inbox_tray_items":[]}}}"""
            )
        }
    }

    private fun request(
        requestId: String,
        action: String,
        actionType: String,
        payload: JsonObject
    ) = PluginActionRequest(
        requestId = requestId,
        action = action,
        actionType = actionType,
        priority = "STANDARD",
        payload = payload
    )

    private fun notesHandler(usernameResolver: suspend (String) -> String? = { null }): NotesActionHandler {
        val notesClient = NotesClient(
            transport = FakeNotesTransport(),
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        return NotesActionHandler(notesClient, usernameResolver = usernameResolver)
    }

    @Test
    fun profileGetRunsAsAuthoritativeReadWithoutApprovalAndReturnsViewData() = runBlocking {
        val dispatcher = PluginActionDispatcher(
            handler = notesHandler(),
            profileClient = ProfileViewClient(FakeTransport()),
            logSink = {},
            foregroundState = AppForegroundState(initial = true)
        )
        val response = dispatcher.handle(
            request(
                requestId = "req-profile",
                action = "profile.get",
                actionType = "WRITE",
                payload = JsonObject(mapOf("username" to JsonPrimitive("synthetic_user")))
            ),
            approval = PluginRunApproval.None,
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        val profile = response.getValue("data").jsonObject.getValue("profile").jsonObject
        assertEquals("synthetic_user", profile.getValue("username").jsonPrimitive.content)
        assertEquals("Synthetic User", profile.getValue("fullName").jsonPrimitive.content)
        assertEquals("Synthetic bio", profile.getValue("biography").jsonPrimitive.content)
        assertFalse(response.toString().contains("12345678901"))
    }

    @Test
    fun profileGetFailureReturnsSanitizedFixedMessage() = runBlocking {
        val dispatcher = PluginActionDispatcher(
            handler = notesHandler(),
            profileClient = ProfileViewClient(FakeTransport()),
            logSink = {},
            foregroundState = AppForegroundState(initial = true)
        )
        val response = dispatcher.handle(
            request(
                requestId = "req-bad-profile",
                action = "profile.get",
                actionType = "READ",
                payload = JsonObject(mapOf("username" to JsonPrimitive("bad name")))
            ),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", response.getValue("status").jsonPrimitive.content)
        assertEquals(
            "Enter a valid Instagram username.",
            response.getValue("error_message").jsonPrimitive.content
        )
        assertFalse(response.toString().contains("bad name"))
    }

    @Test
    fun profileActionsFailUnsupportedWithoutClient() = runBlocking {
        val dispatcher = PluginActionDispatcher(handler = notesHandler(), logSink = {},
            foregroundState = AppForegroundState(initial = true)
        )
        val response = dispatcher.handle(
            request(
                requestId = "req-no-client",
                action = "profile.get",
                actionType = "READ",
                payload = JsonObject(mapOf("username" to JsonPrimitive("synthetic_user")))
            ),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("FAILED", response.getValue("status").jsonPrimitive.content)
        assertEquals(
            PluginActionDispatcher.UNSUPPORTED_ACTION_MESSAGE,
            response.getValue("error_message").jsonPrimitive.content
        )
    }

    @Test
    fun infoGetProfileIdReturnsNumericIdWithoutLoggingIt() = runBlocking {
        val sink = mutableListOf<String>()
        val dispatcher = PluginActionDispatcher(
            handler = notesHandler(),
            profileClient = ProfileViewClient(FakeTransport()),
            logSink = { sink += it },
            foregroundState = AppForegroundState(initial = true)
        )
        val response = dispatcher.handle(
            request(
                requestId = "req-id",
                action = "info.get_profile_id",
                actionType = "WRITE",
                payload = JsonObject(mapOf("username" to JsonPrimitive("synthetic_user")))
            ),
            permissions = ALL_TEST_PERMISSIONS
        )
        assertEquals("SUCCESS", response.getValue("status").jsonPrimitive.content)
        assertEquals(
            "12345678901",
            response.getValue("data").jsonObject.getValue("profile_id").jsonPrimitive.content
        )
        assertTrue(sink.isEmpty())
    }

    @Test
    fun notesParseUsesUsernameResolverWhenWired() = runBlocking {
        val notesTransport = FakeNotesTransport()
        val notesClient = NotesClient(
            transport = notesTransport,
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        val handler = NotesActionHandler(
            notesClient,
            usernameResolver = { username -> if (username == "synthetic_user") "12345678901" else null }
        )
        val request = NotesActionRequest(
            action = NotesActionRegistry.PARSE,
            payload = JsonObject(
                mapOf(
                    "scope" to JsonPrimitive("profile"),
                    "target_username" to JsonPrimitive("synthetic_user")
                )
            )
        )
        val result = handler.handle(request)
        assertTrue(result.ok)
        val variables = PluginJson.json.parseToJsonElement(notesTransport.variablesJson!!)
            .jsonObject
        assertEquals("12345678901", variables.getValue("user_id").jsonPrimitive.content)
    }
}
