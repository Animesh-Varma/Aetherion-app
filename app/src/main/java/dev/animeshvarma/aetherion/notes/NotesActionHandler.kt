package dev.animeshvarma.aetherion.notes

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

enum class NotesActionClassification {
    READ,
    WRITE
}

enum class NotesApprovalClass {
    SIDE_EFFECT_WRITE,
    DELETE
}

data class NotesActionSpec(
    val action: String,
    val classification: NotesActionClassification,
    val approvalClass: NotesApprovalClass?
)

/**
 * Authoritative host-side action classification. Caller payload fields can never
 * change an action's classification or approval requirement.
 */
object NotesActionRegistry {
    const val PARSE = "notes.parse"
    const val CREATE = "notes.create"
    const val DELETE = "notes.delete"

    private val specs: Map<String, NotesActionSpec> = listOf(
        NotesActionSpec(PARSE, NotesActionClassification.READ, null),
        NotesActionSpec(
            CREATE,
            NotesActionClassification.WRITE,
            NotesApprovalClass.SIDE_EFFECT_WRITE
        ),
        NotesActionSpec(
            DELETE,
            NotesActionClassification.WRITE,
            NotesApprovalClass.DELETE
        )
    ).associateBy { it.action }

    fun specFor(action: String): NotesActionSpec? = specs[action]
    fun classify(action: String): NotesActionClassification? = specFor(action)?.classification
    fun requiredApproval(action: String): NotesApprovalClass? = specFor(action)?.approvalClass
}

/**
 * Explicit host approval grant for a write action. The handler compares it to the
 * authoritative spec for the action; a grant for another action/class does not carry over.
 */
data class NotesApprovalGrant(
    val action: String,
    val approved: Boolean = true,
    val classification: NotesActionClassification? = null,
    val approvalClass: NotesApprovalClass? = null
)

data class NotesActionRequest(
    val action: String,
    val payload: JsonObject = JsonObject(emptyMap()),
    val approval: NotesApprovalGrant? = null
)

data class NotesActionResult(
    val ok: Boolean,
    val fields: JsonObject = JsonObject(emptyMap()),
    val error: NotesError? = null
) {
    fun toJsonObject(): JsonObject = buildJsonObject {
        put("ok", ok)
        error?.let { err ->
            put(
                "error",
                buildJsonObject {
                    put("code", err.code.wire)
                    put("message", err.message)
                    put("retryable", err.retryable)
                }
            )
        }
        for ((key, value) in fields) {
            put(key, value)
        }
    }

    companion object {
        fun success(fields: JsonObject = JsonObject(emptyMap())): NotesActionResult =
            NotesActionResult(ok = true, fields = fields)

        fun failure(error: NotesError): NotesActionResult =
            NotesActionResult(ok = false, error = error)
    }
}

class NotesActionHandler(
    private val client: NotesClient,
    private val noteHistory: NoteHistoryStore? = null,
    private val usernameResolver: suspend (String) -> String? = { null }
) {

    suspend fun handle(request: NotesActionRequest, actor: String? = null): NotesActionResult {
        val spec = NotesActionRegistry.specFor(request.action)
            ?: return NotesActionResult.failure(NotesErrorMapper.notSupported())
        if (spec.classification == NotesActionClassification.WRITE) {
            val grant = request.approval
            val validGrant = grant != null &&
                grant.approved &&
                grant.action == spec.action &&
                grant.classification == spec.classification &&
                grant.approvalClass == spec.approvalClass
            if (!validGrant) {
                return NotesActionResult.failure(NotesErrorMapper.approvalRequired())
            }
        }
        return try {
            when (request.action) {
                NotesActionRegistry.PARSE -> parse(request.payload)
                NotesActionRegistry.CREATE -> create(request.payload, actor)
                NotesActionRegistry.DELETE -> delete(request.payload)
                else -> NotesActionResult.failure(NotesErrorMapper.notSupported())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: InvalidActionPayload) {
            NotesActionResult.failure(NotesErrorMapper.invalidPayload())
        }
    }

    private suspend fun parse(payload: JsonObject): NotesActionResult {
        val scope = (payload.stringField("scope") ?: "profile").lowercase(Locale.ROOT)
        if (scope !in setOf("profile", "inbox_tray", "own")) throw InvalidActionPayload()
        if (scope == "inbox_tray") {
            return when (val result = client.readInboxTray()) {
                is NotesOutcome.Failure -> NotesActionResult.failure(result.error)
                is NotesOutcome.Success -> notesResult(result.value, "inbox_tray")
            }
        }
        if (scope == "own") {
            if (payload.stringField("target_user_id") != null ||
                payload.stringField("target_username") != null
            ) {
                throw InvalidActionPayload()
            }
            val selfId = client.selfUserId()
            if (selfId.isBlank()) return NotesActionResult.failure(NotesErrorMapper.notLoggedIn())
            if (!isNumericId(selfId)) {
                return NotesActionResult.failure(NotesErrorMapper.usernameNotResolved())
            }
            return when (val result = client.readProfileNote(selfId)) {
                is NotesOutcome.Failure -> NotesActionResult.failure(result.error)
                is NotesOutcome.Success -> notesResult(result.value, "own")
            }
        }
        val explicitTargetId = payload.stringField("target_user_id")?.trim()
        val targetUsername = payload.stringField("target_username")?.trim()
        if (explicitTargetId != null && !isNumericId(explicitTargetId)) {
            throw InvalidActionPayload()
        }
        val userId = when {
            explicitTargetId != null -> explicitTargetId
            !targetUsername.isNullOrEmpty() -> {
                val resolved = try {
                    usernameResolver(targetUsername)?.trim()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                if (resolved.isNullOrEmpty() || !isNumericId(resolved)) {
                    return NotesActionResult.failure(NotesErrorMapper.usernameNotResolved())
                }
                resolved
            }
            else -> client.selfUserId()
        }
        if (userId.isBlank()) {
            return NotesActionResult.failure(NotesErrorMapper.notLoggedIn())
        }
        if (!isNumericId(userId)) {
            return NotesActionResult.failure(NotesErrorMapper.usernameNotResolved())
        }
        return when (val result = client.readProfileNote(userId)) {
            is NotesOutcome.Failure -> NotesActionResult.failure(result.error)
            is NotesOutcome.Success -> notesResult(result.value, "profile")
        }
    }

    private fun notesResult(result: InboxTrayResult, source: String): NotesActionResult {
        val notes = result.items
            .filter { it.inboxTrayItemType == NotesApi.InboxTrayItemType.NOTE.wireValue }
            .map { noteItemJson(it, source) }
        return NotesActionResult.success(
            buildJsonObject {
                put("notes", JsonArray(notes))
                put("sparse_item_count", result.sparseItemCount)
                put("from_cache", result.fromCache)
            }
        )
    }

    private suspend fun create(payload: JsonObject, actor: String? = null): NotesActionResult {
        val spec = try {
            parseCreateSpec(payload)
        } catch (_: InvalidActionPayload) {
            return NotesActionResult.failure(NotesErrorMapper.invalidPayload())
        } catch (_: IllegalArgumentException) {
            return NotesActionResult.failure(NotesErrorMapper.invalidPayload())
        }
        return when (val result = client.createNote(spec)) {
            is NotesOutcome.Failure -> NotesActionResult.failure(result.error)
            is NotesOutcome.Success -> {
                val note = result.value.note
                val item = result.value.item
                val noteJson = buildJsonObject {
                    putStringOrNull("note_id", note.noteId)
                    putStringOrNull("inbox_tray_item_id", item.inboxTrayItemId)
                    putStringOrNull("text", note.text)
                    putIntOrNull("note_style", note.noteStyle)
                    putIntOrNull("audience", note.audience)
                    putLongOrNull("created_at", note.createdAt)
                    putLongOrNull("expires_at", note.expiresAt)
                    putBoolOrNull("is_emoji_only", note.isEmojiOnly)
                    putBoolOrNull("can_reply", note.canReply)
                    put("has_music", note.noteResponseInfo?.musicNoteResponseInfo != null)
                    put(
                        "music",
                        note.noteResponseInfo?.musicNoteResponseInfo?.toJsonObject() ?: JsonNull
                    )
                    putStringOrNull("author_id", note.authorId)
                    put("custom_theme", note.customTheme?.toJsonObject() ?: JsonNull)
                    put("success", true)
                }
                runCatching {
                    noteHistory?.record(
                        NoteHistoryEntry(
                            action = NotesActionRegistry.CREATE,
                            plugin = actor ?: "manual",
                            newText = note.text?.takeIf { it.isNotEmpty() } ?: spec.text,
                            noteStyle = note.noteStyle,
                            audience = note.audience,
                            hasMusic = note.noteResponseInfo?.musicNoteResponseInfo != null,
                            hasGif = note.noteResponseInfo?.gifNoteResponseInfo != null
                        )
                    )
                }
                NotesActionResult.success(buildJsonObject { put("note", noteJson) })
            }
        }
    }

    private suspend fun delete(payload: JsonObject): NotesActionResult {
        val explicit = payload.stringField("note_id")?.trim()?.let {
            if (it.isEmpty()) throw InvalidActionPayload()
            it
        }
        if (explicit != null && !isOpaqueNoteId(explicit)) throw InvalidActionPayload()
        val selfId = client.selfUserId()
        val cached = client.cachedOwnNoteId()
        var target = explicit
        if (cached != null) {
            if (target != null && target != cached) {
                return NotesActionResult.failure(NotesErrorMapper.itemIdMismatch())
            }
            target = cached
        } else if (selfId.isNotBlank() && isNumericId(selfId)) {
            // No cached own note id: read current own-note state before any delete.
            when (val state = client.readProfileNote(selfId)) {
                is NotesOutcome.Failure -> return NotesActionResult.failure(state.error)
                is NotesOutcome.Success -> {
                    val ownIds = ownNoteIds(state.value, selfId)
                    if (ownIds.size > 1) {
                        return NotesActionResult.failure(NotesErrorMapper.itemIdUnresolved())
                    }
                    if (ownIds.isEmpty()) {
                        return NotesActionResult.success(
                            buildJsonObject {
                                put("already_absent", true)
                                put("verified", true)
                                put("deleted_item_id", JsonNull)
                            }
                        )
                    }
                    val resolved = ownIds.single()
                    if (target != null && target != resolved) {
                        return NotesActionResult.failure(NotesErrorMapper.itemIdMismatch())
                    }
                    target = resolved
                }
            }
        }
        if (target == null) {
            return NotesActionResult.failure(NotesErrorMapper.itemIdUnresolved())
        }
        val deletedId = target
        return when (val result = client.deleteNote(deletedId)) {
            is NotesOutcome.Failure -> NotesActionResult.failure(result.error)
            is NotesOutcome.Success -> {
                var verified = false
                if (selfId.isNotBlank() && isNumericId(selfId)) {
                    when (val check = client.readProfileNote(selfId)) {
                        is NotesOutcome.Success ->
                            verified = ownNoteIds(check.value, selfId).none { it == deletedId }
                        is NotesOutcome.Failure -> verified = false
                    }
                }
                NotesActionResult.success(
                    buildJsonObject {
                        put("deleted_item_id", deletedId)
                        put("verified", verified)
                    }
                )
            }
        }
    }

    private fun ownNoteIds(result: InboxTrayResult, selfId: String): List<String> {
        return result.items
            .filter { it.inboxTrayItemType == NotesApi.InboxTrayItemType.NOTE.wireValue }
            .mapNotNull { item ->
                val note = item.noteDict ?: return@mapNotNull null
                val author = note.authorId ?: note.author?.id
                if (author != selfId) return@mapNotNull null
                note.noteId?.takeIf { it.isNotBlank() }
            }
            .distinct()
    }

    private fun noteItemJson(item: InboxTrayItem, source: String): JsonObject {
        val note = item.noteDict
        val responseInfo = note?.noteResponseInfo
        return buildJsonObject {
            putStringOrNull("note_id", note?.noteId ?: item.inboxTrayItemId)
            putStringOrNull("inbox_tray_item_id", item.inboxTrayItemId)
            putStringOrNull("author_id", note?.authorId ?: note?.author?.id)
            putStringOrNull("author_username", note?.author?.username)
            putStringOrNull("author_full_name", note?.author?.fullName)
            putStringOrNull("text", note?.text)
            putIntOrNull("note_style", note?.noteStyle)
            putIntOrNull("audience", note?.audience)
            putBoolOrNull("is_emoji_only", note?.isEmojiOnly)
            putBoolOrNull("is_first_note", note?.isFirstNote)
            putBoolOrNull("is_unseen", note?.isUnseen)
            putBoolOrNull("can_reply", note?.canReply)
            putLongOrNull("expires_at", note?.expiresAt)
            putLongOrNull("created_at", note?.createdAt)
            put("custom_theme", note?.customTheme?.toJsonObject() ?: JsonNull)
            put("music", responseInfo?.musicNoteResponseInfo?.toJsonObject() ?: JsonNull)
            put(
                "listening_now",
                responseInfo?.listeningNowResponseInfo?.toJsonObject() ?: JsonNull
            )
            put("gif", responseInfo?.gifNoteResponseInfo ?: JsonNull)
            put("location", responseInfo?.locationNoteResponseInfo ?: JsonNull)
            put("sparse", item.isSparseItem == true || note == null)
            put("source", source)
        }
    }

    private fun parseCreateSpec(payload: JsonObject): NoteCreateSpec {
        val text = payload.stringField("text", required = true) ?: throw InvalidActionPayload()
        var noteStyle: NotesApi.NoteStyle? = null
        var customization: NoteCustomization? = null
        val colorElement = payload["color"]
        when {
            colorElement == null || colorElement is JsonNull -> Unit
            colorElement is JsonObject -> {
                customization = parseCustomization(colorElement)
            }
            colorElement is JsonPrimitive && colorElement.isString -> {
                if (colorElement.content != "default") throw InvalidActionPayload()
            }
            colorElement is JsonPrimitive -> {
                val styleValue = colorElement.content.toIntOrNull() ?: throw InvalidActionPayload()
                noteStyle = NotesApi.NoteStyle.fromWire(styleValue) ?: throw InvalidActionPayload()
            }
            else -> throw InvalidActionPayload()
        }
        val music = payload.objectField("music")?.let { parseMusic(it) }
        val location = payload.objectField("location")?.let { parseLocation(it) }
        val gif = payload.objectField("gif")?.let { parseGif(it) }
        val visibility = payload.stringField("visibility") ?: "ALL"
        val audience = NotesApi.NoteAudience.fromVisibility(visibility)
            ?: throw InvalidActionPayload()
        val commentsEnabled = payload.boolField("comments_enabled")
        val externalContentUri = payload.stringField("external_content_uri")
        val externalAttributionUrl = payload.stringField("external_attribution_url")
        return NoteCreateSpec(
            text = text,
            audience = audience,
            noteStyle = noteStyle,
            customization = customization,
            music = music,
            location = location,
            gif = gif,
            creationSource = NotesApi.NoteCreationSource.COMPOSER,
            commentsEnabled = commentsEnabled,
            externalContentUri = externalContentUri,
            externalAttributionUrl = externalAttributionUrl
        )
    }

    private fun parseCustomization(obj: JsonObject): NoteCustomization {
        val activation = obj.stringField("activation_type", required = true)
            ?: throw InvalidActionPayload()
        if (NotesApi.NoteActivationType.fromWire(activation) == null) {
            throw InvalidActionPayload()
        }
        return NoteCustomization(
            textColorHex = obj.stringField("text_color_hex", required = true)
                ?: throw InvalidActionPayload(),
            secondaryTextColorHex = obj.stringField("secondary_text_color_hex", required = true)
                ?: throw InvalidActionPayload(),
            backgroundColorHex = obj.stringField("background_color_hex", required = true)
                ?: throw InvalidActionPayload(),
            activationType = activation,
            fontStyle = obj.stringField("font_style"),
            customizationId = obj.stringField("customization_id"),
            customEmoji = obj.stringField("custom_emoji")
        )
    }

    private fun parseMusic(obj: JsonObject): MusicNoteCreateInfo {
        val applySource = obj.intField("audio_apply_source")
            ?: NotesApi.AudioApplySource.MUSIC_PICKER.wireValue
        if (NotesApi.AudioApplySource.fromWire(applySource) == null) throw InvalidActionPayload()
        return MusicNoteCreateInfo(
            startTime = obj.intField("start_time") ?: throw InvalidActionPayload(),
            audioClusterId = obj.stringField("audio_cluster_id", required = true)
                ?: throw InvalidActionPayload(),
            selectedLyrics = obj.stringField("selected_lyrics"),
            duration = obj.intField("duration") ?: throw InvalidActionPayload(),
            audioAssetId = obj.stringField("audio_asset_id", required = true)
                ?: throw InvalidActionPayload(),
            audioApplySource = applySource,
            browseSessionId = obj.stringField("browse_session_id", required = true)
                ?: throw InvalidActionPayload(),
            alacornSessionId = obj.stringField("alacorn_session_id", required = true)
                ?: throw InvalidActionPayload()
        )
    }

    private fun parseLocation(obj: JsonObject): LocationNoteCreateInfo {
        val idType = obj.stringField("location_id_type")
            ?: NotesApi.NoteLocationIdType.META_PLACE_ID.wireValue
        if (NotesApi.NoteLocationIdType.fromWire(idType) == null) throw InvalidActionPayload()
        return LocationNoteCreateInfo(
            longitude = obj.doubleField("longitude") ?: throw InvalidActionPayload(),
            locationIdType = idType,
            locationId = obj.stringField("location_id", required = true)
                ?: throw InvalidActionPayload(),
            latitude = obj.doubleField("latitude") ?: throw InvalidActionPayload()
        )
    }

    private fun parseGif(obj: JsonObject): GifNoteCreateInfo = GifNoteCreateInfo(
        isSticker = obj.boolField("is_sticker"),
        gifMediaId = obj.stringField("gif_media_id", required = true)
            ?: throw InvalidActionPayload()
    )

    private fun isNumericId(value: String): Boolean =
        value.isNotEmpty() && value.length <= 32 && value.all { it in '0'..'9' }

    private fun isOpaqueNoteId(value: String): Boolean =
        value.length in 8..64 && value.all { it.isLetterOrDigit() || it == '_' || it == '-' }
}

private class InvalidActionPayload : Exception()

private fun JsonObject.stringField(key: String, required: Boolean = false): String? {
    val element = this[key]
    if (element == null || element is JsonNull) {
        if (required) throw InvalidActionPayload()
        return null
    }
    val primitive = element as? JsonPrimitive ?: throw InvalidActionPayload()
    if (!primitive.isString) throw InvalidActionPayload()
    return primitive.content
}

private fun JsonObject.objectField(key: String): JsonObject? {
    val element = this[key]
    if (element == null || element is JsonNull) return null
    return element as? JsonObject ?: throw InvalidActionPayload()
}

private fun JsonObject.boolField(key: String): Boolean? {
    val element = this[key]
    if (element == null || element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: throw InvalidActionPayload()
    return primitive.booleanOrNull ?: throw InvalidActionPayload()
}

private fun JsonObject.intField(key: String): Int? {
    val element = this[key]
    if (element == null || element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: throw InvalidActionPayload()
    return primitive.content.toIntOrNull() ?: throw InvalidActionPayload()
}

private fun JsonObject.doubleField(key: String): Double? {
    val element = this[key]
    if (element == null || element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: throw InvalidActionPayload()
    return primitive.content.toDoubleOrNull() ?: throw InvalidActionPayload()
}

private fun JsonObjectBuilder.putStringOrNull(key: String, value: String?) {
    put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

private fun JsonObjectBuilder.putIntOrNull(key: String, value: Int?) {
    put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

private fun JsonObjectBuilder.putLongOrNull(key: String, value: Long?) {
    put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

private fun JsonObjectBuilder.putBoolOrNull(key: String, value: Boolean?) {
    put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

private fun NoteCustomTheme.toJsonObject(): JsonObject = buildJsonObject {
    putStringOrNull("__typename", typename)
    putStringOrNull("customization_id", customizationId)
    putStringOrNull("background_color_hex", backgroundColorHex)
    put(
        "background_color_gradient_hexes",
        JsonArray(backgroundColorGradientHexes.map(::JsonPrimitive))
    )
    putStringOrNull("stroke_color", strokeColor)
    putStringOrNull("text_color_hex", textColorHex)
    putStringOrNull("secondary_text_color_hex", secondaryTextColorHex)
    putStringOrNull("activation_type", activationType)
    put("effect_activation_type", effectActivationType ?: JsonNull)
    putStringOrNull("custom_emoji", customEmoji)
    putIntOrNull("num_uses", numUses)
    put("note_theme_attribution_info", noteThemeAttributionInfo ?: JsonNull)
    putStringOrNull("font_style", fontStyle)
}

private fun MusicInfo.toJsonObject(): JsonObject = buildJsonObject {
    musicAssetInfo?.let { asset ->
        put(
            "music_asset_info",
            buildJsonObject {
                putStringOrNull("id", asset.id)
                putStringOrNull("display_artist", asset.displayArtist)
                putStringOrNull("title", asset.title)
                putBoolOrNull("is_explicit", asset.isExplicit)
                putStringOrNull("audio_asset_id", asset.audioAssetId)
                putStringOrNull("audio_cluster_id", asset.audioClusterId)
                putLongOrNull("duration_in_ms", asset.durationInMs)
                putStringOrNull("cover_artwork_uri", asset.coverArtworkUri)
                putStringOrNull("cover_artwork_thumbnail_uri", asset.coverArtworkThumbnailUri)
                putBoolOrNull("allows_saving", asset.allowsSaving)
                putBoolOrNull("has_lyrics", asset.hasLyrics)
            }
        )
    } ?: put("music_asset_info", JsonNull)
    musicConsumptionInfo?.let { consumption ->
        put(
            "music_consumption_info",
            buildJsonObject {
                putLongOrNull(
                    "audio_asset_start_time_in_ms",
                    consumption.audioAssetStartTimeInMs
                )
                putLongOrNull("overlap_duration_in_ms", consumption.overlapDurationInMs)
                putStringOrNull("derived_content_id", consumption.derivedContentId)
                putBoolOrNull("should_mute_audio", consumption.shouldMuteAudio)
                putStringOrNull("should_mute_audio_reason", consumption.shouldMuteAudioReason)
            }
        )
    } ?: put("music_consumption_info", JsonNull)
}

private fun MusicNoteResponseInfo.toJsonObject(): JsonObject = buildJsonObject {
    put("music_info", musicInfo?.toJsonObject() ?: JsonNull)
    putIntOrNull("num_spotify_saves", numSpotifySaves)
    putIntOrNull("num_dsp_saves", numDspSaves)
    putBoolOrNull("is_spotify_save_eligible", isSpotifySaveEligible)
    putStringOrNull("selected_lyrics", selectedLyrics)
    dspMetadata?.let { dsp ->
        put(
            "dsp_metadata",
            buildJsonObject {
                put("linked_dsp", dsp.linkedDsp ?: JsonNull)
                put("dsp_link_options", JsonArray(dsp.dspLinkOptions.map(::JsonPrimitive)))
                put(
                    "dsp_track_metadata_list",
                    JsonArray(
                        dsp.dspTrackMetadataList.map { track ->
                            buildJsonObject {
                                putStringOrNull("dsp_name", track.dspName)
                                putBoolOrNull("has_user_saved", track.hasUserSaved)
                                putStringOrNull("dsp_track_id", track.dspTrackId)
                            }
                        }
                    )
                )
            }
        )
    } ?: put("dsp_metadata", JsonNull)
}

private fun ListeningNowResponseInfo.toJsonObject(): JsonObject = buildJsonObject {
    putStringOrNull("listening_now_state", listeningNowState)
    put("music_info", musicInfo?.toJsonObject() ?: JsonNull)
    putIntOrNull("num_spotify_saves", numSpotifySaves)
    putIntOrNull("num_dsp_saves", numDspSaves)
    putBoolOrNull("is_spotify_save_eligible", isSpotifySaveEligible)
    putLongOrNull("last_valid_timestamp", lastValidTimestamp)
}
