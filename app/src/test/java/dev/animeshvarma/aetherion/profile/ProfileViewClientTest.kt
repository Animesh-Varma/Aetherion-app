package dev.animeshvarma.aetherion.profile

import dev.animeshvarma.aetherion.network.models.BioLinkItem
import dev.animeshvarma.aetherion.network.models.HighlightCoverMedia
import dev.animeshvarma.aetherion.network.models.HighlightReelItem
import dev.animeshvarma.aetherion.network.models.HighlightsTrayResponse
import dev.animeshvarma.aetherion.network.models.ImageCandidate
import dev.animeshvarma.aetherion.network.models.ImageVersions2
import dev.animeshvarma.aetherion.network.models.MediaCaption
import dev.animeshvarma.aetherion.network.models.MediaFeedItem
import dev.animeshvarma.aetherion.network.models.ProfileUserDetail
import dev.animeshvarma.aetherion.network.models.UserFeedResponse
import dev.animeshvarma.aetherion.network.models.UserProfileResponse
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class ProfileViewClientTest {

    private inner class FakeProfileTransport(
        var usernameResponse: () -> Response<UserProfileResponse> = {
            Response.success(UserProfileResponse(user = detail(), status = "ok"))
        },
        var infoResponse: () -> Response<UserProfileResponse> = {
            Response.success(UserProfileResponse(user = detail(), status = "ok"))
        },
        var highlightsResponse: () -> Response<HighlightsTrayResponse> = {
            Response.success(HighlightsTrayResponse(tray = listOf(highlight()), status = "ok"))
        },
        var feedResponse: () -> Response<UserFeedResponse> = {
            Response.success(UserFeedResponse(items = listOf(post()), status = "ok"))
        }
    ) : ProfileViewTransport {
        var usernameCalls = 0
        var infoCalls = 0
        var highlightsCalls = 0
        var feedCalls = 0
        var lastUsername: String? = null

        override suspend fun usernameInfo(username: String): Response<UserProfileResponse> {
            usernameCalls++
            lastUsername = username
            return usernameResponse()
        }

        override suspend fun userInfo(userId: String): Response<UserProfileResponse> {
            infoCalls++
            return infoResponse()
        }

        override suspend fun highlightsTray(userId: String): Response<HighlightsTrayResponse> {
            highlightsCalls++
            return highlightsResponse()
        }

        override suspend fun userFeed(userId: String): Response<UserFeedResponse> {
            feedCalls++
            return feedResponse()
        }
    }

    private fun detail(
        biography: String? = "Synthetic bio",
        profilePic: String? = "https://example.invalid/avatar.jpg",
        bioLinks: List<BioLinkItem> = listOf(
            BioLinkItem(link_id = "link-1", url = "https://example.invalid/link", title = "Link")
        )
    ): ProfileUserDetail = ProfileUserDetail(
        pk = 12345678901L,
        pk_id = "12345678901",
        id = "12345678901",
        username = "synthetic_user",
        full_name = "Synthetic User",
        biography = biography,
        external_url = "https://example.invalid/external",
        profile_pic_url = profilePic,
        media_count = 2,
        follower_count = 3,
        following_count = 4,
        is_private = false,
        is_verified = true,
        category = "Synthetic category",
        bio_links = bioLinks
    )

    private fun post(): MediaFeedItem = MediaFeedItem(
        pk = 1L,
        id = "post-1",
        media_type = 1,
        like_count = 5,
        comment_count = 2,
        caption = MediaCaption(text = "Synthetic caption"),
        image_versions2 = ImageVersions2(
            candidates = listOf(ImageCandidate(url = "https://example.invalid/post.jpg"))
        )
    )

    private fun highlight(): HighlightReelItem = HighlightReelItem(
        id = "highlight-1",
        title = "Synthetic highlight",
        cover_media = HighlightCoverMedia(
            cropped_image_version = ImageCandidate(url = "https://example.invalid/highlight.jpg")
        )
    )

    private fun httpError(code: Int): Response<UserProfileResponse> =
        Response.error(code, "{}".toResponseBody("application/json".toMediaType()))

    @Test
    fun fetchMapsSyntheticProfileWithoutInternalId() = runBlocking {
        val transport = FakeProfileTransport()
        val outcome = ProfileViewClient(transport).fetch("  @synthetic_user ")
        assertTrue(outcome is ProfileFetchOutcome.Success)
        val profile = (outcome as ProfileFetchOutcome.Success).profile
        assertEquals("synthetic_user", transport.lastUsername)
        assertEquals("synthetic_user", profile.username)
        assertEquals("Synthetic User", profile.fullName)
        assertEquals("Synthetic bio", profile.biography)
        assertEquals("https://example.invalid/avatar.jpg", profile.avatarUrl)
        assertEquals(2, profile.mediaCount)
        assertEquals(3, profile.followerCount)
        assertEquals(4, profile.followingCount)
        assertFalse(profile.isPrivate)
        assertTrue(profile.isVerified)
        assertEquals("Synthetic category", profile.category)
        assertEquals("https://example.invalid/external", profile.externalUrl)
        assertEquals("Link", profile.bioLinks.single().title)
        assertEquals("https://example.invalid/highlight.jpg", profile.highlights.single().coverUrl)
        assertEquals("Synthetic highlight", profile.highlights.single().title)
        assertEquals(1, profile.posts.size)
        assertEquals("https://example.invalid/post.jpg", profile.posts.single().thumbnailUrl)
        assertEquals("Synthetic caption", profile.posts.single().caption)
        assertEquals(1, transport.usernameCalls)
        assertEquals(1, transport.highlightsCalls)
        assertEquals(1, transport.feedCalls)
        assertEquals(0, transport.infoCalls)
        val encoded = profile.toString()
        assertFalse(encoded.contains("12345678901"))
    }

    @Test
    fun blankBiographyFetchesFullInfoFallback() = runBlocking {
        val transport = FakeProfileTransport(
            usernameResponse = {
                Response.success(
                    UserProfileResponse(
                        user = detail(biography = null, bioLinks = emptyList()),
                        status = "ok"
                    )
                )
            },
            infoResponse = {
                Response.success(
                    UserProfileResponse(
                        user = detail(biography = "Synthetic bio from info", profilePic = null),
                        status = "ok"
                    )
                )
            }
        )
        val outcome = ProfileViewClient(transport).fetch("synthetic_user")
        assertTrue(outcome is ProfileFetchOutcome.Success)
        val profile = (outcome as ProfileFetchOutcome.Success).profile
        assertEquals("Synthetic bio from info", profile.biography)
        assertEquals("https://example.invalid/avatar.jpg", profile.avatarUrl)
        assertEquals(1, transport.infoCalls)
    }

    @Test
    fun invalidUsernamesAreRejectedWithoutNetwork() = runBlocking {
        val transport = FakeProfileTransport()
        val client = ProfileViewClient(transport)
        listOf("", "   ", "@", "bad name", "a".repeat(31), ".start", "end.", "a..b")
            .forEach { username ->
                val outcome = client.fetch(username)
                assertTrue(outcome is ProfileFetchOutcome.Failure)
                assertEquals(
                    ProfileErrorCode.INVALID_USERNAME,
                    (outcome as ProfileFetchOutcome.Failure).error.code
                )
            }
        assertNull(client.resolveUserId("bad name"))
        assertEquals(0, transport.usernameCalls)
    }

    @Test
    fun httpAndNetworkFailuresMapToFixedSafeMessages() = runBlocking {
        val cases = listOf(
            401 to ProfileErrorCode.NOT_LOGGED_IN,
            403 to ProfileErrorCode.CHECKPOINT_REQUIRED,
            404 to ProfileErrorCode.NOT_FOUND,
            429 to ProfileErrorCode.RATE_LIMITED,
            500 to ProfileErrorCode.SERVER_REJECTED
        )
        cases.forEach { (code, expected) ->
            val transport = FakeProfileTransport(usernameResponse = { httpError(code) })
            val outcome = ProfileViewClient(transport).fetch("synthetic_user")
            assertTrue(outcome is ProfileFetchOutcome.Failure)
            val error = (outcome as ProfileFetchOutcome.Failure).error
            assertEquals(expected, error.code)
            assertTrue(error.message.isNotBlank())
            assertFalse(error.message.contains("synthetic_user"))
        }

        val nullUser = FakeProfileTransport(
            usernameResponse = {
                Response.success(UserProfileResponse(user = null, status = "ok"))
            }
        )
        val nullOutcome = ProfileViewClient(nullUser).fetch("synthetic_user")
        assertEquals(
            ProfileErrorCode.NOT_FOUND,
            (nullOutcome as ProfileFetchOutcome.Failure).error.code
        )

        val throwing = object : ProfileViewTransport {
            override suspend fun usernameInfo(username: String): Response<UserProfileResponse> {
                throw IllegalStateException("synthetic network failure")
            }
            override suspend fun userInfo(userId: String): Response<UserProfileResponse> =
                error("unused")
            override suspend fun highlightsTray(userId: String): Response<HighlightsTrayResponse> =
                error("unused")
            override suspend fun userFeed(userId: String): Response<UserFeedResponse> =
                error("unused")
        }
        val network = ProfileViewClient(throwing).fetch("synthetic_user")
        assertEquals(
            ProfileErrorCode.NETWORK_ERROR,
            (network as ProfileFetchOutcome.Failure).error.code
        )
    }

    @Test
    fun resolveUserIdReturnsOnlyNumericIdsAndHandlesFailures() = runBlocking {
        val success = FakeProfileTransport()
        assertEquals("12345678901", ProfileViewClient(success).resolveUserId("@synthetic_user"))

        val nonNumeric = FakeProfileTransport(
            usernameResponse = {
                Response.success(
                    UserProfileResponse(
                        user = ProfileUserDetail(pk_id = "not-numeric", id = "not-numeric"),
                        status = "ok"
                    )
                )
            }
        )
        assertNull(ProfileViewClient(nonNumeric).resolveUserId("synthetic_user"))

        val failure = FakeProfileTransport(usernameResponse = { httpError(429) })
        assertNull(ProfileViewClient(failure).resolveUserId("synthetic_user"))
    }
}
