package dev.animeshvarma.aetherion.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.http.GET
import retrofit2.http.POST

class ProfileEndpointPathsTest {

    private val numericId = "12345678901"

    @Test
    fun numericProfileRoutesAreBuiltWithoutBase64Ids() {
        assertEquals("users/$numericId/info/", ProfileEndpointPaths.userInfo(numericId))
        assertEquals(
            "users/synthetic_user/usernameinfo/",
            ProfileEndpointPaths.usernameInfo("synthetic_user")
        )
        assertEquals("users/$numericId/info_stream/", ProfileEndpointPaths.userInfoStream(numericId))
        assertEquals(
            "highlights/$numericId/highlights_tray/",
            ProfileEndpointPaths.highlightsTray(numericId)
        )
        assertEquals("feed/user/$numericId/", ProfileEndpointPaths.userFeed(numericId))
        val built = listOf(
            ProfileEndpointPaths.userInfo(numericId),
            ProfileEndpointPaths.usernameInfo("synthetic_user"),
            ProfileEndpointPaths.userInfoStream(numericId),
            ProfileEndpointPaths.highlightsTray(numericId),
            ProfileEndpointPaths.userFeed(numericId)
        )
        assertTrue(built.none { it.contains("b64") || it.contains("text_feed") })
        assertTrue(built.all { !it.startsWith("/") })
        assertTrue(built.all { it.endsWith("/") })
    }

    @Test
    fun usernamesAreValidatedAndPathSafe() {
        val invalid = listOf(
            "",
            "   ",
            "bad user",
            "user/other",
            "a".repeat(31),
            ".start",
            "end.",
            "two..dots"
        )
        invalid.forEach { value ->
            assertThrows(IllegalArgumentException::class.java) {
                ProfileEndpointPaths.usernameInfo(value)
            }
        }
        assertEquals(
            "users/synthetic_user/usernameinfo/",
            ProfileEndpointPaths.usernameInfo(" synthetic_user ")
        )
    }

    @Test
    fun nonNumericProfileIdsAreRejected() {
        val invalid = listOf(
            "",
            "   ",
            "sample_user",
            "MTIzNDU2Nzg5MDE=",
            "123/456",
            "12345678901/info"
        )
        invalid.forEach { value ->
            assertThrows(IllegalArgumentException::class.java) {
                ProfileEndpointPaths.requireNumericUserId(value)
            }
        }
        assertEquals(numericId, ProfileEndpointPaths.requireNumericUserId(" $numericId "))
    }

    @Test
    fun serviceDeclaresOnlyNumericProfileRoutesAndNoBase64OrTextFeedRoutes() {
        val routes: List<String> = InstagramApiService::class.java.declaredMethods.flatMap { method ->
            val getValue = method.getAnnotation(GET::class.java)?.value.orEmpty()
            val postValue = method.getAnnotation(POST::class.java)?.value.orEmpty()
            listOfNotNull(
                getValue.takeIf { it.isNotBlank() },
                postValue.takeIf { it.isNotBlank() }
            )
        }
        assertTrue(routes.contains(ProfileEndpointPaths.USER_INFO))
        assertTrue(routes.contains(ProfileEndpointPaths.USERNAME_INFO))
        assertTrue(routes.contains(ProfileEndpointPaths.USER_INFO_STREAM))
        assertTrue(routes.contains(ProfileEndpointPaths.HIGHLIGHTS_TRAY))
        assertTrue(routes.contains(ProfileEndpointPaths.USER_FEED))
        assertEquals("users/{user_id}/info/", ProfileEndpointPaths.USER_INFO)
        assertEquals("users/{user_name}/usernameinfo/", ProfileEndpointPaths.USERNAME_INFO)
        assertEquals("users/{user_id}/info_stream/", ProfileEndpointPaths.USER_INFO_STREAM)
        assertEquals("highlights/{user_id}/highlights_tray/", ProfileEndpointPaths.HIGHLIGHTS_TRAY)
        assertEquals("feed/user/{user_id}/", ProfileEndpointPaths.USER_FEED)
        assertFalse(routes.any { it.contains("b64") })
        assertFalse(routes.any { it.contains("text_feed") })
        assertFalse(routes.any { it.contains("user_id_b64") })
    }
}
