package dev.animeshvarma.aetherion.network

import dev.animeshvarma.aetherion.util.Constants
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray

/**
 * Captured v460 read-only warm-up payload shapes. Only derivable device/session values and
 * protocol constants are used; no captured IDs or content are embedded.
 */
object NormalTrafficPayloads {

    const val REASON_REELS_TRAY = "cold_start"
    const val REASON_FEED_TIMELINE = "cold_start_fetch"
    const val EMPTY_FEED_VIEW_INFO = "[]"
    const val EMPTY_CLIENT_SEEN_STORE_MEDIA_LIST = ""
    const val PENDING_INBOX_FILTERS = "[]"
    const val PAGE_SIZE = "50"

    fun reelsTrayFields(
        deviceId: String,
        timezoneOffsetSeconds: Int,
        traySessionId: String,
        requestId: String
    ): LinkedHashMap<String, String> {
        require(deviceId.isNotBlank()) { "deviceId required" }
        require(traySessionId.isNotBlank()) { "traySessionId required" }
        require(requestId.isNotBlank()) { "requestId required" }
        return linkedMapOf(
            "reason" to REASON_REELS_TRAY,
            "timezone_offset" to timezoneOffsetSeconds.toString(),
            "tray_session_id" to traySessionId,
            "request_id" to requestId,
            "_uuid" to deviceId,
            "page_size" to PAGE_SIZE
        )
    }

    /**
     * First-page cold-start timeline body using the captured minimal `feed_view_info=[]` /
     * `client_seen_store_media_list=""` values (observed as an HTTP 200 cold_start_fetch).
     */
    fun feedTimelineFields(
        uuid: String,
        phoneId: String,
        deviceId: String,
        sessionId: String,
        requestId: String,
        timezoneOffsetSeconds: Int,
        timezoneName: String,
        batteryLevel: Int,
        isCharging: Boolean,
        isDarkMode: Boolean,
        hasCameraPermission: Boolean,
        nowMillis: Long,
        bloksVersioningId: String = Constants.BLOKS_VERSION
    ): LinkedHashMap<String, String> {
        require(uuid.isNotBlank()) { "uuid required" }
        require(phoneId.isNotBlank()) { "phoneId required" }
        require(deviceId.isNotBlank()) { "deviceId required" }
        require(sessionId.isNotBlank()) { "sessionId required" }
        require(requestId.isNotBlank()) { "requestId required" }
        require(timezoneName.isNotBlank()) { "timezoneName required" }
        require(bloksVersioningId.isNotBlank()) { "bloksVersioningId required" }
        return linkedMapOf(
            "has_camera_permission" to if (hasCameraPermission) "1" else "0",
            "client_seen_store_media_list" to EMPTY_CLIENT_SEEN_STORE_MEDIA_LIST,
            "feed_view_info" to EMPTY_FEED_VIEW_INFO,
            "phone_id" to phoneId,
            "reason" to REASON_FEED_TIMELINE,
            "battery_level" to batteryLevel.coerceIn(0, 100).toString(),
            "timezone_offset" to timezoneOffsetSeconds.toString(),
            "client_recorded_request_time_ms" to nowMillis.toString(),
            "device_timezone_name" to timezoneName,
            "device_id" to deviceId,
            "request_id" to requestId,
            "is_pull_to_refresh" to "0",
            "_uuid" to uuid,
            "push_disabled" to "true",
            "include_attribution_ui_data" to "true",
            "is_charging" to if (isCharging) "1" else "0",
            "is_non_feed_surface" to "0",
            "is_dark_mode" to if (isDarkMode) "1" else "0",
            "will_sound_on" to "0",
            "session_id" to sessionId,
            "bloks_versioning_id" to bloksVersioningId
        )
    }

    fun latestReelUserIdsJson(selfUserId: String): String {
        val clean = selfUserId.trim()
        require(clean.isNotEmpty() && clean.all { it in '0'..'9' }) {
            "selfUserId must be numeric"
        }
        return buildJsonArray { add(JsonPrimitive(clean)) }.toString()
    }

    fun latestReelMediaFields(
        userIdsJson: String,
        uuid: String
    ): LinkedHashMap<String, String> {
        require(userIdsJson.isNotBlank()) { "userIdsJson required" }
        require(uuid.isNotBlank()) { "uuid required" }
        return linkedMapOf(
            "user_ids" to userIdsJson,
            "_uuid" to uuid
        )
    }

    fun newsInboxQuery(
        timezoneOffsetSeconds: Int,
        timezoneName: String
    ): LinkedHashMap<String, String> {
        require(timezoneName.isNotBlank()) { "timezoneName required" }
        return linkedMapOf(
            "could_truncate_feed" to "true",
            "should_skip_su" to "true",
            "mark_as_seen" to "false",
            "timezone_offset" to timezoneOffsetSeconds.toString(),
            "push_disabled" to "true",
            "timezone_name" to timezoneName
        )
    }
}
