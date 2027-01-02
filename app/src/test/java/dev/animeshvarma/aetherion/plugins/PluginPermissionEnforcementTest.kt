package dev.animeshvarma.aetherion.plugins

import dev.animeshvarma.aetherion.AppForegroundState
import dev.animeshvarma.aetherion.network.ExternalJsonClient
import dev.animeshvarma.aetherion.network.ExternalJsonHttpResponse
import dev.animeshvarma.aetherion.network.ExternalJsonTransport
import dev.animeshvarma.aetherion.network.ExternalTextClient
import dev.animeshvarma.aetherion.notes.NotesActionHandler
import dev.animeshvarma.aetherion.notes.NotesClient
import dev.animeshvarma.aetherion.notes.NotesGraphQlHttpResult
import dev.animeshvarma.aetherion.notes.NotesGraphQlTransport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginPermissionEnforcementTest {

    private class NoopNotesTransport : NotesGraphQlTransport {
        override suspend fun post(
            friendlyName: String,
            rootField: String,
            docId: String,
            variablesJson: String,
            clientEndpoint: String?
        ): NotesGraphQlHttpResult = NotesGraphQlHttpResult(200, """{"data":{}}""")
    }

    private class FakeExternalTransport : ExternalJsonTransport {
        val urls = mutableListOf<String>()
        override suspend fun get(url: String): ExternalJsonHttpResponse {
            urls += url
            return ExternalJsonHttpResponse(200, """{"ok":true}""")
        }
    }

    private fun dispatcher(
        network: FakeExternalTransport = FakeExternalTransport(),
        foregroundState: AppForegroundState = AppForegroundState(initial = true)
    ): PluginActionDispatcher {
        val client = NotesClient(
            transport = NoopNotesTransport(),
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        return PluginActionDispatcher(
            handler = NotesActionHandler(client),
            externalJsonClient = ExternalJsonClient(network),
            logSink = {},
            foregroundState = foregroundState
        )
    }

    private fun request(action: String, payload: JsonObject = JsonObject(emptyMap())) =
        PluginActionRequest(
            requestId = "req-1",
            action = action,
            actionType = "WRITE",
            priority = "STANDARD",
            payload = payload
        )

    @Test
    fun undeclaredActionScopeIsRejectedBeforeHandler() = runBlocking {
        val create = request(
            "notes.create",
            JsonObject(mapOf("text" to JsonPrimitive("hello")))
        )
        val denied = dispatcher().handle(
            create,
            approval = PluginRunApproval.PerRunApproved,
            permissions = PluginPermissions(actions = listOf("profile.read"))
        )
        assertEquals("FAILED", denied.getValue("status").jsonPrimitive.content)
        assertEquals(
            PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
            denied.getValue("error_message").jsonPrimitive.content
        )
    }

    @Test
    fun declaredActionScopeStillRequiresPerRunApproval() = runBlocking {
        val create = request(
            "notes.create",
            JsonObject(mapOf("text" to JsonPrimitive("hello")))
        )
        val permissions = PluginPermissions(actions = listOf("notes.create"))
        val noApproval = dispatcher().handle(create, permissions = permissions)
        assertEquals("FAILED", noApproval.getValue("status").jsonPrimitive.content)
        assertTrue(
            noApproval.getValue("error_message").jsonPrimitive.content
                .contains("approval", ignoreCase = true)
        )
    }

    @Test
    fun networkDomainMustBeDeclaredAndExact() = runBlocking {
        val transport = FakeExternalTransport()
        val url = "https://ws.audioscrobbler.com/2.0/?method=user.getrecenttracks"
        val request = request(
            PluginActionDispatcher.ACTION_NET_GET_JSON,
            JsonObject(mapOf("url" to JsonPrimitive(url)))
        )
        val allowed = dispatcher(transport).handle(
            request,
            permissions = PluginPermissions(networkDomains = listOf("ws.audioscrobbler.com"))
        )
        assertEquals("SUCCESS", allowed.getValue("status").jsonPrimitive.content)
        assertEquals(1, transport.urls.size)

        val deniedTransport = FakeExternalTransport()
        val denied = dispatcher(deniedTransport).handle(
            request,
            permissions = PluginPermissions(networkDomains = listOf("example.com"))
        )
        assertEquals(
            PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
            denied.getValue("error_message").jsonPrimitive.content
        )
        assertTrue(deniedTransport.urls.isEmpty())

        val httpRequest = request(
            PluginActionDispatcher.ACTION_NET_GET_JSON,
            JsonObject(mapOf("url" to JsonPrimitive("http://ws.audioscrobbler.com/2.0/")))
        )
        val deniedHttp = dispatcher().handle(
            httpRequest,
            permissions = PluginPermissions(networkDomains = listOf("ws.audioscrobbler.com"))
        )
        assertFalse(deniedHttp.getValue("status").jsonPrimitive.content == "SUCCESS")
    }

    @Test
    fun emptyPermissionsFailClosedOnScopedActions() = runBlocking {
        val parse = request(
            "notes.parse",
            JsonObject(mapOf("scope" to JsonPrimitive("inbox_tray")))
        )
        val denied = dispatcher().handle(
            parse,
            permissions = PluginPermissions()
        )
        assertEquals("FAILED", denied.getValue("status").jsonPrimitive.content)
        assertEquals(
            PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
            denied.getValue("error_message").jsonPrimitive.content
        )
    }

    @Test
    fun foregroundOnlyPluginIsBlockedWhenAppIsInBackground() = runBlocking {
        val background = AppForegroundState(initial = false)
        val logRequest = request(
            PluginActionDispatcher.ACTION_LOG_INFO,
            JsonObject(mapOf("message" to JsonPrimitive("synthetic status")))
        )
        val denied = dispatcher(foregroundState = background).handle(
            logRequest,
            permissions = PluginPermissions(actions = listOf("profile.read"))
        )
        assertEquals("FAILED", denied.getValue("status").jsonPrimitive.content)
        assertEquals(
            PluginActionDispatcher.FOREGROUND_ONLY_MESSAGE,
            denied.getValue("error_message").jsonPrimitive.content
        )

        background.setForeground(true)
        val allowed = dispatcher(foregroundState = background).handle(
            logRequest,
            permissions = PluginPermissions(actions = listOf("profile.read"))
        )
        assertEquals("SUCCESS", allowed.getValue("status").jsonPrimitive.content)

        background.setForeground(false)
        val backgroundAllowed = dispatcher(foregroundState = background).handle(
            logRequest,
            permissions = PluginPermissions(backgroundWork = true)
        )
        assertEquals("SUCCESS", backgroundAllowed.getValue("status").jsonPrimitive.content)
    }


    @Test
    fun networkHostsAreEnforcedPerPluginAndRejectNonHttpsPortsUserinfoAndWildcards() = runBlocking {
        val jsonTransport = FakeExternalTransport()
        val textTransport = FakeExternalTransport()
        val client = NotesClient(
            transport = NoopNotesTransport(),
            selfUserIdProvider = { "1001" },
            selfUsernameProvider = { "synthetic_user" }
        )
        val dispatcher = PluginActionDispatcher(
            handler = NotesActionHandler(client),
            externalJsonClient = ExternalJsonClient(jsonTransport),
            externalTextClient = ExternalTextClient(textTransport),
            logSink = {},
            foregroundState = AppForegroundState(initial = true)
        )
        val pluginAPermissions = PluginPermissions(
            networkDomains = listOf("api.plugin-a.example")
        )
        val pluginBPermissions = PluginPermissions(
            networkDomains = listOf("api.plugin-b.example")
        )
        fun jsonRequest(url: String) = request(
            PluginActionDispatcher.ACTION_NET_GET_JSON,
            JsonObject(mapOf("url" to JsonPrimitive(url)))
        )

        val aOwn = dispatcher.handle(
            jsonRequest("https://api.plugin-a.example/data"),
            permissions = pluginAPermissions
        )
        assertEquals("SUCCESS", aOwn.getValue("status").jsonPrimitive.content)
        assertEquals(1, jsonTransport.urls.size)

        val aReachesB = dispatcher.handle(
            jsonRequest("https://api.plugin-b.example/data"),
            permissions = pluginAPermissions
        )
        assertEquals(
            PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
            aReachesB.getValue("error_message").jsonPrimitive.content
        )
        assertEquals(1, jsonTransport.urls.size)

        val bOwn = dispatcher.handle(
            jsonRequest("https://api.plugin-b.example/data"),
            permissions = pluginBPermissions
        )
        assertEquals("SUCCESS", bOwn.getValue("status").jsonPrimitive.content)
        assertEquals(2, jsonTransport.urls.size)

        val bReachesA = dispatcher.handle(
            jsonRequest("https://api.plugin-a.example/data"),
            permissions = pluginBPermissions
        )
        assertEquals(
            PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
            bReachesA.getValue("error_message").jsonPrimitive.content
        )
        assertEquals(2, jsonTransport.urls.size)

        val blockedUrls = listOf(
            "https://sub.api.plugin-a.example/data",
            "http://api.plugin-a.example/data",
            "https://api.plugin-a.example:8443/data",
            "https://user:pass@api.plugin-a.example/data",
            "https://api.plugin-a.example.evil.test/data"
        )
        for (url in blockedUrls) {
            val denied = dispatcher.handle(
                jsonRequest(url),
                permissions = pluginAPermissions
            )
            assertEquals("FAILED", denied.getValue("status").jsonPrimitive.content)
            assertEquals(
                PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
                denied.getValue("error_message").jsonPrimitive.content
            )
        }
        assertEquals(2, jsonTransport.urls.size)

        val wildcardPermissions = PluginPermissions(
            networkDomains = listOf("*.plugin-b.example")
        )
        val wildcardDenied = dispatcher.handle(
            jsonRequest("https://sub.api.plugin-b.example/data"),
            permissions = wildcardPermissions
        )
        assertEquals("FAILED", wildcardDenied.getValue("status").jsonPrimitive.content)
        assertEquals(2, jsonTransport.urls.size)

        val textPermissions = PluginPermissions(networkDomains = listOf("lfm.xiffy.nl"))
        val textAllowed = dispatcher.handle(
            request(
                PluginActionDispatcher.ACTION_NET_GET_TEXT,
                JsonObject(mapOf("url" to JsonPrimitive("https://lfm.xiffy.nl/synthetic_user")))
            ),
            permissions = textPermissions
        )
        assertEquals("SUCCESS", textAllowed.getValue("status").jsonPrimitive.content)
        assertEquals(listOf("https://lfm.xiffy.nl/synthetic_user"), textTransport.urls)

        val textDenied = dispatcher.handle(
            request(
                PluginActionDispatcher.ACTION_NET_GET_TEXT,
                JsonObject(mapOf("url" to JsonPrimitive("https://api.plugin-a.example/data")))
            ),
            permissions = textPermissions
        )
        assertEquals("FAILED", textDenied.getValue("status").jsonPrimitive.content)
        assertEquals(1, textTransport.urls.size)

        val invalidScopesWithValidHost = PluginPermissions(
            actions = listOf("notes.unknown"),
            networkDomains = listOf("api.plugin-a.example")
        )
        val invalidDenied = dispatcher.handle(
            jsonRequest("https://api.plugin-a.example/data"),
            permissions = invalidScopesWithValidHost
        )
        assertEquals(
            PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
            invalidDenied.getValue("error_message").jsonPrimitive.content
        )
        assertEquals(2, jsonTransport.urls.size)
    }

    @Test
    fun findMusicRequiresNotesReadScope() = runBlocking {
        val request = request(
            PluginActionDispatcher.ACTION_NOTES_FIND_MUSIC,
            JsonObject(mapOf("query" to JsonPrimitive("Synthetic Song")))
        )
        val denied = dispatcher().handle(
            request,
            permissions = PluginPermissions(actions = listOf("media.read", "notes.create"))
        )
        assertEquals("FAILED", denied.getValue("status").jsonPrimitive.content)
        assertEquals(
            PluginActionDispatcher.ACTION_NOT_PERMITTED_MESSAGE,
            denied.getValue("error_message").jsonPrimitive.content
        )
    }
}
