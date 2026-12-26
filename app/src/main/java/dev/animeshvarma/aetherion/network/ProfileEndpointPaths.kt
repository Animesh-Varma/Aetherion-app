package dev.animeshvarma.aetherion.network

/**
 * Canonical numeric-ID REST routes used by the read-only profile refresh.
 *
 * v460 captures show the profile routes always take the numeric account ID. The
 * `/api/v1/users/get_limited_interactions_reminder/` and
 * `/api/v1/text_feed/ig_text_post_app_new_activity_feed_count/` paths are fixed action
 * names, not base64 user-ID lookups, so profile code must never build a base64 ID path.
 */
object ProfileEndpointPaths {
    const val USER_INFO = "users/{user_id}/info/"
    const val USERNAME_INFO = "users/{user_name}/usernameinfo/"
    const val USER_INFO_STREAM = "users/{user_id}/info_stream/"
    const val HIGHLIGHTS_TRAY = "highlights/{user_id}/highlights_tray/"
    const val USER_FEED = "feed/user/{user_id}/"

    fun requireNumericUserId(userId: String): String {
        val trimmed = userId.trim()
        require(trimmed.isNotEmpty() && trimmed.all { it in '0'..'9' }) {
            "Profile request requires a numeric user id"
        }
        return trimmed
    }

    fun userInfo(userId: String): String =
        "users/${requireNumericUserId(userId)}/info/"

    fun usernameInfo(username: String): String {
        val clean = username.trim()
        require(
            clean.isNotEmpty() &&
                clean.length <= 30 &&
                clean.all { it.isLetterOrDigit() || it == '.' || it == '_' } &&
                !clean.startsWith(".") &&
                !clean.endsWith(".") &&
                !clean.contains("..")
        ) { "Profile lookup requires a valid username" }
        return "users/$clean/usernameinfo/"
    }

    fun userInfoStream(userId: String): String =
        "users/${requireNumericUserId(userId)}/info_stream/"

    fun highlightsTray(userId: String): String =
        "highlights/${requireNumericUserId(userId)}/highlights_tray/"

    fun userFeed(userId: String): String =
        "feed/user/${requireNumericUserId(userId)}/"
}
