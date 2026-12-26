package dev.animeshvarma.aetherion.notes

import dev.animeshvarma.aetherion.network.InstagramApiClient
import dev.animeshvarma.aetherion.util.Constants
import kotlinx.coroutines.CancellationException

data class NotesGraphQlHttpResult(
    val httpCode: Int,
    val body: String
)

interface NotesGraphQlTransport {
    suspend fun post(
        friendlyName: String,
        rootField: String,
        docId: String,
        variablesJson: String,
        clientEndpoint: String? = null
    ): NotesGraphQlHttpResult
}

class InstagramNotesTransport(
    private val apiClient: InstagramApiClient
) : NotesGraphQlTransport {
    override suspend fun post(
        friendlyName: String,
        rootField: String,
        docId: String,
        variablesJson: String,
        clientEndpoint: String?
    ): NotesGraphQlHttpResult {
        val response = apiClient.postNotesGraphQl(
            friendlyName = friendlyName,
            rootField = rootField,
            docId = docId,
            variablesJson = variablesJson,
            clientEndpoint = clientEndpoint
        )
        return NotesGraphQlHttpResult(
            httpCode = response.code(),
            body = apiClient.readRaw(response)
        )
    }
}

data class InboxTrayResult(
    val items: List<InboxTrayItem>,
    val metadata: InboxTrayMetadata? = null,
    val sparseItemCount: Int = 0,
    val fromCache: Boolean = false
) {
    fun noteItems(): List<InboxTrayItem> = items.filter { item ->
        item.inboxTrayItemType == NotesApi.InboxTrayItemType.NOTE.wireValue
    }
}

data class CreateNoteResult(
    val item: InboxTrayItem,
    val note: NoteDict
)

data class DeleteNoteResult(
    val deletedItemId: String
)

class NotesClient(
    private val transport: NotesGraphQlTransport,
    private val selfUserIdProvider: () -> String = { "" },
    private val selfUsernameProvider: () -> String = { "" },
    private val trayCache: NotesTrayCache = NotesTrayCache()
) {
    @Volatile
    private var ownNoteId: String? = null

    @Volatile
    private var ownNoteExpiresAt: Long? = null

    fun selfUserId(): String = selfUserIdProvider().trim()
    fun selfUsername(): String = selfUsernameProvider().trim().removePrefix("@")

    @Synchronized
    fun cachedOwnNoteId(): String? {
        val id = ownNoteId?.takeIf { it.isNotBlank() } ?: return null
        val expires = ownNoteExpiresAt ?: return id
        // Captured expiry is epoch seconds (~1.79e9); accept already-ms values too.
        if (expires >= 1_000_000_000L) {
            val expiresMs = if (expires <= 9_999_999_999L) expires * 1000L else expires
            if (expiresMs <= System.currentTimeMillis()) {
                ownNoteId = null
                ownNoteExpiresAt = null
                return null
            }
        }
        return id
    }

    @Synchronized
    fun cachedOwnNoteExpiresAt(): Long? = ownNoteExpiresAt

    @Synchronized
    fun rememberOwnNoteId(noteId: String, expiresAt: Long? = null) {
        if (noteId.isBlank()) return
        ownNoteId = noteId
        ownNoteExpiresAt = expiresAt
    }

    @Synchronized
    fun clearOwnNoteId() {
        ownNoteId = null
        ownNoteExpiresAt = null
    }

    suspend fun readInboxTray(
        clientKnownIds: List<String> = emptyList(),
        clientEndpoint: String = NotesApi.ClientEndpoints.MAIN_FEED
    ): NotesOutcome<InboxTrayResult> {
        val variables = runCatching {
            NotesPayloadBuilders.buildInboxTrayRequestVariablesJson(clientKnownIds)
        }.getOrElse { return NotesOutcome.Failure(NotesErrorMapper.invalidPayload()) }
        val result = execute(
            friendlyName = NotesApi.Operations.INBOX_TRAY,
            rootField = NotesApi.RootFields.INBOX_TRAY,
            docId = NotesApi.DocIds.INBOX_TRAY,
            variablesJson = variables,
            clientEndpoint = clientEndpoint
        ) { body ->
            NotesResponseParser.parseInboxTray(body, NotesApi.RootFields.INBOX_TRAY)
        }
        if (result is NotesOutcome.Failure) return result
        val parsed = (result as NotesOutcome.Success).value
        if (parsed.success == false || !parsed.exceptionMessage.isNullOrBlank()) {
            return NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        }
        val merged = trayCache.merge(parsed.items)
        rememberOwnNoteFromItems(merged)
        val sparseCount = parsed.items.count { item ->
            item.isSparseItem == true || isSparseNoteItem(item)
        }
        return NotesOutcome.Success(
            InboxTrayResult(
                items = merged,
                metadata = parsed.metadata,
                sparseItemCount = sparseCount,
                fromCache = sparseCount > 0
            )
        )
    }

    suspend fun readProfileNote(
        userId: String,
        clientEndpoint: String? = null
    ): NotesOutcome<InboxTrayResult> {
        val variables = runCatching {
            NotesPayloadBuilders.buildInboxTrayRequestForUserVariablesJson(userId)
        }.getOrElse { return NotesOutcome.Failure(NotesErrorMapper.invalidPayload()) }
        val cleanUserId = userId.trim()
        val endpoint = clientEndpoint ?: if (cleanUserId == selfUserId() && cleanUserId.isNotBlank()) {
            NotesApi.ClientEndpoints.PROFILE_SELF
        } else {
            NotesApi.ClientEndpoints.SEARCH_TYPEAHEAD
        }
        val result = execute(
            friendlyName = NotesApi.Operations.INBOX_TRAY_FOR_USER,
            rootField = NotesApi.RootFields.INBOX_TRAY_FOR_USER,
            docId = NotesApi.DocIds.INBOX_TRAY_FOR_USER,
            variablesJson = variables,
            clientEndpoint = endpoint
        ) { body ->
            NotesResponseParser.parseInboxTray(body, NotesApi.RootFields.INBOX_TRAY_FOR_USER)
        }
        if (result is NotesOutcome.Failure) return result
        val parsed = (result as NotesOutcome.Success).value
        if (parsed.success == false || !parsed.exceptionMessage.isNullOrBlank()) {
            return NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        }
        if (cleanUserId == selfUserId() && cleanUserId.isNotBlank()) {
            val fullOwn = parsed.items.firstOrNull { item ->
                item.inboxTrayItemType == NotesApi.InboxTrayItemType.NOTE.wireValue &&
                    item.noteDict?.authorId == cleanUserId &&
                    !item.noteDict?.noteId.isNullOrBlank()
            }
            if (fullOwn?.noteDict?.noteId != null) {
                rememberOwnNoteId(fullOwn.noteDict.noteId, fullOwn.noteDict.expiresAt)
            } else if (parsed.items.none { it.inboxTrayItemType == NotesApi.InboxTrayItemType.NOTE.wireValue }) {
                clearOwnNoteId()
            }
        }
        val sparseCount = parsed.items.count { item ->
            item.isSparseItem == true || isSparseNoteItem(item)
        }
        return NotesOutcome.Success(
            InboxTrayResult(
                items = parsed.items,
                metadata = parsed.metadata,
                sparseItemCount = sparseCount,
                fromCache = false
            )
        )
    }

    suspend fun createNote(
        spec: NoteCreateSpec,
        clientEndpoint: String = NotesApi.ClientEndpoints.NOTES_CREATION_SHEET
    ): NotesOutcome<CreateNoteResult> {
        val variables = runCatching {
            NotesPayloadBuilders.buildCreateInboxTrayItemVariablesJson(spec)
        }.getOrElse { return NotesOutcome.Failure(NotesErrorMapper.invalidPayload()) }
        val result = execute(
            friendlyName = NotesApi.Operations.CREATE_ITEM,
            rootField = NotesApi.RootFields.CREATE_ITEM,
            docId = NotesApi.DocIds.CREATE_ITEM,
            variablesJson = variables,
            clientEndpoint = clientEndpoint
        ) { body ->
            NotesResponseParser.parseCreateInboxTrayItem(body)
        }
        if (result is NotesOutcome.Failure) return result
        val parsed = (result as NotesOutcome.Success).value
        if (parsed.success != true || !parsed.exceptionMessage.isNullOrBlank()) {
            return NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        }
        val item = parsed.inboxTrayItem
        val note = item?.noteDict
        val noteId = note?.noteId?.takeIf { it.isNotBlank() }
            ?: return NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        // note_id, inbox_tray_item_id and strong_id__ are documented equal; retain note_id.
        rememberOwnNoteId(noteId, note.expiresAt)
        return NotesOutcome.Success(CreateNoteResult(item = item, note = note))
    }

    suspend fun deleteNote(
        itemId: String,
        clientEndpoint: String = NotesApi.ClientEndpoints.NOTES_VIEWER
    ): NotesOutcome<DeleteNoteResult> {
        val cleanId = itemId.trim()
        if (cleanId.isEmpty()) return NotesOutcome.Failure(NotesErrorMapper.invalidPayload())
        val variables = runCatching {
            NotesPayloadBuilders.buildDeleteInboxTrayItemVariablesJson(cleanId)
        }.getOrElse { return NotesOutcome.Failure(NotesErrorMapper.invalidPayload()) }
        val result = execute(
            friendlyName = NotesApi.Operations.DELETE_ITEM,
            rootField = NotesApi.RootFields.DELETE_ITEM,
            docId = NotesApi.DocIds.DELETE_ITEM,
            variablesJson = variables,
            clientEndpoint = clientEndpoint
        ) { body ->
            NotesResponseParser.parseDeleteInboxTrayItem(body)
        }
        if (result is NotesOutcome.Failure) return result
        val parsed = (result as NotesOutcome.Success).value
        if (!parsed.success || !parsed.exceptionMessage.isNullOrBlank()) {
            return NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        }
        if (cachedOwnNoteId() == cleanId) clearOwnNoteId()
        return NotesOutcome.Success(DeleteNoteResult(deletedItemId = cleanId))
    }

    suspend fun logImpressions(
        inboxTrayItemIds: List<String>,
        clientEndpoint: String = NotesApi.ClientEndpoints.DIRECT_INBOX
    ): NotesOutcome<Boolean> {
        val hasKnownIneligibleItem = inboxTrayItemIds.any { id ->
            val known = trayCache.find(id) ?: return@any false
            val type = known.inboxTrayItemType
            !type.isNullOrBlank() && type != NotesApi.InboxTrayItemType.FRIEND_MAP.wireValue
        }
        if (hasKnownIneligibleItem) {
            // Second capture logged impressions only for the friend_map tray item, never a Note.
            return NotesOutcome.Failure(NotesErrorMapper.invalidPayload())
        }
        val variables = runCatching {
            NotesPayloadBuilders.buildImpressionVariablesJson(inboxTrayItemIds)
        }.getOrElse { return NotesOutcome.Failure(NotesErrorMapper.invalidPayload()) }
        val result = execute(
            friendlyName = NotesApi.Operations.LOG_IMPRESSION,
            rootField = NotesApi.RootFields.LOG_IMPRESSION,
            docId = NotesApi.DocIds.LOG_IMPRESSION,
            variablesJson = variables,
            clientEndpoint = clientEndpoint
        ) { body -> NotesResponseParser.parseImpression(body) }
        if (result is NotesOutcome.Failure) return result
        val accepted = (result as NotesOutcome.Success).value
        return if (accepted) {
            NotesOutcome.Success(true)
        } else {
            NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        }
    }

    suspend fun readNoteCtas(
        timezoneOffsetSeconds: Int,
        surface: NotesApi.NoteCtaSurface = NotesApi.NoteCtaSurface.ALL,
        clientEndpoint: String = NotesApi.ClientEndpoints.SELF_PROFILE
    ): NotesOutcome<GetNoteCtasResponse> {
        val variables = NotesPayloadBuilders.buildNoteCtasVariablesJson(timezoneOffsetSeconds, surface)
        return execute(
            friendlyName = NotesApi.Operations.NOTE_CTAS,
            rootField = NotesApi.RootFields.NOTE_CTAS,
            docId = NotesApi.DocIds.NOTE_CTAS,
            variablesJson = variables,
            clientEndpoint = clientEndpoint
        ) { body -> NotesResponseParser.parseNoteCtas(body) }
    }

    // ---- Captured note-composer preload helpers (read-only) ----

    suspend fun readListeningNow(): NotesOutcome<Boolean> = graphQlPing(
        friendlyName = NotesApi.Operations.LISTENING_NOW,
        rootField = NotesApi.RootFields.LISTENING_NOW,
        docId = NotesApi.DocIds.LISTENING_NOW,
        variablesJson = NotesPayloadBuilders.buildListeningNowVariables().toString(),
        clientEndpoint = NotesApi.ClientEndpoints.NOTES_CREATION_SHEET
    )

    suspend fun readSpotifyAccountLinking(): NotesOutcome<Boolean> {
        val self = selfUserId()
        if (self.isEmpty() || self.length > 32 || !self.all { it in '0'..'9' }) {
            return NotesOutcome.Failure(NotesErrorMapper.notLoggedIn())
        }
        val variables = runCatching {
            NotesPayloadBuilders.buildSpotifyAccountLinkingVariables(self).toString()
        }.getOrElse { return NotesOutcome.Failure(NotesErrorMapper.invalidPayload()) }
        return graphQlPing(
            friendlyName = NotesApi.Operations.SPOTIFY_ACCOUNT_LINKING,
            rootField = NotesApi.RootFields.SPOTIFY_ACCOUNT_LINKING,
            docId = NotesApi.DocIds.SPOTIFY_ACCOUNT_LINKING,
            variablesJson = variables,
            clientEndpoint = NotesApi.ClientEndpoints.NOTES_CREATION_SHEET
        )
    }

    suspend fun readAudioSearchFilters(): NotesOutcome<Boolean> = graphQlPing(
        friendlyName = NotesApi.Operations.AUDIO_SEARCH_FILTERS,
        rootField = NotesApi.RootFields.AUDIO_SEARCH_FILTERS,
        docId = NotesApi.DocIds.AUDIO_SEARCH_FILTERS,
        variablesJson = NotesPayloadBuilders.buildAudioSearchFiltersVariables().toString(),
        clientEndpoint = NotesApi.ClientEndpoints.MUSIC_BROWSER
    )

    suspend fun refreshMadridViewer(): NotesOutcome<Boolean> = graphQlPing(
        friendlyName = NotesApi.Operations.MADRID_VIEWER_FIELDS,
        rootField = NotesApi.RootFields.MADRID_VIEWER_FIELDS,
        docId = NotesApi.DocIds.MADRID_VIEWER_FIELDS,
        variablesJson = "{}",
        clientEndpoint = NotesApi.ClientEndpoints.NOTES_CREATION_SHEET
    )

    private suspend fun graphQlPing(
        friendlyName: String,
        rootField: String,
        docId: String,
        variablesJson: String,
        clientEndpoint: String
    ): NotesOutcome<Boolean> = execute(
        friendlyName = friendlyName,
        rootField = rootField,
        docId = docId,
        variablesJson = variablesJson,
        clientEndpoint = clientEndpoint
    ) { _ -> true }

    private suspend fun <T> execute(
        friendlyName: String,
        rootField: String,
        docId: String,
        variablesJson: String,
        clientEndpoint: String?,
        parse: (String) -> T
    ): NotesOutcome<T> {
        val response = try {
            transport.post(
                friendlyName = friendlyName,
                rootField = rootField,
                docId = docId,
                variablesJson = variablesJson,
                clientEndpoint = clientEndpoint
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return NotesOutcome.Failure(NotesErrorMapper.networkError())
        }
        NotesErrorMapper.mapHttpOrBody(response.httpCode, response.body)?.let {
            return NotesOutcome.Failure(it)
        }
        return try {
            NotesOutcome.Success(parse(response.body))
        } catch (e: NotesParseException) {
            NotesOutcome.Failure(e.error)
        } catch (_: Throwable) {
            NotesOutcome.Failure(NotesErrorMapper.serverRejected())
        }
    }

    private fun rememberOwnNoteFromItems(items: List<InboxTrayItem>) {
        val self = selfUserId()
        if (self.isBlank()) return
        val own = items.firstOrNull { item ->
            val note = item.noteDict ?: return@firstOrNull false
            item.inboxTrayItemType == NotesApi.InboxTrayItemType.NOTE.wireValue &&
                note.authorId == self &&
                !note.noteId.isNullOrBlank()
        } ?: return
        val note = own.noteDict ?: return
        rememberOwnNoteId(note.noteId ?: return, note.expiresAt)
    }

    private fun isSparseNoteItem(item: InboxTrayItem): Boolean =
        item.inboxTrayItemType == NotesApi.InboxTrayItemType.NOTE.wireValue && item.noteDict == null
}

// Kept outside the client so a future host action registry can reuse the exact envelope URL.
object NotesGraphQlEndpoint {
    const val URL = Constants.GRAPHQL_WWW_URL
}

/** Impression logging was observed only for friend_map tray items, never Note items. */
object NotesImpressionPolicy {
    fun eligibleIds(items: List<InboxTrayItem>): List<String> =
        items.filter { it.inboxTrayItemType == NotesApi.InboxTrayItemType.FRIEND_MAP.wireValue }
            .mapNotNull { it.inboxTrayItemId?.takeIf(String::isNotBlank) }
            .distinct()
}
