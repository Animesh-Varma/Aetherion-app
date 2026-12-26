package dev.animeshvarma.aetherion.notes

import dev.animeshvarma.aetherion.network.InstagramApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.ResponseBody
import retrofit2.Response
import java.util.UUID

/**
 * Captured v460 protocol constants for the Notes composer picker helpers.
 */
object NotesPickerProtocol {
    const val MUSIC_PRODUCT = "music_notes"
    const val MUSIC_CLIP_DURATION_MS = 30000
    const val GIF_REQUEST_SURFACE = "direct"
    const val GIF_MEDIA_TYPES = "[\"giphy_gifs\"]"
    const val CLOSE_FRIENDS_IS_LIST_CREATION = "false"
    const val CLOSE_FRIENDS_PAGINATION_ENABLED = "true"
    const val CLOSE_FRIENDS_PAGE_SIZE = "40"
    const val STATUS_OK = "ok"
}

data class MusicPickerSelection(
    val browseSessionId: String,
    val alacornSessionId: String,
    val audioAssetId: String,
    val audioClusterId: String,
    val startTime: Int,
    val duration: Int,
    val audioApplySource: Int,
    val title: String = "",
    val artist: String = "",
    val coverArtworkUri: String = ""
) {
    fun toMusicNoteCreateInfo(selectedLyrics: String? = null): MusicNoteCreateInfo =
        MusicNoteCreateInfo(
            startTime = startTime,
            audioClusterId = audioClusterId,
            selectedLyrics = selectedLyrics,
            duration = duration,
            audioAssetId = audioAssetId,
            audioApplySource = audioApplySource,
            browseSessionId = browseSessionId,
            alacornSessionId = alacornSessionId
        )

    /** Ephemeral Scripts-field value for a picked track (never persisted). */
    fun toFieldJson(): JsonObject = buildJsonObject {
        put("start_time", JsonPrimitive(startTime))
        put("duration", JsonPrimitive(duration))
        put("audio_asset_id", JsonPrimitive(audioAssetId))
        put("audio_cluster_id", JsonPrimitive(audioClusterId))
        put("audio_apply_source", JsonPrimitive(audioApplySource))
        put("browse_session_id", JsonPrimitive(browseSessionId))
        put("alacorn_session_id", JsonPrimitive(alacornSessionId))
        put("title", JsonPrimitive(title))
        put("display_artist", JsonPrimitive(artist))
        put("cover_artwork_uri", JsonPrimitive(coverArtworkUri))
    }
}

data class PlaceSelection(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val locationIdType: String = NotesApi.NoteLocationIdType.META_PLACE_ID.wireValue,
    val name: String? = null,
    val subtitle: String? = null
) {
    fun toLocationNoteCreateInfo(): LocationNoteCreateInfo =
        LocationNoteCreateInfo(
            longitude = longitude,
            locationIdType = locationIdType,
            locationId = id,
            latitude = latitude
        )
}

data class GifSelection(
    val id: String,
    val isSticker: Boolean?
) {
    /**
     * The captured create request sent `is_sticker:null` for a normal GIF picked from the
     * first popular result; only a known sticker flag is forwarded as true.
     */
    fun toGifNoteCreateInfo(): GifNoteCreateInfo =
        GifNoteCreateInfo(
            isSticker = if (isSticker == true) true else null,
            gifMediaId = id
        )
}

data class CloseFriendUser(
    val id: String,
    val username: String? = null,
    val fullName: String? = null
)

data class CloseFriendsLists(
    val members: List<CloseFriendUser>,
    val suggestedUsers: List<CloseFriendUser>,
    val closeFriendsCount: Int? = null
)

object NotesPickerParsers {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonObject.str(key: String): String? {
        val element = this[key] ?: return null
        if (element is JsonNull) return null
        return (element as? JsonPrimitive)?.contentOrNullSafe()
    }

    private fun JsonObject.int(key: String): Int? {
        val element = this[key] ?: return null
        if (element is JsonNull) return null
        return (element as? JsonPrimitive)?.intOrNull
    }

    private fun JsonPrimitive.contentOrNullSafe(): String? =
        if (this is JsonNull) null else content

    fun parseMusicBrowserResponse(
        body: String,
        browseSessionId: String,
        clipDurationMs: Int = NotesPickerProtocol.MUSIC_CLIP_DURATION_MS
    ): MusicPickerSelection? = parseMusicBrowserTracks(
        body = body,
        browseSessionId = browseSessionId,
        clipDurationMs = clipDurationMs
    ).firstOrNull()

    /**
     * Collects every usable track from the audio-browser response, preserving order and
     * deduplicating by audio asset id. Display metadata is kept for the native picker UI.
     */
    fun parseMusicBrowserTracks(
        body: String,
        browseSessionId: String,
        clipDurationMs: Int = NotesPickerProtocol.MUSIC_CLIP_DURATION_MS
    ): List<MusicPickerSelection> {
        if (body.isBlank() || browseSessionId.isBlank() || clipDurationMs <= 0) return emptyList()
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        val alacornSessionId = root.str("alacorn_session_id")?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return emptyList()
        val items = root["items"] as? JsonArray ?: return emptyList()
        val tracks = LinkedHashMap<String, MusicPickerSelection>()

        fun addFrom(track: JsonObject, item: JsonObject?) {
            val selection = selectionFromTrack(
                track = track,
                browseSessionId = browseSessionId,
                alacornSessionId = alacornSessionId,
                clipDurationMs = clipDurationMs
            ) ?: return
            if (tracks.containsKey(selection.audioAssetId)) return
            val title = selection.title.ifBlank {
                item?.str("title")?.trim().orEmpty()
            }
            val artist = selection.artist.ifBlank {
                item?.str("display_artist")?.trim().orEmpty()
            }
            tracks[selection.audioAssetId] = selection.copy(title = title, artist = artist)
        }

        for (itemElement in items) {
            val item = itemElement as? JsonObject ?: continue
            val previews = ((item["playlist"] as? JsonObject)?.get("preview_items") as? JsonArray)
                ?: (item["preview_items"] as? JsonArray)
            if (previews != null) {
                for (previewElement in previews) {
                    val preview = previewElement as? JsonObject ?: continue
                    val track = preview["track"] as? JsonObject ?: continue
                    addFrom(track, item)
                }
            }
            val directTrack = item["track"] as? JsonObject
            if (directTrack != null) {
                addFrom(directTrack, item)
            } else if (previews == null &&
                !item.str("audio_asset_id").isNullOrBlank() &&
                !item.str("audio_cluster_id").isNullOrBlank()
            ) {
                addFrom(item, item)
            }
        }
        return tracks.values.toList()
    }

    private fun selectionFromTrack(
        track: JsonObject,
        browseSessionId: String,
        alacornSessionId: String,
        clipDurationMs: Int
    ): MusicPickerSelection? {
        val audioAssetId = track.str("audio_asset_id")?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null
        val audioClusterId = track.str("audio_cluster_id")?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null
        val highlights = track["highlight_start_times_in_ms"] as? JsonArray
        var startTime = 0
        if (highlights != null) {
            for (element in highlights) {
                val value = (element as? JsonPrimitive)?.intOrNull
                if (value != null && value >= 0) {
                    startTime = value
                    break
                }
            }
        }
        return MusicPickerSelection(
            browseSessionId = browseSessionId,
            alacornSessionId = alacornSessionId,
            audioAssetId = audioAssetId,
            audioClusterId = audioClusterId,
            startTime = startTime,
            duration = clipDurationMs,
            audioApplySource = NotesApi.AudioApplySource.MUSIC_PICKER.wireValue,
            title = track.str("title")?.trim().orEmpty(),
            artist = track.str("display_artist")?.trim().orEmpty(),
            coverArtworkUri = track.str("cover_artwork_uri")?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: track.str("cover_artwork_thumbnail_uri")?.trim().orEmpty()
        )
    }

    fun parseGifSearch(body: String): GifSelection? {
        if (body.isBlank()) return null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val results = root["results"] as? JsonObject ?: return null
        val gifs = results["giphy_gifs"] as? JsonArray ?: return null
        for (element in gifs) {
            val obj = element as? JsonObject ?: continue
            val id = obj.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val stickerElement = obj["is_sticker"]
            val isSticker = if (stickerElement == null || stickerElement is JsonNull) {
                null
            } else {
                val primitive = stickerElement as? JsonPrimitive
                primitive?.booleanOrNull ?: primitive?.intOrNull?.let { it != 0 }
            }
            return GifSelection(id = id, isSticker = isSticker)
        }
        return null
    }

    fun parseCloseFriends(body: String): CloseFriendsLists? {
        if (body.isBlank()) return null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val status = root.str("status")
        if (status != null && status != NotesPickerProtocol.STATUS_OK) return null
        fun users(array: JsonArray?): List<CloseFriendUser> =
            array.orEmpty().mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val id = obj.str("id")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: obj.int("pk")?.let { it.toString() }
                    ?: return@mapNotNull null
                CloseFriendUser(
                    id = id,
                    username = obj.str("username"),
                    fullName = obj.str("full_name")
                )
            }
        return CloseFriendsLists(
            members = users(root["members"] as? JsonArray),
            suggestedUsers = users(root["suggested_users"] as? JsonArray),
            closeFriendsCount = root.int("fb_close_friends_count")
        )
    }

    fun parseStatusOk(body: String): Boolean {
        if (body.isBlank()) return false
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return false
        return root.str("status") == NotesPickerProtocol.STATUS_OK
    }
}

data class PickerHttpResponse(
    val httpCode: Int,
    val body: String
)

interface NotesPickerTransport {
    suspend fun musicBrowser(uuid: String, browseSessionId: String): PickerHttpResponse
    suspend fun placeSearch(variablesJson: String): PickerHttpResponse
    suspend fun gifSearch(
        requestSurface: String,
        query: String,
        mediaTypes: String
    ): PickerHttpResponse
    suspend fun closeFriendsMembers(
        isListCreation: String,
        paginationEnabled: String,
        pageSize: String
    ): PickerHttpResponse
}

class InstagramNotesPickerTransport(
    private val apiClient: InstagramApiClient
) : NotesPickerTransport {
    override suspend fun musicBrowser(
        uuid: String,
        browseSessionId: String
    ): PickerHttpResponse = unwrap {
        apiClient.postMusicNotesAudioBrowser(
            product = NotesPickerProtocol.MUSIC_PRODUCT,
            uuid = uuid,
            browseSessionId = browseSessionId
        )
    }

    override suspend fun placeSearch(variablesJson: String): PickerHttpResponse = unwrap {
        apiClient.postNotesGraphQl(
            friendlyName = NotesApi.Operations.PLACE_SEARCH,
            rootField = NotesApi.RootFields.PLACE_SEARCH,
            docId = NotesApi.DocIds.PLACE_SEARCH,
            variablesJson = variablesJson,
            clientEndpoint = NotesApi.ClientEndpoints.PLACE_PICKER
        )
    }

    override suspend fun gifSearch(
        requestSurface: String,
        query: String,
        mediaTypes: String
    ): PickerHttpResponse = unwrap {
        apiClient.getStoryMediaSearchKeyedFormat(
            requestSurface = requestSurface,
            query = query,
            mediaTypes = mediaTypes
        )
    }

    override suspend fun closeFriendsMembers(
        isListCreation: String,
        paginationEnabled: String,
        pageSize: String
    ): PickerHttpResponse = unwrap {
        apiClient.getPrivateStoriesMembers(
            isListCreation = isListCreation,
            paginationEnabled = paginationEnabled,
            pageSize = pageSize
        )
    }

    private suspend fun unwrap(
        call: suspend () -> Response<ResponseBody>
    ): PickerHttpResponse {
        val response = call()
        return PickerHttpResponse(
            httpCode = response.code(),
            body = apiClient.readRaw(response)
        )
    }
}

/**
 * Native helper flows for Notes composer pickers and visibility:
 * first music track, place search, first GIF, and Close Friends list/add/remove.
 * All results are structured; nothing logs raw IDs, titles, queries or bodies.
 */
class NotesPickerClient(
    private val transport: NotesPickerTransport,
    private val deviceIdProvider: () -> String,
    private val newBrowseSessionId: () -> String = { UUID.randomUUID().toString() },
    private val newRankToken: () -> String = { UUID.randomUUID().toString() },
    private val clipDurationMs: Int = NotesPickerProtocol.MUSIC_CLIP_DURATION_MS
) {
    suspend fun fetchMusicTracks(): NotesOutcome<List<MusicPickerSelection>> {
        val deviceId = deviceIdProvider().trim()
        if (deviceId.isEmpty()) return NotesOutcome.Failure(NotesErrorMapper.notLoggedIn())
        val browseSessionId = newBrowseSessionId().trim()
        if (browseSessionId.isEmpty()) {
            return NotesOutcome.Failure(NotesErrorMapper.invalidPayload())
        }
        val response = request { transport.musicBrowser(deviceId, browseSessionId) }
        if (response is NotesOutcome.Failure) return response
        val http = (response as NotesOutcome.Success).value
        checkHttp(http)?.let { return it }
        val tracks = NotesPickerParsers.parseMusicBrowserTracks(
            body = http.body,
            browseSessionId = browseSessionId,
            clipDurationMs = clipDurationMs
        )
        if (tracks.isEmpty()) {
            return NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        }
        return NotesOutcome.Success(tracks)
    }

    suspend fun fetchFirstMusicTrack(): NotesOutcome<MusicPickerSelection> =
        when (val result = fetchMusicTracks()) {
            is NotesOutcome.Failure -> result
            is NotesOutcome.Success -> NotesOutcome.Success(result.value.first())
        }

    suspend fun searchFirstPlace(searchQuery: String): NotesOutcome<PlaceSelection> {
        val cleanQuery = searchQuery.trim()
        if (cleanQuery.isEmpty()) return NotesOutcome.Failure(NotesErrorMapper.invalidPayload())
        val rankToken = newRankToken().trim()
        if (rankToken.isEmpty()) return NotesOutcome.Failure(NotesErrorMapper.invalidPayload())
        val variables = runCatching {
            NotesPayloadBuilders.buildPlaceSearchVariablesJson(cleanQuery, rankToken)
        }.getOrElse { return NotesOutcome.Failure(NotesErrorMapper.invalidPayload()) }
        val response = request { transport.placeSearch(variables) }
        if (response is NotesOutcome.Failure) return response
        val http = (response as NotesOutcome.Success).value
        checkHttp(http)?.let { return it }
        val parsed = runCatching {
            NotesResponseParser.parsePlaceSearch(http.body)
        }.getOrElse { null } ?: return NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        val candidates = buildList {
            addAll(parsed.metaPlaces)
            parsed.pinnedMetaPlace?.let { add(it) }
        }
        val place = candidates.firstOrNull { place ->
            place.id.isNotBlank() && place.latitude != null && place.longitude != null
        } ?: return NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        return NotesOutcome.Success(
            PlaceSelection(
                id = place.id,
                latitude = place.latitude!!,
                longitude = place.longitude!!,
                name = place.name,
                subtitle = place.subtitle
            )
        )
    }

    suspend fun fetchFirstGif(query: String = ""): NotesOutcome<GifSelection> {
        val response = request {
            transport.gifSearch(
                requestSurface = NotesPickerProtocol.GIF_REQUEST_SURFACE,
                query = query,
                mediaTypes = NotesPickerProtocol.GIF_MEDIA_TYPES
            )
        }
        if (response is NotesOutcome.Failure) return response
        val http = (response as NotesOutcome.Success).value
        checkHttp(http)?.let { return it }
        val gif = NotesPickerParsers.parseGifSearch(http.body)
            ?: return NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        return NotesOutcome.Success(gif)
    }

    suspend fun listCloseFriends(): NotesOutcome<CloseFriendsLists> {
        val response = request {
            transport.closeFriendsMembers(
                isListCreation = NotesPickerProtocol.CLOSE_FRIENDS_IS_LIST_CREATION,
                paginationEnabled = NotesPickerProtocol.CLOSE_FRIENDS_PAGINATION_ENABLED,
                pageSize = NotesPickerProtocol.CLOSE_FRIENDS_PAGE_SIZE
            )
        }
        if (response is NotesOutcome.Failure) return response
        val http = (response as NotesOutcome.Success).value
        checkHttp(http)?.let { return it }
        val lists = NotesPickerParsers.parseCloseFriends(http.body)
            ?: return NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        return NotesOutcome.Success(lists)
    }

    private suspend fun request(
        call: suspend () -> PickerHttpResponse
    ): NotesOutcome<PickerHttpResponse> {
        return try {
            NotesOutcome.Success(call())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            NotesOutcome.Failure(NotesErrorMapper.networkError())
        }
    }

    private fun checkHttp(http: PickerHttpResponse): NotesOutcome.Failure? {
        NotesErrorMapper.mapHttpOrBody(http.httpCode, http.body)?.let { error ->
            return NotesOutcome.Failure(error)
        }
        if (http.httpCode !in 200..299) {
            return NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        }
        return null
    }

    private fun isNumericUserId(value: String): Boolean =
        value.isNotEmpty() && value.length <= 32 && value.all { it in '0'..'9' }
}
