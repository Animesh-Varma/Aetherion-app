package dev.animeshvarma.aetherion.notes

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.util.Locale

enum class NotesErrorCode(val wire: String) {
    INVALID_PAYLOAD("invalid_payload"),
    NOT_LOGGED_IN("not_logged_in"),
    APPROVAL_REQUIRED("approval_required"),
    CHECKPOINT_REQUIRED("checkpoint_required"),
    RATE_LIMITED("rate_limited"),
    SERVER_REJECTED("server_rejected"),
    NETWORK_ERROR("network_error"),
    ITEM_ID_UNRESOLVED("item_id_unresolved"),
    ITEM_ID_MISMATCH("item_id_mismatch"),
    USERNAME_NOT_RESOLVED("username_not_resolved"),
    NOT_SUPPORTED("not_supported")
}

data class NotesError(
    val code: NotesErrorCode,
    val message: String,
    val retryable: Boolean = false
)

sealed interface NotesOutcome<out T> {
    data class Success<T>(val value: T) : NotesOutcome<T>
    data class Failure(val error: NotesError) : NotesOutcome<Nothing>
}

internal class NotesParseException(val error: NotesError) : Exception(error.message)

object NotesErrorMapper {
    private const val MSG_INVALID = "Invalid Notes payload."
    private const val MSG_NOT_LOGGED_IN = "Instagram session is not logged in."
    private const val MSG_APPROVAL = "Notes write requires approval."
    private const val MSG_CHECKPOINT = "Instagram requires checkpoint or challenge verification."
    private const val MSG_RATE_LIMITED = "Instagram rate-limited the Notes request."
    private const val MSG_SERVER_REJECTED = "Instagram rejected the Notes request."
    private const val MSG_NETWORK = "Network request failed."
    private const val MSG_ITEM_UNRESOLVED = "No own note item_id could be resolved."
    private const val MSG_ITEM_MISMATCH = "note_id does not match the cached own note."
    private const val MSG_USERNAME_UNRESOLVED = "Username lookup is unavailable; provide target_user_id."
    private const val MSG_NOT_SUPPORTED = "Notes action is not supported."

    fun invalidPayload(): NotesError = NotesError(NotesErrorCode.INVALID_PAYLOAD, MSG_INVALID)
    fun notLoggedIn(): NotesError = NotesError(NotesErrorCode.NOT_LOGGED_IN, MSG_NOT_LOGGED_IN)
    fun approvalRequired(): NotesError = NotesError(NotesErrorCode.APPROVAL_REQUIRED, MSG_APPROVAL)
    fun checkpointRequired(): NotesError =
        NotesError(NotesErrorCode.CHECKPOINT_REQUIRED, MSG_CHECKPOINT)
    fun rateLimited(): NotesError = NotesError(NotesErrorCode.RATE_LIMITED, MSG_RATE_LIMITED)
    fun serverRejected(): NotesError = NotesError(NotesErrorCode.SERVER_REJECTED, MSG_SERVER_REJECTED)
    fun networkError(): NotesError = NotesError(NotesErrorCode.NETWORK_ERROR, MSG_NETWORK, retryable = false)
    fun itemIdUnresolved(): NotesError =
        NotesError(NotesErrorCode.ITEM_ID_UNRESOLVED, MSG_ITEM_UNRESOLVED)
    fun itemIdMismatch(): NotesError = NotesError(NotesErrorCode.ITEM_ID_MISMATCH, MSG_ITEM_MISMATCH)
    fun usernameNotResolved(): NotesError =
        NotesError(NotesErrorCode.USERNAME_NOT_RESOLVED, MSG_USERNAME_UNRESOLVED)
    fun notSupported(): NotesError = NotesError(NotesErrorCode.NOT_SUPPORTED, MSG_NOT_SUPPORTED)

    fun keywordError(body: String): NotesError? {
        val text = body.lowercase(Locale.ROOT)
        return when {
            text.contains("checkpoint") ||
                text.contains("challenge_required") ||
                text.contains("consent_required") ||
                text.contains("two_factor_required") ||
                text.contains("sentry_block") -> checkpointRequired()
            text.contains("rate_limit") ||
                text.contains("too many requests") ||
                text.contains("throttl") -> rateLimited()
            text.contains("login_required") ||
                text.contains("not_logged_in") ||
                text.contains("session_expired") ||
                text.contains("invalid_session") -> notLoggedIn()
            else -> null
        }
    }

    private fun topLevelErrorText(root: JsonObject): String? {
        val pieces = mutableListOf<String>()
        val errors = root["errors"]
        val hasErrors = when (errors) {
            is JsonArray -> errors.isNotEmpty()
            is JsonObject -> errors.isNotEmpty()
            else -> false
        }
        if (hasErrors) pieces += errors.toString()
        for (key in listOf("error", "error_type", "message")) {
            val value = (root[key] as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.isNotBlank() } ?: continue
            pieces += value
        }
        return pieces.joinToString(" ").takeIf { it.isNotBlank() }
    }

    fun mapHttpOrBody(httpCode: Int, body: String): NotesError? {
        if (httpCode == 401) return notLoggedIn()
        if (httpCode == 429) return rateLimited()
        if (httpCode == 403) {
            val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            val errorText = root?.let { topLevelErrorText(it) }
            return (errorText?.let { keywordError(it) })
                ?: keywordError(body)
                ?: checkpointRequired()
        }
        if (httpCode !in 200..299) {
            val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            val errorText = root?.let { topLevelErrorText(it) }
            return (errorText?.let { keywordError(it) })
                ?: keywordError(body)
                ?: serverRejected()
        }
        // 2xx: only inspect explicit top-level error fields. Never keyword-scan
        // note text, usernames or URLs inside successful GraphQL data payloads.
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val errorText = topLevelErrorText(root) ?: return null
        return keywordError(errorText) ?: serverRejected()
    }
}

internal object NotesJson {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseRoot(body: String): JsonObject {
        if (body.isBlank()) throw NotesParseException(NotesErrorMapper.serverRejected())
        return runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw NotesParseException(NotesErrorMapper.serverRejected())
    }

    fun findRootData(root: JsonObject, rootSubstring: String): JsonElement? {
        val data = root["data"] as? JsonObject
            ?: throw NotesParseException(NotesErrorMapper.serverRejected())
        val entry = data.entries.firstOrNull { it.key.contains(rootSubstring) }
            ?: throw NotesParseException(NotesErrorMapper.serverRejected())
        return entry.value.takeUnless { it is JsonNull }
    }

    fun requireRootObject(root: JsonObject, rootSubstring: String): JsonObject {
        val value = findRootData(root, rootSubstring)
        return value as? JsonObject ?: throw NotesParseException(NotesErrorMapper.serverRejected())
    }

    fun hasRootKey(root: JsonObject, rootSubstring: String): Pair<Boolean, JsonElement?> {
        val data = root["data"] as? JsonObject
            ?: throw NotesParseException(NotesErrorMapper.serverRejected())
        val entry = data.entries.firstOrNull { it.key.contains(rootSubstring) }
            ?: return false to null
        return true to entry.value
    }
}

private fun JsonElement?.objOrNull(): JsonObject? = this as? JsonObject
private fun JsonElement?.arrOrNull(): JsonArray? = this as? JsonArray
private fun JsonElement?.elementOrNull(): JsonElement? =
    if (this == null || this is JsonNull) null else this

private fun JsonObject.stringOrNull(key: String): String? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    return (element as? JsonPrimitive)?.contentOrNull
}

private fun JsonObject.intOrNull(key: String): Int? = stringOrNull(key)?.toIntOrNull()
private fun JsonObject.longOrNull(key: String): Long? = stringOrNull(key)?.toLongOrNull()
private fun JsonObject.doubleOrNull(key: String): Double? = stringOrNull(key)?.toDoubleOrNull()
private fun JsonObject.boolOrNull(key: String): Boolean? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    return (element as? JsonPrimitive)?.booleanOrNull
}

private fun JsonObject.marker(vararg keys: String): Boolean {
    for (key in keys) {
        val element = this[key] ?: continue
        if (element is JsonNull) continue
        if (element is JsonPrimitive) {
            val bool = element.booleanOrNull
            if (bool != null) {
                if (bool) return true
                continue
            }
        }
        return true
    }
    return false
}

private fun JsonObject.stringList(key: String): List<String> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

data class NoteAuthor(
    val typename: String? = null,
    val strongId: String? = null,
    val id: String? = null,
    val isXdtUserDict: Boolean? = null,
    val fullName: String? = null,
    val profilePicUrl: String? = null,
    val username: String? = null,
    val friendshipStatus: JsonElement? = null,
    val birthdayTodayVisibilityForViewer: String? = null,
    val hymoTeam: JsonElement? = null
)

data class NotePogInfo(
    val isPogInfo: Boolean = false,
    val numPogUsers: Int? = null,
    val pogStyle: String? = null,
    val pogUsers: List<NoteAuthor> = emptyList()
)

data class NotePagingInfo(
    val maxId: String? = null,
    val moreAvailable: Boolean? = null
)

data class NoteReactionInfo(
    val isEmojiReactionsResponse: Boolean = false,
    val reactions: List<JsonElement> = emptyList(),
    val pagingInfo: NotePagingInfo? = null
)

data class NoteCustomTheme(
    val typename: String? = null,
    val isXdtNoteCustomTheme: Boolean = false,
    val customizationId: String? = null,
    val backgroundColorHex: String? = null,
    val backgroundColorGradientHexes: List<String> = emptyList(),
    val strokeColor: String? = null,
    val textColorHex: String? = null,
    val secondaryTextColorHex: String? = null,
    val activationType: String? = null,
    val effectActivationType: JsonElement? = null,
    val customEmoji: String? = null,
    val numUses: Int? = null,
    val noteThemeAttributionInfo: JsonElement? = null,
    val fontStyle: String? = null
)

data class MusicAssetInfo(
    val isTrackData: Boolean = false,
    val id: String? = null,
    val displayArtist: String? = null,
    val title: String? = null,
    val isExplicit: Boolean? = null,
    val progressiveDownloadUrl: String? = null,
    val dashManifest: String? = null,
    val audioAssetId: String? = null,
    val artistId: String? = null,
    val audioClusterId: String? = null,
    val allowsSaving: Boolean? = null,
    val coverArtworkUri: String? = null,
    val coverArtworkThumbnailUri: String? = null,
    val durationInMs: Long? = null,
    val hasLyrics: Boolean? = null,
    val lyrics: String? = null
)

data class MusicConsumptionInfo(
    val isConsumptionInfo: Boolean = false,
    val audioAssetStartTimeInMs: Long? = null,
    val overlapDurationInMs: Long? = null,
    val derivedContentId: String? = null,
    val shouldMuteAudio: Boolean? = null,
    val placeholderProfilePicUrl: String? = null,
    val shouldMuteAudioReason: String? = null
)

data class MusicInfo(
    val isMusicInfo: Boolean = false,
    val musicAssetInfo: MusicAssetInfo? = null,
    val musicConsumptionInfo: MusicConsumptionInfo? = null
)

data class DspTrackMetadata(
    val dspName: String? = null,
    val hasUserSaved: Boolean? = null,
    val dspTrackId: String? = null
)

data class DspMetadata(
    val isDspMetadata: Boolean = false,
    val linkedDsp: JsonElement? = null,
    val dspLinkOptions: List<String> = emptyList(),
    val dspTrackMetadataList: List<DspTrackMetadata> = emptyList()
)

data class MusicNoteResponseInfo(
    val isMusicNoteResponseInfo: Boolean = false,
    val musicInfo: MusicInfo? = null,
    val numSpotifySaves: Int? = null,
    val numDspSaves: Int? = null,
    val isSpotifySaveEligible: Boolean? = null,
    val selectedLyrics: String? = null,
    val dspMetadata: DspMetadata? = null
)

data class ListeningNowResponseInfo(
    val isListeningNowResponseInfo: Boolean = false,
    val listeningNowState: String? = null,
    val musicInfo: MusicInfo? = null,
    val numSpotifySaves: Int? = null,
    val numDspSaves: Int? = null,
    val isSpotifySaveEligible: Boolean? = null,
    val lastValidTimestamp: Long? = null,
    val dspMetadata: DspMetadata? = null
)

data class NoteResponseInfo(
    val isNoteResponseInfo: Boolean = false,
    val musicNoteResponseInfo: MusicNoteResponseInfo? = null,
    val listeningNowResponseInfo: ListeningNowResponseInfo? = null,
    val locationNoteResponseInfo: JsonElement? = null,
    val knowledgeGraphNoteResponseInfo: JsonElement? = null,
    val gameNoteResponseInfo: JsonElement? = null,
    val gifNoteResponseInfo: JsonElement? = null,
    val hyperlinkNoteResponseInfo: JsonElement? = null,
    val originalAudioNoteResponseInfo: JsonElement? = null,
    val noteMusicRecInfo: JsonElement? = null,
    val pollNoteResponseInfo: JsonElement? = null
)

data class NoteDict(
    val typename: String? = null,
    val strongId: String? = null,
    val noteId: String? = null,
    val isLazyNoteDict: Boolean = false,
    val text: String? = null,
    val noteStyle: Int? = null,
    val reactionInfo: NoteReactionInfo? = null,
    val noteResponseInfo: NoteResponseInfo? = null,
    val audience: Int? = null,
    val isEmojiOnly: Boolean? = null,
    val isFirstNote: Boolean? = null,
    val externalAttributionUrl: String? = null,
    val externalContentUri: String? = null,
    val firstNoteBadgeEnabled: Boolean? = null,
    val expiresAt: Long? = null,
    val createdAt: Long? = null,
    val hasTranslation: Boolean? = null,
    val updateViewerBirthdayVisibility: Boolean? = null,
    val authorId: String? = null,
    val isUnseen: Boolean? = null,
    val canReply: Boolean? = null,
    val author: NoteAuthor? = null,
    val customTheme: NoteCustomTheme? = null,
    val noteCommentInfo: JsonElement? = null
)

data class InboxTrayItem(
    val isXdtInboxTrayItem: Boolean? = null,
    val inboxTrayItemType: String? = null,
    val inboxTrayItemId: String? = null,
    val pogInfo: NotePogInfo? = null,
    val noteDict: NoteDict? = null,
    val noteGroupDict: JsonElement? = null,
    val isSparseItem: Boolean? = null,
    val ambientDataDict: JsonElement? = null,
    val friendMapEntrypoint: JsonElement? = null
)

data class InboxTrayMetadata(
    val isInboxTrayMetadata: Boolean = false,
    val rankingSessionId: String? = null,
    val displayExpiredLnToast: Boolean? = null,
    val shouldShowGreyBirthdayIndicator: Boolean? = null,
    val friendAppsHasNew: Boolean? = null,
    val friendAppsNewestTs: Long? = null,
    val friendAppsNewCount: Int? = null
)

data class InboxTrayPayload(
    val items: List<InboxTrayItem>,
    val metadata: InboxTrayMetadata? = null,
    val success: Boolean? = null,
    val exceptionMessage: String? = null,
    val exceptionCause: String? = null,
    val sparseItemCount: Int = 0,
    val fromCache: Boolean = false
)

data class CreateInboxTrayItemResponse(
    val inboxTrayItem: InboxTrayItem? = null,
    val inboxTrayMetadata: InboxTrayMetadata? = null,
    val success: Boolean? = null,
    val exceptionMessage: String? = null,
    val exceptionCause: String? = null
)

data class DeleteInboxTrayItemResponse(
    val success: Boolean,
    val exceptionMessage: String? = null,
    val exceptionCause: String? = null
)

data class NoteCta(
    val ctaId: String? = null,
    val ctaType: String? = null,
    val text: String? = null
)

data class NoteCtaSurface(
    val isXdtNotesSurfaceCtas: Boolean = false,
    val surface: String? = null,
    val ctaList: List<NoteCta> = emptyList()
)

data class GetNoteCtasResponse(
    val ctaSurfaces: List<NoteCtaSurface> = emptyList()
)

data class PlaceCandidate(
    val id: String,
    val name: String? = null,
    val subtitle: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val profilePicUrl: String? = null
)

data class PlaceSearchResponse(
    val rankToken: String? = null,
    val metaPlaces: List<PlaceCandidate> = emptyList(),
    val pinnedMetaPlace: PlaceCandidate? = null
)

object NotesResponseParser {

    fun parseInboxTray(
        body: String,
        rootField: String = NotesApi.RootFields.INBOX_TRAY
    ): InboxTrayPayload {
        val root = NotesJson.parseRoot(body)
        val dataRoot = NotesJson.requireRootObject(root, rootField)
        val items = (dataRoot["inbox_tray_items"] as? JsonArray).orEmpty()
            .mapNotNull { parseInboxTrayItem(it as? JsonObject) }
        val metadata = parseInboxTrayMetadata(dataRoot["inbox_tray_metadata"] as? JsonObject)
        return InboxTrayPayload(
            items = items,
            metadata = metadata,
            success = dataRoot.boolOrNull("success"),
            exceptionMessage = dataRoot.stringOrNull("exception_message"),
            exceptionCause = dataRoot.stringOrNull("exception_cause"),
            sparseItemCount = items.count { it.isSparseItem == true },
            fromCache = false
        )
    }

    fun parseCreateInboxTrayItem(body: String): CreateInboxTrayItemResponse {
        val root = NotesJson.parseRoot(body)
        val dataRoot = NotesJson.requireRootObject(root, NotesApi.RootFields.CREATE_ITEM)
        return CreateInboxTrayItemResponse(
            inboxTrayItem = parseInboxTrayItem(dataRoot["inbox_tray_item"] as? JsonObject),
            inboxTrayMetadata = parseInboxTrayMetadata(dataRoot["inbox_tray_metadata"] as? JsonObject),
            success = dataRoot.boolOrNull("success"),
            exceptionMessage = dataRoot.stringOrNull("exception_message"),
            exceptionCause = dataRoot.stringOrNull("exception_cause")
        )
    }

    fun parseDeleteInboxTrayItem(body: String): DeleteInboxTrayItemResponse {
        val root = NotesJson.parseRoot(body)
        val (found, value) = NotesJson.hasRootKey(root, NotesApi.RootFields.DELETE_ITEM)
        if (!found) throw NotesParseException(NotesErrorMapper.serverRejected())
        val obj = value as? JsonObject
        if (obj != null) {
            val success = obj.boolOrNull("success") ?: true
            return DeleteInboxTrayItemResponse(
                success = success,
                exceptionMessage = obj.stringOrNull("exception_message"),
                exceptionCause = obj.stringOrNull("exception_cause")
            )
        }
        return DeleteInboxTrayItemResponse(success = true)
    }

    fun parseImpression(body: String): Boolean {
        val root = NotesJson.parseRoot(body)
        val value = NotesJson.findRootData(root, NotesApi.RootFields.LOG_IMPRESSION)
            ?: throw NotesParseException(NotesErrorMapper.serverRejected())
        return when (value) {
            is JsonPrimitive -> value.booleanOrNull
                ?: throw NotesParseException(NotesErrorMapper.serverRejected())
            is JsonObject -> value.boolOrNull("success")
                ?: throw NotesParseException(NotesErrorMapper.serverRejected())
            else -> throw NotesParseException(NotesErrorMapper.serverRejected())
        }
    }

    fun parseNoteCtas(body: String): GetNoteCtasResponse {
        val root = NotesJson.parseRoot(body)
        val dataRoot = NotesJson.requireRootObject(root, NotesApi.RootFields.NOTE_CTAS)
        val surfaces = (dataRoot["cta_surfaces"] as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val ctaList = (obj["cta_list"] as? JsonArray).orEmpty().mapNotNull { ctaEl ->
                val ctaObj = ctaEl as? JsonObject ?: return@mapNotNull null
                NoteCta(
                    ctaId = ctaObj.stringOrNull("cta_id"),
                    ctaType = ctaObj.stringOrNull("cta_type"),
                    text = ctaObj.stringOrNull("text")
                )
            }
            NoteCtaSurface(
                isXdtNotesSurfaceCtas = obj.marker("__is_XDTNotesSurfaceCTAs", "is_fulfilled__"),
                surface = obj.stringOrNull("surface"),
                ctaList = ctaList
            )
        }
        return GetNoteCtasResponse(ctaSurfaces = surfaces)
    }

    fun parsePlaceSearch(body: String): PlaceSearchResponse {
        val root = NotesJson.parseRoot(body)
        val dataRoot = NotesJson.requireRootObject(root, NotesApi.RootFields.PLACE_SEARCH)
        val places = (dataRoot["meta_places"] as? JsonArray).orEmpty().mapNotNull { element ->
            parsePlaceCandidate(element as? JsonObject)
        }
        return PlaceSearchResponse(
            rankToken = dataRoot.stringOrNull("rank_token"),
            metaPlaces = places,
            pinnedMetaPlace = parsePlaceCandidate(dataRoot["pinned_meta_place"] as? JsonObject)
        )
    }

    private fun parsePlaceCandidate(obj: JsonObject?): PlaceCandidate? {
        if (obj == null) return null
        val id = obj.stringOrNull("id")?.takeIf { it.isNotBlank() } ?: return null
        val latitude = obj.doubleOrNull("latitude")
        val longitude = obj.doubleOrNull("longitude")
        return PlaceCandidate(
            id = id,
            name = obj.stringOrNull("name"),
            subtitle = obj.stringOrNull("subtitle"),
            latitude = latitude?.takeIf { it.isFinite() && it in -90.0..90.0 },
            longitude = longitude?.takeIf { it.isFinite() && it in -180.0..180.0 },
            profilePicUrl = obj.stringOrNull("profile_pic_url")
        )
    }

    fun parseListeningNow(body: String): ListeningNowResponseInfo? {
        val root = NotesJson.parseRoot(body)
        val value = NotesJson.findRootData(root, NotesApi.RootFields.LISTENING_NOW) ?: return null
        return parseListeningNowResponseInfo(value as? JsonObject)
    }

    internal fun parseInboxTrayItem(obj: JsonObject?): InboxTrayItem? {
        if (obj == null) return null
        return InboxTrayItem(
            isXdtInboxTrayItem = if (obj.containsKey("__is_XDTInboxTrayItem") || obj.containsKey("is_fulfilled__")) {
                obj.marker("__is_XDTInboxTrayItem", "is_fulfilled__")
            } else {
                null
            },
            inboxTrayItemType = obj.stringOrNull("inbox_tray_item_type"),
            inboxTrayItemId = obj.stringOrNull("inbox_tray_item_id"),
            pogInfo = parsePogInfo(obj["pog_info"] as? JsonObject),
            noteDict = parseNoteDict(obj["note_dict"] as? JsonObject),
            noteGroupDict = (obj["note_group_dict"] as? JsonElement).elementOrNull(),
            isSparseItem = obj.boolOrNull("is_sparse_item"),
            ambientDataDict = (obj["ambient_data_dict"] as? JsonElement).elementOrNull(),
            friendMapEntrypoint = (obj["friend_map_entrypoint"] as? JsonElement).elementOrNull()
        )
    }

    internal fun parseInboxTrayMetadata(obj: JsonObject?): InboxTrayMetadata? {
        if (obj == null) return null
        return InboxTrayMetadata(
            isInboxTrayMetadata = obj.marker("__is_XDTInboxTrayMetadata", "is_fulfilled__"),
            rankingSessionId = obj.stringOrNull("ranking_session_id"),
            displayExpiredLnToast = obj.boolOrNull("display_expired_ln_toast"),
            shouldShowGreyBirthdayIndicator = obj.boolOrNull("should_show_grey_birthday_indicator"),
            friendAppsHasNew = obj.boolOrNull("friend_apps_has_new"),
            friendAppsNewestTs = obj.longOrNull("friend_apps_newest_ts"),
            friendAppsNewCount = obj.intOrNull("friend_apps_new_count")
        )
    }

    private fun parsePogInfo(obj: JsonObject?): NotePogInfo? {
        if (obj == null) return null
        return NotePogInfo(
            isPogInfo = obj.marker("__is_XDTInboxTrayItemPogInfo", "is_fulfilled__"),
            numPogUsers = obj.intOrNull("num_pog_users"),
            pogStyle = obj.stringOrNull("pog_style"),
            pogUsers = (obj["pog_users"] as? JsonArray).orEmpty().mapNotNull { element ->
                parseAuthor(element as? JsonObject)
            }
        )
    }

    private fun parseAuthor(obj: JsonObject?): NoteAuthor? {
        if (obj == null) return null
        return NoteAuthor(
            typename = obj.stringOrNull("__typename"),
            strongId = obj.stringOrNull("strong_id__"),
            id = obj.stringOrNull("id"),
            isXdtUserDict = if (obj.containsKey("__is_XDTUserDict")) obj.boolOrNull("__is_XDTUserDict") else null,
            fullName = obj.stringOrNull("full_name"),
            profilePicUrl = obj.stringOrNull("profile_pic_url"),
            username = obj.stringOrNull("username"),
            friendshipStatus = (obj["friendship_status"] as? JsonElement).elementOrNull(),
            birthdayTodayVisibilityForViewer = obj.stringOrNull("birthday_today_visibility_for_viewer"),
            hymoTeam = (obj["hymo_team"] as? JsonElement).elementOrNull()
        )
    }

    internal fun parseNoteDict(obj: JsonObject?): NoteDict? {
        if (obj == null) return null
        return NoteDict(
            typename = obj.stringOrNull("__typename"),
            strongId = obj.stringOrNull("strong_id__"),
            noteId = obj.stringOrNull("note_id"),
            isLazyNoteDict = obj.marker("__is_XDTLazyNoteDict", "is_fulfilled__"),
            text = obj.stringOrNull("text"),
            noteStyle = obj.intOrNull("note_style"),
            reactionInfo = parseReactionInfo(obj["reaction_info"] as? JsonObject),
            noteResponseInfo = parseNoteResponseInfo(obj["note_response_info"] as? JsonObject),
            audience = obj.intOrNull("audience"),
            isEmojiOnly = obj.boolOrNull("is_emoji_only"),
            isFirstNote = obj.boolOrNull("is_first_note"),
            externalAttributionUrl = obj.stringOrNull("external_attribution_url"),
            externalContentUri = obj.stringOrNull("external_content_uri"),
            firstNoteBadgeEnabled = obj.boolOrNull("first_note_badge_enabled"),
            expiresAt = obj.longOrNull("expires_at"),
            createdAt = obj.longOrNull("created_at"),
            hasTranslation = obj.boolOrNull("has_translation"),
            updateViewerBirthdayVisibility = obj.boolOrNull("update_viewer_birthday_visibility"),
            authorId = obj.stringOrNull("author_id"),
            isUnseen = obj.boolOrNull("is_unseen"),
            canReply = obj.boolOrNull("can_reply"),
            author = parseAuthor(obj["author"] as? JsonObject),
            customTheme = parseCustomTheme(obj["custom_theme"] as? JsonObject),
            noteCommentInfo = (obj["note_comment_info"] as? JsonElement).elementOrNull()
        )
    }

    private fun parseReactionInfo(obj: JsonObject?): NoteReactionInfo? {
        if (obj == null) return null
        val reactions = (obj["reactions"] as? JsonArray).orEmpty().mapNotNull { it.elementOrNull() }
        val paging = obj["paging_info"] as? JsonObject
        return NoteReactionInfo(
            isEmojiReactionsResponse = obj.marker(
                "__is_XDTNoteEmojiReactionsResponse",
                "is_fulfilled__"
            ),
            reactions = reactions,
            pagingInfo = paging?.let {
                NotePagingInfo(
                    maxId = it.stringOrNull("max_id"),
                    moreAvailable = it.boolOrNull("more_available")
                )
            }
        )
    }

    private fun parseCustomTheme(obj: JsonObject?): NoteCustomTheme? {
        if (obj == null) return null
        return NoteCustomTheme(
            typename = obj.stringOrNull("__typename"),
            isXdtNoteCustomTheme = obj.marker("__is_XDTNoteCustomTheme", "is_fulfilled__"),
            customizationId = obj.stringOrNull("customization_id"),
            backgroundColorHex = obj.stringOrNull("background_color_hex"),
            backgroundColorGradientHexes = obj.stringList("background_color_gradient_hexes"),
            strokeColor = obj.stringOrNull("stroke_color"),
            textColorHex = obj.stringOrNull("text_color_hex"),
            secondaryTextColorHex = obj.stringOrNull("secondary_text_color_hex"),
            activationType = obj.stringOrNull("activation_type"),
            effectActivationType = (obj["effect_activation_type"] as? JsonElement).elementOrNull(),
            customEmoji = obj.stringOrNull("custom_emoji"),
            numUses = obj.intOrNull("num_uses"),
            noteThemeAttributionInfo = (obj["note_theme_attribution_info"] as? JsonElement).elementOrNull(),
            fontStyle = obj.stringOrNull("font_style")
        )
    }

    private fun parseNoteResponseInfo(obj: JsonObject?): NoteResponseInfo? {
        if (obj == null) return null
        return NoteResponseInfo(
            isNoteResponseInfo = obj.marker("__is_XDTNoteResponseInfo", "is_fulfilled__"),
            musicNoteResponseInfo = parseMusicNoteResponseInfo(obj["music_note_response_info"] as? JsonObject),
            listeningNowResponseInfo = parseListeningNowResponseInfo(
                obj["listening_now_response_info"] as? JsonObject
            ),
            locationNoteResponseInfo = (obj["location_note_response_info"] as? JsonElement).elementOrNull(),
            knowledgeGraphNoteResponseInfo = (obj["knowledge_graph_note_response_info"] as? JsonElement).elementOrNull(),
            gameNoteResponseInfo = (obj["game_note_response_info"] as? JsonElement).elementOrNull(),
            gifNoteResponseInfo = (obj["gif_note_response_info"] as? JsonElement).elementOrNull(),
            hyperlinkNoteResponseInfo = (obj["hyperlink_note_response_info"] as? JsonElement).elementOrNull(),
            originalAudioNoteResponseInfo = (obj["original_audio_note_response_info"] as? JsonElement).elementOrNull(),
            noteMusicRecInfo = (obj["note_music_rec_info"] as? JsonElement).elementOrNull(),
            pollNoteResponseInfo = (obj["poll_note_response_info"] as? JsonElement).elementOrNull()
        )
    }

    private fun parseMusicNoteResponseInfo(obj: JsonObject?): MusicNoteResponseInfo? {
        if (obj == null) return null
        return MusicNoteResponseInfo(
            isMusicNoteResponseInfo = obj.marker("__is_XDTMusicNoteResponseInfo", "is_fulfilled__"),
            musicInfo = parseMusicInfo(obj["music_info"] as? JsonObject),
            numSpotifySaves = obj.intOrNull("num_spotify_saves"),
            numDspSaves = obj.intOrNull("num_dsp_saves"),
            isSpotifySaveEligible = obj.boolOrNull("is_spotify_save_eligible"),
            selectedLyrics = obj.stringOrNull("selected_lyrics"),
            dspMetadata = parseDspMetadata(obj["dsp_metadata"] as? JsonObject)
        )
    }

    private fun parseMusicInfo(obj: JsonObject?): MusicInfo? {
        if (obj == null) return null
        return MusicInfo(
            isMusicInfo = obj.marker("__is_XDTMusicInfo", "is_fulfilled__"),
            musicAssetInfo = parseMusicAssetInfo(obj["music_asset_info"] as? JsonObject),
            musicConsumptionInfo = parseMusicConsumptionInfo(obj["music_consumption_info"] as? JsonObject)
        )
    }

    private fun parseMusicAssetInfo(obj: JsonObject?): MusicAssetInfo? {
        if (obj == null) return null
        return MusicAssetInfo(
            isTrackData = obj.marker("__is_XDTTrackData", "is_fulfilled__"),
            id = obj.stringOrNull("id"),
            displayArtist = obj.stringOrNull("display_artist"),
            title = obj.stringOrNull("title"),
            isExplicit = obj.boolOrNull("is_explicit"),
            progressiveDownloadUrl = obj.stringOrNull("progressive_download_url"),
            dashManifest = obj.stringOrNull("dash_manifest"),
            audioAssetId = obj.stringOrNull("audio_asset_id"),
            artistId = obj.stringOrNull("artist_id"),
            audioClusterId = obj.stringOrNull("audio_cluster_id"),
            allowsSaving = obj.boolOrNull("allows_saving"),
            coverArtworkUri = obj.stringOrNull("cover_artwork_uri"),
            coverArtworkThumbnailUri = obj.stringOrNull("cover_artwork_thumbnail_uri"),
            durationInMs = obj.longOrNull("duration_in_ms"),
            hasLyrics = obj.boolOrNull("has_lyrics"),
            lyrics = obj.stringOrNull("lyrics")
        )
    }

    private fun parseMusicConsumptionInfo(obj: JsonObject?): MusicConsumptionInfo? {
        if (obj == null) return null
        return MusicConsumptionInfo(
            isConsumptionInfo = obj.marker("__is_XDTMusicConsumptionInfoDict", "is_fulfilled__"),
            audioAssetStartTimeInMs = obj.longOrNull("audio_asset_start_time_in_ms"),
            overlapDurationInMs = obj.longOrNull("overlap_duration_in_ms"),
            derivedContentId = obj.stringOrNull("derived_content_id"),
            shouldMuteAudio = obj.boolOrNull("should_mute_audio"),
            placeholderProfilePicUrl = obj.stringOrNull("placeholder_profile_pic_url"),
            shouldMuteAudioReason = obj.stringOrNull("should_mute_audio_reason")
        )
    }

    private fun parseDspMetadata(obj: JsonObject?): DspMetadata? {
        if (obj == null) return null
        val tracks = (obj["dsp_track_metadata_list"] as? JsonArray).orEmpty().mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            DspTrackMetadata(
                dspName = item.stringOrNull("dsp_name"),
                hasUserSaved = item.boolOrNull("has_user_saved"),
                dspTrackId = item.stringOrNull("dsp_track_id")
            )
        }
        return DspMetadata(
            isDspMetadata = obj.marker("__is_XDTDSPMetadata", "is_fulfilled__"),
            linkedDsp = (obj["linked_dsp"] as? JsonElement).elementOrNull(),
            dspLinkOptions = obj.stringList("dsp_link_options"),
            dspTrackMetadataList = tracks
        )
    }

    private fun parseListeningNowResponseInfo(obj: JsonObject?): ListeningNowResponseInfo? {
        if (obj == null) return null
        return ListeningNowResponseInfo(
            isListeningNowResponseInfo = obj.marker(
                "__is_XDTListeningNowResponseInfo",
                "is_fulfilled__"
            ),
            listeningNowState = obj.stringOrNull("listening_now_state"),
            musicInfo = parseMusicInfo(obj["music_info"] as? JsonObject),
            numSpotifySaves = obj.intOrNull("num_spotify_saves"),
            numDspSaves = obj.intOrNull("num_dsp_saves"),
            isSpotifySaveEligible = obj.boolOrNull("is_spotify_save_eligible"),
            lastValidTimestamp = obj.longOrNull("last_valid_timestamp"),
            dspMetadata = parseDspMetadata(obj["dsp_metadata"] as? JsonObject)
        )
    }
}

/**
 * Merges sparse tray refreshes with full cached notes. A sparse item or an item with
 * `note_dict:null` never erases a cached full note; a full (non-sparse) response replaces the cache.
 */
class NotesTrayCache {
    private var cached: LinkedHashMap<String, InboxTrayItem> = linkedMapOf()

    @Synchronized
    fun merge(incoming: List<InboxTrayItem>): List<InboxTrayItem> {
        val current = LinkedHashMap(cached)
        val sparseResponse = incoming.any { item ->
            item.isSparseItem == true ||
                (item.inboxTrayItemType == NotesApi.InboxTrayItemType.NOTE.wireValue &&
                    item.noteDict == null)
        }
        val result = LinkedHashMap<String, InboxTrayItem>()
        val next = LinkedHashMap<String, InboxTrayItem>()
        var anonymousIndex = 0
        for (item in incoming) {
            val id = item.inboxTrayItemId
            val key = id?.takeIf { it.isNotBlank() } ?: "anon:${anonymousIndex++}"
            val old = if (id != null) current[id] else null
            val merged = if (item.noteDict == null && old?.noteDict != null) {
                item.copy(
                    noteDict = old.noteDict,
                    isSparseItem = if (item.isSparseItem == true) true else null
                )
            } else {
                item
            }
            result[key] = merged
            if (id != null) next[id] = merged
        }
        if (sparseResponse) {
            for ((id, old) in current) {
                if (!result.containsKey(id)) result[id] = old
            }
        }
        cached = if (sparseResponse) {
            LinkedHashMap(current).apply { putAll(next) }
        } else {
            next
        }
        return result.values.toList()
    }

    @Synchronized
    fun clear() {
        cached = linkedMapOf()
    }

    @Synchronized
    fun snapshot(): List<InboxTrayItem> = cached.values.toList()

    @Synchronized
    fun find(itemId: String): InboxTrayItem? = cached[itemId]
}
