package dev.animeshvarma.aetherion.profile

import dev.animeshvarma.aetherion.network.InstagramApiClient
import dev.animeshvarma.aetherion.network.models.HighlightsTrayResponse
import dev.animeshvarma.aetherion.network.models.HighlightReelItem
import dev.animeshvarma.aetherion.network.models.MediaFeedItem
import dev.animeshvarma.aetherion.network.models.ProfileUserDetail
import dev.animeshvarma.aetherion.network.models.UserFeedResponse
import dev.animeshvarma.aetherion.network.models.UserProfileResponse
import kotlinx.coroutines.CancellationException
import retrofit2.Response

enum class ProfileErrorCode {
    INVALID_USERNAME,
    NOT_FOUND,
    NOT_LOGGED_IN,
    CHECKPOINT_REQUIRED,
    RATE_LIMITED,
    SERVER_REJECTED,
    NETWORK_ERROR
}

data class ProfileFetchError(
    val code: ProfileErrorCode,
    val message: String
)

sealed interface ProfileFetchOutcome {
    data class Success(val profile: ViewedProfile) : ProfileFetchOutcome
    data class Failure(val error: ProfileFetchError) : ProfileFetchOutcome
}

object ProfileUsernames {
    private val pattern = Regex("^[A-Za-z0-9._]{1,30}$")

    fun normalize(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty().removePrefix("@")
        if (!pattern.matches(trimmed)) return null
        if (trimmed.startsWith(".") || trimmed.endsWith(".") || trimmed.contains("..")) return null
        return trimmed
    }
}

/** Typed read-only endpoints used by the profile viewer. */
interface ProfileViewTransport {
    suspend fun usernameInfo(username: String): Response<UserProfileResponse>
    suspend fun userInfo(userId: String): Response<UserProfileResponse>
    suspend fun highlightsTray(userId: String): Response<HighlightsTrayResponse>
    suspend fun userFeed(userId: String): Response<UserFeedResponse>
}

class InstagramProfileViewTransport(
    private val apiClient: InstagramApiClient
) : ProfileViewTransport {
    override suspend fun usernameInfo(username: String): Response<UserProfileResponse> =
        apiClient.getUsernameProfile(username)

    override suspend fun userInfo(userId: String): Response<UserProfileResponse> =
        apiClient.getUserInfo(userId)

    override suspend fun highlightsTray(userId: String): Response<HighlightsTrayResponse> =
        apiClient.getHighlightsTray(userId)

    override suspend fun userFeed(userId: String): Response<UserFeedResponse> =
        apiClient.getUserFeed(userId)
}

/**
 * Read-only lookup/fetch for the public profile viewer. Never logs usernames, ids, or
 * profile content; returns fixed error messages and the display fields only.
 */
class ProfileViewClient(
    private val transport: ProfileViewTransport
) {
    suspend fun resolveUserId(username: String): String? {
        val clean = ProfileUsernames.normalize(username) ?: return null
        val response = try {
            transport.usernameInfo(clean)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        }
        if (!response.isSuccessful) return null
        val id = response.body()?.user?.resolvedId?.trim().orEmpty()
        return id.takeIf(::isNumericId)
    }

    suspend fun fetch(username: String): ProfileFetchOutcome {
        val clean = ProfileUsernames.normalize(username)
            ?: return ProfileFetchOutcome.Failure(invalidUsername())

        val profileResponse = try {
            transport.usernameInfo(clean)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return ProfileFetchOutcome.Failure(networkError())
        }
        if (!profileResponse.isSuccessful) {
            return ProfileFetchOutcome.Failure(mapHttpFailure(profileResponse.code()))
        }
        val user = profileResponse.body()?.user
            ?: return ProfileFetchOutcome.Failure(notFound())
        val userId = user.resolvedId.trim()
        if (!isNumericId(userId)) {
            return ProfileFetchOutcome.Failure(notFound())
        }

        var detail = user
        if (detail.is_private == true ||
            (detail.biography.isNullOrBlank() && detail.bio_links.isNullOrEmpty())
        ) {
            val infoResponse = try {
                transport.userInfo(userId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val richer = infoResponse?.takeIf { it.isSuccessful }?.body()?.user
            if (richer != null) {
                detail = mergeDetail(detail, richer)
            }
        }

        val highlights = fetchHighlights(userId)
        val posts = fetchPosts(userId)
        return ProfileFetchOutcome.Success(
            ViewedProfile(
                username = detail.username?.takeIf { it.isNotBlank() } ?: clean,
                fullName = detail.full_name.orEmpty(),
                biography = detail.biography.orEmpty(),
                avatarUrl = detail.bestAvatarUrl,
                mediaCount = detail.media_count ?: posts.size,
                followerCount = detail.follower_count ?: 0,
                followingCount = detail.following_count ?: 0,
                isPrivate = detail.is_private == true,
                isVerified = detail.is_verified == true,
                category = detail.category?.takeIf { it.isNotBlank() },
                externalUrl = detail.external_url?.takeIf { it.isNotBlank() },
                bioLinks = detail.bio_links.orEmpty().mapNotNull { link ->
                    val url = link.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    ViewedBioLink(
                        title = link.title?.takeIf { it.isNotBlank() },
                        url = url
                    )
                },
                highlights = highlights.mapNotNull(::toViewedHighlight),
                posts = posts.map(::toViewedPost)
            )
        )
    }

    private suspend fun fetchHighlights(userId: String): List<HighlightReelItem> {
        return try {
            val response = transport.highlightsTray(userId)
            if (response.isSuccessful) response.body()?.tray.orEmpty() else emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private suspend fun fetchPosts(userId: String): List<MediaFeedItem> {
        return try {
            val response = transport.userFeed(userId)
            if (response.isSuccessful) response.body()?.items.orEmpty() else emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun mergeDetail(base: ProfileUserDetail, richer: ProfileUserDetail): ProfileUserDetail =
        base.copy(
            biography = base.biography?.takeIf { it.isNotBlank() } ?: richer.biography,
            bio_links = base.bio_links?.takeIf { it.isNotEmpty() } ?: richer.bio_links,
            external_url = base.external_url?.takeIf { it.isNotBlank() } ?: richer.external_url,
            full_name = base.full_name?.takeIf { it.isNotBlank() } ?: richer.full_name,
            category = base.category?.takeIf { it.isNotBlank() } ?: richer.category,
            hd_profile_pic_url_info = base.hd_profile_pic_url_info
                ?: richer.hd_profile_pic_url_info,
            profile_pic_url = base.profile_pic_url?.takeIf { it.isNotBlank() }
                ?: richer.profile_pic_url,
            media_count = base.media_count ?: richer.media_count,
            follower_count = base.follower_count ?: richer.follower_count,
            following_count = base.following_count ?: richer.following_count
        )

    private fun toViewedHighlight(item: HighlightReelItem): ViewedHighlight? {
        val cover = item.cover_media?.cropped_image_version?.url?.takeIf { it.isNotBlank() }
            ?: item.cover_media?.full_image_version?.url?.takeIf { it.isNotBlank() }
            ?: ""
        val title = item.title.orEmpty()
        if (cover.isNotBlank() || title.isNotBlank()) {
            return ViewedHighlight(title = title, coverUrl = cover)
        }
        return null
    }

    private fun toViewedPost(post: MediaFeedItem): ViewedPost = ViewedPost(
        thumbnailUrl = post.thumbnailUrl,
        mediaType = post.media_type ?: 0,
        likeCount = post.like_count,
        commentCount = post.comment_count,
        caption = post.caption?.text?.takeIf { it.isNotBlank() }
    )

    private fun mapHttpFailure(code: Int): ProfileFetchError = when (code) {
        401 -> ProfileFetchError(
            ProfileErrorCode.NOT_LOGGED_IN,
            "Instagram session is not logged in."
        )
        404 -> notFound()
        429 -> ProfileFetchError(
            ProfileErrorCode.RATE_LIMITED,
            "Instagram rate-limited the request. Try again later."
        )
        403 -> ProfileFetchError(
            ProfileErrorCode.CHECKPOINT_REQUIRED,
            "Instagram requires checkpoint or challenge verification."
        )
        else -> ProfileFetchError(
            ProfileErrorCode.SERVER_REJECTED,
            "Instagram could not load this profile."
        )
    }

    private fun invalidUsername(): ProfileFetchError = ProfileFetchError(
        ProfileErrorCode.INVALID_USERNAME,
        "Enter a valid Instagram username."
    )

    private fun notFound(): ProfileFetchError = ProfileFetchError(
        ProfileErrorCode.NOT_FOUND,
        "Profile not found."
    )

    private fun networkError(): ProfileFetchError = ProfileFetchError(
        ProfileErrorCode.NETWORK_ERROR,
        "Network request failed."
    )

    private fun isNumericId(value: String): Boolean =
        value.isNotEmpty() && value.length <= 32 && value.all { it in '0'..'9' }
}
