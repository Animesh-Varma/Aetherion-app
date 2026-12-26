package dev.animeshvarma.aetherion.network.interceptors

import dev.animeshvarma.aetherion.util.Constants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignatureInterceptorPolicyTest {

    @Test
    fun apiHostScopeExcludesCdnAndThirdPartyHosts() {
        assertTrue(SignatureInterceptor.isInstagramApiHost("i.instagram.com"))
        assertTrue(SignatureInterceptor.isInstagramApiHost("b.i.instagram.com"))
        assertTrue(SignatureInterceptor.isInstagramApiHost("graph.instagram.com"))
        assertTrue(SignatureInterceptor.isInstagramApiHost("www.instagram.com"))
        assertTrue(!SignatureInterceptor.isInstagramApiHost("scontent.cdninstagram.com"))
        assertTrue(!SignatureInterceptor.isInstagramApiHost("instagram.fbcdn.net"))
        assertTrue(!SignatureInterceptor.isInstagramApiHost("example.com"))
    }

    @Test
    fun prismHeadersUseV460LoggedOutState() {
        val values = SignatureInterceptor.prismHeaderValues()
        assertEquals("INDIGO_PRIMARY_BORDERED_SECONDARY", values["x-bloks-prism-button-version"])
        assertEquals("true", values["x-bloks-prism-colors-enabled"])
        assertEquals("true", values["x-bloks-prism-extended-palette-gray"])
        assertEquals("true", values["x-bloks-prism-extended-palette-indigo"])
        assertEquals("true", values["x-bloks-prism-extended-palette-polish-enabled"])
        assertEquals("true", values["x-bloks-prism-extended-palette-red"])
        assertEquals("true", values["x-bloks-prism-extended-palette-rest-of-colors"])
        assertEquals("true", values["x-bloks-prism-font-enabled"])
        assertEquals("1", values["x-bloks-prism-indigo-link-version"])
    }

    @Test
    fun directFlowClientEndpointsMatchCapturedStages() {
        assertEquals(
            Constants.SETTINGS_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/bloks/apps/com.bloks.www.caa.login.oxygen_preloads_terms_of_service/"
            )
        )
        assertEquals(
            Constants.OXYGEN_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/attestation/create_android_keystore/"
            )
        )
        assertEquals(
            "unknown",
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/attestation/upload_android_keystore_key/"
            )
        )
        assertEquals(
            Constants.OXYGEN_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/bloks/async_action/com.bloks.www.bloks.caa.login.process_client_data_and_redirect/"
            )
        )
        assertEquals(
            Constants.OXYGEN_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/bloks/async_action/com.bloks.www.bloks.caa.login.log_profiles_ats/"
            )
        )
        assertEquals(
            Constants.OXYGEN_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/bloks/async_action/com.bloks.www.bloks.caa.login.badge_fetch/"
            )
        )
        assertEquals(
            Constants.LOGIN_HOMEPAGE_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/bloks/apps/com.bloks.www.caa.login.login_homepage/"
            )
        )
        assertEquals(
            Constants.LOGIN_HOMEPAGE_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/bloks/async_action/com.bloks.www.caa.login.oauth.token.fetch.async/"
            )
        )
        assertEquals(
            Constants.LOGIN_HOMEPAGE_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/bloks/async_action/com.bloks.www.bloks.caa.login.async.send_login_request/"
            )
        )
        assertNull(SignatureInterceptor.clientEndpointFor("/api/v1/accounts/current_user/"))
    }

    @Test
    fun warmUpClientEndpointsMatchCapturedScreens() {
        assertEquals(
            Constants.DIRECT_INBOX_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor("/api/v1/feed/get_latest_reel_media/")
        )
        assertEquals(
            "unknown",
            SignatureInterceptor.clientEndpointFor("/api/v1/feed/reels_tray/")
        )
        assertEquals(
            "unknown",
            SignatureInterceptor.clientEndpointFor("/api/v1/feed/timeline/")
        )
        assertEquals(
            Constants.FEED_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor("/api/v1/direct_v2/icebreakers/get/")
        )
        assertEquals(
            Constants.FEED_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/direct_v2/async_get_pending_requests_preview/"
            )
        )
        assertEquals(
            Constants.FEED_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor("/api/v1/news/inbox/")
        )
        assertEquals(
            Constants.NOTES_CREATION_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor("/api/v1/music/notes_audio_browser/")
        )
        assertEquals(
            Constants.GIF_PICKER_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/creatives/story_media_search_keyed_format/"
            )
        )
        assertEquals(
            Constants.NOTES_CREATION_CLIENT_ENDPOINT,
            SignatureInterceptor.clientEndpointFor(
                "/api/v1/stories/private_stories/members/"
            )
        )
    }

    @Test
    fun graphqlRequestsNeverCarryWwwClaim() {
        org.junit.Assert.assertFalse(SignatureInterceptor.shouldSendWwwClaim(isGraphQl = true))
        org.junit.Assert.assertTrue(SignatureInterceptor.shouldSendWwwClaim(isGraphQl = false))
    }

    @Test
    fun restFormContentTypeGetsCharsetWhileGraphqlStaysBare() {
        val bare = "application/x-www-form-urlencoded"
        assertEquals(
            SignatureInterceptor.FORM,
            SignatureInterceptor.formContentTypeFor(
                "/api/v1/bloks/async_action/com.bloks.www.bloks.caa.login.async.send_login_request/",
                bare
            )
        )
        assertEquals(
            SignatureInterceptor.FORM,
            SignatureInterceptor.formContentTypeFor("/api/v1/attestation/create_android_keystore/", bare)
        )
        assertEquals(
            SignatureInterceptor.FORM,
            SignatureInterceptor.formContentTypeFor("/api/v1/bloks/async_action/x/", null)
        )
        assertNull(
            SignatureInterceptor.formContentTypeFor("/graphql_www", bare)
        )
        assertNull(
            SignatureInterceptor.formContentTypeFor("/api/v1/wwwgraphql/ig/query/", bare)
        )
        assertNull(
            SignatureInterceptor.formContentTypeFor(
                "/api/v1/bloks/async_action/x/",
                SignatureInterceptor.FORM
            )
        )
        assertNull(
            SignatureInterceptor.formContentTypeFor(
                "/api/v1/bloks/async_action/x/",
                "application/json"
            )
        )
    }

    @Test
    fun friendlyNamesMatchCapturePaths() {
        assertEquals(
            "IgApi: attestation/create_android_keystore/",
            SignatureInterceptor.friendlyNameFor("/api/v1/attestation/create_android_keystore/")
        )
        assertEquals(
            "IgApi: attestation/upload_android_keystore_key/",
            SignatureInterceptor.friendlyNameFor("/api/v1/attestation/upload_android_keystore_key/")
        )
        assertEquals(
            "IgApi: bloks/async_action/com.bloks.www.bloks.caa.login.log_profiles_ats/",
            SignatureInterceptor.friendlyNameFor(
                "/api/v1/bloks/async_action/com.bloks.www.bloks.caa.login.log_profiles_ats/"
            )
        )
        assertEquals(
            "IgApi: bloks/async_action/com.bloks.www.bloks.caa.login.badge_fetch/",
            SignatureInterceptor.friendlyNameFor(
                "/api/v1/bloks/async_action/com.bloks.www.bloks.caa.login.badge_fetch/"
            )
        )
        assertEquals(
            "IgApi: bloks/apps/com.bloks.www.caa.login.login_homepage/",
            SignatureInterceptor.friendlyNameFor(
                "/api/v1/bloks/apps/com.bloks.www.caa.login.login_homepage/"
            )
        )
        assertEquals(
            "IgApi: launcher/mobileconfig/sessionless",
            SignatureInterceptor.friendlyNameFor("/api/v1/launcher/mobileconfig/")
        )
        assertNull(SignatureInterceptor.clientEndpointFor("/api/v1/launcher/mobileconfig/"))
        assertEquals(
            "IgApi: bloks/async_action/com.bloks.www.bloks.caa.login.async.send_login_request/",
            SignatureInterceptor.friendlyNameFor(
                "/api/v1/bloks/async_action/com.bloks.www.bloks.caa.login.async.send_login_request/"
            )
        )
        assertTrue(
            SignatureInterceptor.friendlyNameFor(
                "/api/v1/bloks/apps/com.bloks.www.caa.login.oxygen_preloads_terms_of_service/"
            ).endsWith("oxygen_preloads_terms_of_service/")
        )
    }
}
