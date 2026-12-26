package dev.animeshvarma.aetherion.profile

import kotlinx.serialization.Serializable

@Serializable
data class ViewedBioLink(
    val title: String? = null,
    val url: String? = null
)

@Serializable
data class ViewedHighlight(
    val title: String = "",
    val coverUrl: String = ""
)

@Serializable
data class ViewedPost(
    val thumbnailUrl: String = "",
    val mediaType: Int = 0,
    val likeCount: Int? = null,
    val commentCount: Int? = null,
    val caption: String? = null
)

/** Sanitized public profile view data transferred to the in-app profile viewer. */
@Serializable
data class ViewedProfile(
    val username: String = "",
    val fullName: String = "",
    val biography: String = "",
    val avatarUrl: String = "",
    val mediaCount: Int = 0,
    val followerCount: Int = 0,
    val followingCount: Int = 0,
    val isPrivate: Boolean = false,
    val isVerified: Boolean = false,
    val category: String? = null,
    val externalUrl: String? = null,
    val bioLinks: List<ViewedBioLink> = emptyList(),
    val highlights: List<ViewedHighlight> = emptyList(),
    val posts: List<ViewedPost> = emptyList()
)
