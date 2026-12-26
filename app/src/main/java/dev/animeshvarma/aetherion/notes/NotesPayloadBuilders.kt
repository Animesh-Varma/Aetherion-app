package dev.animeshvarma.aetherion.notes

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class NoteCustomization(
    val textColorHex: String,
    val secondaryTextColorHex: String,
    val backgroundColorHex: String,
    val activationType: String = NotesApi.NoteActivationType.EOY_2026_BATTERY.wireValue,
    val fontStyle: String? = null,
    val customizationId: String? = null,
    val customEmoji: String? = null
)

data class MusicNoteCreateInfo(
    val startTime: Int,
    val audioClusterId: String,
    val selectedLyrics: String? = null,
    val duration: Int,
    val audioAssetId: String,
    val audioApplySource: Int = NotesApi.AudioApplySource.MUSIC_PICKER.wireValue,
    val browseSessionId: String,
    val alacornSessionId: String
)

data class LocationNoteCreateInfo(
    val longitude: Double,
    val locationIdType: String = NotesApi.NoteLocationIdType.META_PLACE_ID.wireValue,
    val locationId: String,
    val latitude: Double
)

data class GifNoteCreateInfo(
    val isSticker: Boolean? = null,
    val gifMediaId: String
)

data class NoteCreateSpec(
    val text: String,
    val audience: NotesApi.NoteAudience = NotesApi.NoteAudience.FRIENDS,
    val noteStyle: NotesApi.NoteStyle? = null,
    val customization: NoteCustomization? = null,
    val music: MusicNoteCreateInfo? = null,
    val location: LocationNoteCreateInfo? = null,
    val gif: GifNoteCreateInfo? = null,
    val creationSource: NotesApi.NoteCreationSource = NotesApi.NoteCreationSource.COMPOSER,
    val commentsEnabled: Boolean? = null,
    val externalContentUri: String? = null,
    val externalAttributionUrl: String? = null
)

object NotesPayloadBuilders {

    fun buildCreateInboxTrayItemVariables(spec: NoteCreateSpec): JsonObject {
        validateCreateSpec(spec)
        val style = spec.noteStyle ?: defaultStyle(spec)
        val params = buildNoteCreateParams(spec, style)
        return buildJsonObject {
            put("should_fetch_hymo_dict", false)
            put("should_fetch_friend_map_user", false)
            put("should_fetch_school_note_dict", false)
            put("should_fetch_friend_map_entrypoint", false)
            put("should_fetch_events_map", false)
            put("should_fetch_comment_info", false)
            put(
                "request",
                buildJsonObject {
                    put("inbox_tray_item_type", NotesApi.InboxTrayItemType.NOTE.wireValue)
                    put("audience", spec.audience.wireValue)
                    put(
                        "additional_params",
                        buildJsonObject {
                            put("note_create_params", params)
                        }
                    )
                }
            )
            put("is_saved_media_on_map_enabled", true)
            put("is_location_likes_v2_enabled", false)
            put("is_events_on_map_enabled", false)
        }
    }

    fun buildCreateInboxTrayItemVariablesJson(spec: NoteCreateSpec): String =
        buildCreateInboxTrayItemVariables(spec).toString()

    fun buildDeleteInboxTrayItemVariables(itemId: String): JsonObject {
        require(itemId.isNotBlank()) { "item_id must not be blank" }
        return buildJsonObject { put("item_id", itemId) }
    }

    fun buildDeleteInboxTrayItemVariablesJson(itemId: String): String =
        buildDeleteInboxTrayItemVariables(itemId).toString()

    fun buildInboxTrayRequestVariables(clientKnownIds: List<String> = emptyList()): JsonObject {
        require(clientKnownIds.none { it.isBlank() }) { "Client known ids must not be blank" }
        return buildJsonObject {
            put("should_fetch_hymo_dict", false)
            put("should_fetch_friend_map_user", true)
            put("should_fetch_school_note_dict", false)
            put("should_fetch_friend_map_entrypoint", true)
            put("should_fetch_events_map", false)
            put("should_fetch_comment_info", false)
            put(
                "request",
                buildJsonObject {
                    put("include_friend_map_pog", true)
                    put("include_quicksnap_pog", false)
                    put("include_events_pog", false)
                    put(
                        "inbox_tray_item_ids_on_client",
                        JsonArray(clientKnownIds.map { JsonPrimitive(it) })
                    )
                }
            )
            put("is_saved_media_on_map_enabled", true)
            put("is_location_likes_v2_enabled", true)
            put("is_events_on_map_enabled", false)
        }
    }

    fun buildInboxTrayRequestVariablesJson(clientKnownIds: List<String> = emptyList()): String =
        buildInboxTrayRequestVariables(clientKnownIds).toString()

    fun buildInboxTrayRequestForUserVariables(userId: String): JsonObject {
        val clean = userId.trim()
        require(clean.isNotEmpty() && clean.all { it in '0'..'9' }) { "user_id must be numeric" }
        return buildJsonObject {
            put("user_id", clean)
            put("should_fetch_hymo_dict", false)
            put("should_fetch_friend_map_user", false)
            put("should_fetch_school_note_dict", false)
            put("should_fetch_friend_map_entrypoint", false)
            put("should_fetch_events_map", false)
            put("should_fetch_comment_info", false)
            put("is_saved_media_on_map_enabled", true)
            put("is_location_likes_v2_enabled", false)
            put("is_events_on_map_enabled", false)
        }
    }

    fun buildInboxTrayRequestForUserVariablesJson(userId: String): String =
        buildInboxTrayRequestForUserVariables(userId).toString()

    fun buildImpressionVariables(inboxTrayItemIds: List<String>): JsonObject {
        require(inboxTrayItemIds.isNotEmpty() && inboxTrayItemIds.none { it.isBlank() }) {
            "At least one non-blank inbox tray item id is required"
        }
        return buildJsonObject {
            put(
                "inbox_tray_item_ids",
                JsonArray(inboxTrayItemIds.map { JsonPrimitive(it) })
            )
        }
    }

    fun buildImpressionVariablesJson(inboxTrayItemIds: List<String>): String =
        buildImpressionVariables(inboxTrayItemIds).toString()

    fun buildNoteCtasVariables(
        timezoneOffsetSeconds: Int,
        surface: NotesApi.NoteCtaSurface = NotesApi.NoteCtaSurface.ALL
    ): JsonObject = buildJsonObject {
        put(
            "request",
            buildJsonObject {
                put("timezone_offset_seconds", timezoneOffsetSeconds)
                put("surface", surface.wireValue)
            }
        )
    }

    fun buildNoteCtasVariablesJson(
        timezoneOffsetSeconds: Int,
        surface: NotesApi.NoteCtaSurface = NotesApi.NoteCtaSurface.ALL
    ): String = buildNoteCtasVariables(timezoneOffsetSeconds, surface).toString()

    fun buildListeningNowVariables(): JsonObject = buildJsonObject { }

    fun buildSpotifyAccountLinkingVariables(userId: String): JsonObject {
        val clean = userId.trim()
        require(clean.isNotEmpty() && clean.all { it in '0'..'9' }) { "user_id must be numeric" }
        return buildJsonObject { put("user_id", clean) }
    }

    fun buildAudioSearchFiltersVariables(): JsonObject = buildJsonObject { }

    fun buildEmojiKeywordsVariables(locale: String): JsonObject {
        val clean = locale.trim()
        require(clean.isNotEmpty()) { "locale required" }
        return buildJsonObject { put("locale", clean) }
    }

    fun buildEmojiKeywordsVariablesJson(locale: String): String =
        buildEmojiKeywordsVariables(locale).toString()

    const val PLACE_SEARCH_ENTRY_POINT = "DEFAULT"

    fun buildPlaceSearchVariables(
        searchQuery: String,
        rankToken: String
    ): JsonObject {
        val query = searchQuery.trim()
        val token = rankToken.trim()
        require(query.isNotEmpty()) { "search_query required" }
        require(token.isNotEmpty()) { "rank_token required" }
        return buildJsonObject {
            put(
                "request",
                buildJsonObject {
                    put("search_query", query)
                    put("rank_token", token)
                    put("entry_point", PLACE_SEARCH_ENTRY_POINT)
                }
            )
        }
    }

    fun buildPlaceSearchVariablesJson(searchQuery: String, rankToken: String): String =
        buildPlaceSearchVariables(searchQuery, rankToken).toString()

    fun defaultStyle(spec: NoteCreateSpec): NotesApi.NoteStyle = when {
        spec.music != null -> NotesApi.NoteStyle.MUSIC
        spec.location != null -> NotesApi.NoteStyle.LOCATION
        spec.gif != null -> NotesApi.NoteStyle.GIF
        else -> NotesApi.NoteStyle.DEFAULT
    }

    private fun validateCreateSpec(spec: NoteCreateSpec) {
        require(NotesApi.NoteCreationSource.fromWire(spec.creationSource.wireValue) != null) {
            "Unsupported note_creation_source"
        }
        val attachments = listOfNotNull(spec.music, spec.location, spec.gif)
        require(attachments.size <= 1) {
            "Only one primary attachment variant is supported by captured protocol shapes"
        }
        require(spec.text.isNotBlank() || attachments.isNotEmpty()) {
            "Text may be empty only when music, GIF, or location is attached"
        }
        val expectedStyle = defaultStyle(spec)
        if (spec.noteStyle != null) {
            require(spec.noteStyle == expectedStyle) {
                "note_style does not match captured variant"
            }
        }
        spec.customization?.let { customization ->
            require(customization.textColorHex.isNotBlank()) { "text_color_hex required" }
            require(customization.secondaryTextColorHex.isNotBlank()) { "secondary_text_color_hex required" }
            require(customization.backgroundColorHex.isNotBlank()) { "background_color_hex required" }
            require(NotesApi.NoteActivationType.fromWire(customization.activationType) != null) {
                "Unsupported activation_type"
            }
        }
        spec.music?.let { music ->
            require(music.startTime >= 0) { "start_time must be non-negative" }
            require(music.duration >= 0) { "duration must be non-negative" }
            require(music.audioClusterId.isNotBlank()) { "audio_cluster_id required" }
            require(music.audioAssetId.isNotBlank()) { "audio_asset_id required" }
            require(music.browseSessionId.isNotBlank()) { "browse_session_id required" }
            require(music.alacornSessionId.isNotBlank()) { "alacorn_session_id required" }
            require(NotesApi.AudioApplySource.fromWire(music.audioApplySource) != null) {
                "Unsupported audio_apply_source"
            }
        }
        spec.location?.let { location ->
            require(location.locationId.isNotBlank()) { "location_id required" }
            require(NotesApi.NoteLocationIdType.fromWire(location.locationIdType) != null) {
                "Unsupported location_id_type"
            }
            require(location.latitude.isFinite() && location.latitude in -90.0..90.0) {
                "latitude out of range"
            }
            require(location.longitude.isFinite() && location.longitude in -180.0..180.0) {
                "longitude out of range"
            }
        }
        spec.gif?.let { gif ->
            require(gif.gifMediaId.isNotBlank()) { "gif_media_id required" }
        }
    }

    private fun buildNoteCreateParams(spec: NoteCreateSpec, style: NotesApi.NoteStyle): JsonObject {
        val music = spec.music
        val location = spec.location
        val gif = spec.gif
        val customization = spec.customization
        return buildJsonObject {
            when {
                music != null -> {
                    put("text", spec.text)
                    if (customization != null) {
                        put("note_customization", customizationJson(customization))
                    }
                    put("note_creation_source", spec.creationSource.wireValue)
                    put(
                        "note_create_info",
                        buildJsonObject {
                            put(
                                "music_note_create_info",
                                buildJsonObject {
                                    put("start_time", music.startTime)
                                    put("audio_cluster_id", music.audioClusterId)
                                    put("selected_lyrics", nullableString(music.selectedLyrics))
                                    put("duration", music.duration)
                                    put("audio_asset_id", music.audioAssetId)
                                    put("audio_apply_source", music.audioApplySource)
                                    put("browse_session_id", music.browseSessionId)
                                    put("alacorn_session_id", music.alacornSessionId)
                                }
                            )
                        }
                    )
                    put("external_attribution_url", nullableString(spec.externalAttributionUrl))
                    put("note_style", style.wireValue)
                    put("external_content_uri", nullableString(spec.externalContentUri))
                    put("comments_enabled", nullableBoolean(spec.commentsEnabled))
                }
                location != null -> {
                    put("text", spec.text)
                    if (customization != null) {
                        put("note_customization", customizationJson(customization))
                    }
                    put("note_creation_source", spec.creationSource.wireValue)
                    put(
                        "note_create_info",
                        buildJsonObject {
                            put(
                                "location_note_create_info",
                                buildJsonObject {
                                    put("longitude", location.longitude)
                                    put("location_id_type", location.locationIdType)
                                    put("location_id", location.locationId)
                                    put("latitude", location.latitude)
                                }
                            )
                        }
                    )
                    put("external_attribution_url", nullableString(spec.externalAttributionUrl))
                    put("note_style", style.wireValue)
                    put("external_content_uri", nullableString(spec.externalContentUri))
                    put("comments_enabled", nullableBoolean(spec.commentsEnabled))
                }
                gif != null && customization != null -> {
                    // Captured GIF + caption + custom style combo order.
                    put("text", spec.text)
                    put("note_customization", customizationJson(customization))
                    put("note_creation_source", spec.creationSource.wireValue)
                    put(
                        "note_create_info",
                        buildJsonObject { put("gif_note_create_info", gifNoteCreateInfoJson(gif)) }
                    )
                    put("external_attribution_url", nullableString(spec.externalAttributionUrl))
                    put("note_style", style.wireValue)
                    put("external_content_uri", nullableString(spec.externalContentUri))
                    put("comments_enabled", nullableBoolean(spec.commentsEnabled))
                }
                gif != null -> {
                    put("text", spec.text)
                    put("note_creation_source", spec.creationSource.wireValue)
                    put(
                        "note_create_info",
                        buildJsonObject { put("gif_note_create_info", gifNoteCreateInfoJson(gif)) }
                    )
                    put("external_attribution_url", nullableString(spec.externalAttributionUrl))
                    put("note_style", style.wireValue)
                    put("external_content_uri", nullableString(spec.externalContentUri))
                    put("comments_enabled", nullableBoolean(spec.commentsEnabled))
                }
                customization != null -> {
                    put("text", spec.text)
                    put("note_creation_source", spec.creationSource.wireValue)
                    put("external_attribution_url", nullableString(spec.externalAttributionUrl))
                    put("note_customization", customizationJson(customization))
                    put("note_style", style.wireValue)
                    put("external_content_uri", nullableString(spec.externalContentUri))
                    put("comments_enabled", nullableBoolean(spec.commentsEnabled))
                }
                else -> {
                    put("text", spec.text)
                    put("external_content_uri", nullableString(spec.externalContentUri))
                    put("note_style", style.wireValue)
                    put("note_creation_source", spec.creationSource.wireValue)
                    put("external_attribution_url", nullableString(spec.externalAttributionUrl))
                    put("comments_enabled", nullableBoolean(spec.commentsEnabled))
                }
            }
        }
    }

    private fun customizationJson(customization: NoteCustomization): JsonObject =
        buildJsonObject {
            put("text_color_hex", customization.textColorHex)
            put("secondary_text_color_hex", customization.secondaryTextColorHex)
            put("font_style", nullableString(customization.fontStyle))
            put("activation_type", customization.activationType)
            put("customization_id", nullableString(customization.customizationId))
            put("custom_emoji", nullableString(customization.customEmoji))
            put("background_color_hex", customization.backgroundColorHex)
        }

    private fun gifNoteCreateInfoJson(gif: GifNoteCreateInfo): JsonObject =
        buildJsonObject {
            put(
                "gif_params",
                buildJsonObject {
                    put("is_sticker", gif.isSticker?.let(::JsonPrimitive) ?: JsonNull)
                    put("gif_media_id", gif.gifMediaId)
                }
            )
        }

    private fun nullableString(value: String?): JsonElement =
        value?.let(::JsonPrimitive) ?: JsonNull

    private fun nullableBoolean(value: Boolean?): JsonElement =
        value?.let(::JsonPrimitive) ?: JsonNull
}
