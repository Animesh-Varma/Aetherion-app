package dev.animeshvarma.aetherion.notes

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesPickerHelpersTest {

    @Test
    fun placeSearchBuilderAndParserMatchCapturedShape() {
        val vars = NotesPayloadBuilders.buildPlaceSearchVariables(
            searchQuery = "  Synthetic City  ",
            rankToken = "rank-synthetic-0001"
        )
        assertEquals(listOf("request"), vars.keys.toList())
        val request = vars["request"]!!.jsonObject
        assertEquals(
            listOf("search_query", "rank_token", "entry_point"),
            request.keys.toList()
        )
        assertEquals("Synthetic City", request["search_query"]?.toString()?.trim('"'))
        assertEquals("rank-synthetic-0001", request["rank_token"]?.toString()?.trim('"'))
        assertEquals("DEFAULT", request["entry_point"]?.toString()?.trim('"'))
        assertEquals("DEFAULT", NotesPayloadBuilders.PLACE_SEARCH_ENTRY_POINT)

        val response = """
            {
              "data": {
                "__typename": "Query",
                "strong_id__": null,
                "ig_place_search": {
                  "rank_token": "rank-synthetic-0001",
                  "meta_places": [
                    {
                      "id": "place-synthetic-1",
                      "name": "Synthetic Place",
                      "subtitle": "Synthetic City",
                      "latitude": 12.5,
                      "longitude": -7.25,
                      "profile_pic_url": null
                    },
                    {"id": "", "name": "ignored"}
                  ],
                  "pinned_meta_place": null
                }
              }
            }
        """.trimIndent()
        val parsed = NotesResponseParser.parsePlaceSearch(response)
        assertEquals("rank-synthetic-0001", parsed.rankToken)
        assertEquals(1, parsed.metaPlaces.size)
        val place = parsed.metaPlaces.single()
        assertEquals("place-synthetic-1", place.id)
        assertEquals("Synthetic Place", place.name)
        assertEquals(12.5, place.latitude!!, 0.0)
        assertEquals(-7.25, place.longitude!!, 0.0)
        assertNull(place.profilePicUrl)
        assertNull(parsed.pinnedMetaPlace)
    }

    @Test
    fun musicBrowserParserPicksFirstRealTrackAndClipFields() {
        val body = """
            {
              "alacorn_session_id": "alacorn-synthetic",
              "licensed_music_eligibility_state": "eligible",
              "items": [
                {
                  "playlist": {
                    "id": "playlist-synthetic",
                    "title": "Synthetic playlist",
                    "preview_items": [
                      {
                        "audio_promotion_info": {"primary_action": "play"},
                        "track": null,
                        "metadata": null
                      },
                      {
                        "audio_promotion_info": null,
                        "track": {
                          "audio_cluster_id": "",
                          "id": "track-invalid",
                          "audio_asset_id": ""
                        }
                      },
                      {
                        "audio_promotion_info": null,
                        "track": {
                          "audio_cluster_id": "cluster-synthetic-1",
                          "id": "track-synthetic-1",
                          "title": "Synthetic Track",
                          "audio_asset_id": "asset-synthetic-1",
                          "duration_in_ms": 90000,
                          "highlight_start_times_in_ms": [12345, 67890],
                          "has_lyrics": true
                        },
                        "metadata": {"allow_media_creation_with_music": true}
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val selection = NotesPickerParsers.parseMusicBrowserResponse(
            body = body,
            browseSessionId = "browse-synthetic-0001"
        )
        assertNotNull(selection)
        assertEquals("browse-synthetic-0001", selection!!.browseSessionId)
        assertEquals("alacorn-synthetic", selection.alacornSessionId)
        assertEquals("asset-synthetic-1", selection.audioAssetId)
        assertEquals("cluster-synthetic-1", selection.audioClusterId)
        assertEquals(12345, selection.startTime)
        assertEquals(30000, selection.duration)
        assertEquals(15, selection.audioApplySource)
        val info = selection.toMusicNoteCreateInfo()
        assertEquals(12345, info.startTime)
        assertEquals(30000, info.duration)
        assertEquals(15, info.audioApplySource)
        assertEquals("browse-synthetic-0001", info.browseSessionId)
        assertEquals("alacorn-synthetic", info.alacornSessionId)
        assertEquals("asset-synthetic-1", info.audioAssetId)
        assertEquals("cluster-synthetic-1", info.audioClusterId)
        assertNull(info.selectedLyrics)

        assertNull(
            NotesPickerParsers.parseMusicBrowserResponse(
                """{"items":[{"track":{"audio_asset_id":"a","audio_cluster_id":"c"}}]}""",
                "browse"
            )
        )
        val noHighlights = NotesPickerParsers.parseMusicBrowserResponse(
            """{"alacorn_session_id":"alacorn","items":[{"track":{"audio_asset_id":"a","audio_cluster_id":"c","highlight_start_times_in_ms":[]}}]}""",
            "browse"
        )
        assertEquals(0, noHighlights?.startTime)
    }

    @Test
    fun musicBrowserTracksCollectAllUniqueTracksWithDisplayMetadata() = runBlocking {
        val body = """
            {
              "alacorn_session_id": "alacorn-synthetic",
              "items": [
                {
                  "playlist": {
                    "preview_items": [
                      {
                        "track": {
                          "audio_asset_id": "asset-1",
                          "audio_cluster_id": "cluster-1",
                          "title": "Track One",
                          "display_artist": "Artist One",
                          "cover_artwork_uri": "https://example.invalid/art1.jpg",
                          "highlight_start_times_in_ms": [1000]
                        }
                      },
                      {
                        "track": {
                          "audio_asset_id": "asset-1",
                          "audio_cluster_id": "cluster-1",
                          "title": "Duplicate Track"
                        }
                      },
                      {
                        "track": {
                          "audio_asset_id": "asset-2",
                          "audio_cluster_id": "cluster-2",
                          "title": "Track Two",
                          "display_artist": "Artist Two",
                          "cover_artwork_thumbnail_uri": "https://example.invalid/art2.jpg",
                          "highlight_start_times_in_ms": []
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val tracks = NotesPickerParsers.parseMusicBrowserTracks(body, "browse-synthetic-1")
        assertEquals(2, tracks.size)
        assertEquals("Track One", tracks[0].title)
        assertEquals("Artist One", tracks[0].artist)
        assertEquals("https://example.invalid/art1.jpg", tracks[0].coverArtworkUri)
        assertEquals(1000, tracks[0].startTime)
        assertEquals(30000, tracks[0].duration)
        assertEquals(15, tracks[0].audioApplySource)
        assertEquals("Track Two", tracks[1].title)
        assertEquals("Artist Two", tracks[1].artist)
        assertEquals("https://example.invalid/art2.jpg", tracks[1].coverArtworkUri)
        assertEquals(0, tracks[1].startTime)

        val fieldJson = tracks[0].toFieldJson()
        assertEquals("asset-1", fieldJson.getValue("audio_asset_id").jsonPrimitive.content)
        assertEquals("cluster-1", fieldJson.getValue("audio_cluster_id").jsonPrimitive.content)
        assertEquals("browse-synthetic-1", fieldJson.getValue("browse_session_id").jsonPrimitive.content)
        assertEquals("alacorn-synthetic", fieldJson.getValue("alacorn_session_id").jsonPrimitive.content)
        assertEquals("Track One", fieldJson.getValue("title").jsonPrimitive.content)

        val transport = FakePickerTransport(
            ArrayDeque(listOf(PickerHttpResponse(200, body)))
        )
        val outcome = pickerClient(transport).fetchMusicTracks()
        assertTrue(outcome is NotesOutcome.Success)
        assertEquals(2, (outcome as NotesOutcome.Success).value.size)
        assertEquals(1, transport.calls.size)
    }

    @Test
    fun gifSearchParserAndCreateConversionMatchCapturedShape() {
        val first = NotesPickerParsers.parseGifSearch(
            """{"results":{"giphy_gifs":[{"id":"synthetic-gif-0001","is_sticker":0,"title":"Synthetic"}]}}"""
        )
        assertNotNull(first)
        assertEquals("synthetic-gif-0001", first!!.id)
        assertEquals(false, first.isSticker)
        val create = first.toGifNoteCreateInfo()
        assertEquals("synthetic-gif-0001", create.gifMediaId)
        assertNull(create.isSticker)

        val sticker = NotesPickerParsers.parseGifSearch(
            """{"results":{"giphy_gifs":[{"id":"synthetic-sticker-1","is_sticker":true}]}}"""
        )
        assertEquals(true, sticker?.isSticker)
        assertEquals(true, sticker?.toGifNoteCreateInfo()?.isSticker)

        assertNull(NotesPickerParsers.parseGifSearch("""{"results":{"giphy_gifs":[]}}"""))
        assertNull(NotesPickerParsers.parseGifSearch("""{"results":{}}"""))
    }

    @Test
    fun closeFriendsParserAndStatusMatchCapturedShape() {
        val lists = NotesPickerParsers.parseCloseFriends(
            """
            {
              "members": [
                {
                  "id": "2002",
                  "strong_id__": "2002",
                  "full_name": "Existing Member",
                  "is_private": false,
                  "is_verified": false,
                  "pk": 2002,
                  "pk_id": "2002",
                  "profile_pic_id": "profile-synthetic",
                  "profile_pic_url": "https://example.invalid/p.jpg",
                  "username": "existing_member"
                }
              ],
              "suggested_users": [
                {
                  "id": "3003",
                  "strong_id__": "3003",
                  "full_name": "Suggested Member",
                  "username": "suggested_member"
                }
              ],
              "fb_close_friends_count": 1,
              "suggested_users_max_id": null,
              "status": "ok"
            }
            """.trimIndent()
        )
        assertNotNull(lists)
        assertEquals(1, lists!!.members.size)
        assertEquals("2002", lists.members.single().id)
        assertEquals("existing_member", lists.members.single().username)
        assertEquals(1, lists.suggestedUsers.size)
        assertEquals("3003", lists.suggestedUsers.single().id)
        assertEquals(1, lists.closeFriendsCount)
        assertNull(NotesPickerParsers.parseCloseFriends("""{"status":"fail"}"""))
        assertTrue(NotesPickerParsers.parseStatusOk("""{"status":"ok"}"""))
        assertFalse(NotesPickerParsers.parseStatusOk("""{"status":"fail"}"""))
        assertFalse(NotesPickerParsers.parseStatusOk("{}"))
    }

    @Test
    fun pickerClientUsesCapturedProtocolArgumentsOnSuccess() = runBlocking {
        val transport = FakePickerTransport(
            ArrayDeque(
                listOf(
                    PickerHttpResponse(200, musicBody()),
                    PickerHttpResponse(200, placeBody()),
                    PickerHttpResponse(200, gifBody()),
                    PickerHttpResponse(200, closeFriendsBody())
                )
            )
        )
        val client = pickerClient(transport)

        val music = client.fetchFirstMusicTrack()
        assertTrue(music is NotesOutcome.Success)
        assertEquals("asset-synthetic-1", (music as NotesOutcome.Success).value.audioAssetId)
        assertEquals("device-synthetic-0001", transport.musicUuid)
        assertEquals("browse-synthetic-0001", transport.musicBrowseSessionId)
        assertEquals(NotesPickerProtocol.MUSIC_PRODUCT, transport.musicProduct)

        val place = client.searchFirstPlace("Synthetic City")
        assertTrue(place is NotesOutcome.Success)
        val selectedPlace = (place as NotesOutcome.Success).value
        assertEquals("place-synthetic-1", selectedPlace.id)
        assertEquals(12.5, selectedPlace.latitude, 0.0)
        assertEquals(-7.25, selectedPlace.longitude, 0.0)
        assertEquals("META_PLACE_ID", selectedPlace.locationIdType)
        assertEquals("place-synthetic-1", selectedPlace.toLocationNoteCreateInfo().locationId)
        val vars = Json.parseToJsonElement(transport.placeVariablesJson!!).jsonObject
            .getValue("request").jsonObject
        assertEquals("Synthetic City", vars["search_query"].toString().trim('"'))
        assertEquals("rank-synthetic-0001", vars["rank_token"].toString().trim('"'))
        assertEquals("DEFAULT", vars["entry_point"].toString().trim('"'))

        val gif = client.fetchFirstGif()
        assertTrue(gif is NotesOutcome.Success)
        assertEquals("synthetic-gif-0001", (gif as NotesOutcome.Success).value.id)
        assertEquals("direct", transport.gifRequestSurface)
        assertEquals("", transport.gifQuery)
        assertEquals("[\"giphy_gifs\"]", transport.gifMediaTypes)

        val friends = client.listCloseFriends()
        assertTrue(friends is NotesOutcome.Success)
        assertEquals("2002", (friends as NotesOutcome.Success).value.members.single().id)
        assertEquals("false", transport.membersIsListCreation)
        assertEquals("true", transport.membersPaginationEnabled)
        assertEquals("40", transport.membersPageSize)
        assertEquals(4, transport.calls.size)
    }

    @Test
    fun pickerClientSearchMusicPlacesAndGifsUseProtocolArguments() = runBlocking {
        val musicSearchBody = """
            {
              "alacorn_session_id": "alacorn-synthetic",
              "items": [
                {
                  "track": {
                    "audio_asset_id": "asset-search-1",
                    "audio_cluster_id": "cluster-search-1",
                    "title": "Search Track",
                    "display_artist": "Search Artist",
                    "highlight_start_times_in_ms": [2000]
                  }
                }
              ]
            }
        """.trimIndent()
        val placesBody = """
            {
              "data": {
                "ig_place_search": {
                  "rank_token": "rank-synthetic-0001",
                  "meta_places": [
                    {"id": "place-1", "name": "Synthetic Place 1", "subtitle": "Area 1", "latitude": 12.5, "longitude": -7.25},
                    {"id": "place-2", "name": "Synthetic Place 2", "subtitle": "Area 2", "latitude": 13.5, "longitude": -8.25}
                  ],
                  "pinned_meta_place": null
                }
              }
            }
        """.trimIndent()
        val gifBody = """
            {"results":{"giphy_gifs":[
              {"id":"gif-1","is_sticker":0,"title":"Synthetic One","images":{"fixed_height":{"url":"https://example.invalid/1.gif"}}},
              {"id":"gif-2","is_sticker":true,"title":"Synthetic Two","images":{"fixed_height":{"url":"https://example.invalid/2.gif"}}}
            ]}}
        """.trimIndent()
        val transport = FakePickerTransport(
            ArrayDeque(
                listOf(
                    PickerHttpResponse(200, musicSearchBody),
                    PickerHttpResponse(200, placesBody),
                    PickerHttpResponse(200, gifBody)
                )
            )
        )
        val client = pickerClient(transport)
        val tracks = client.searchMusic("  Synthetic Song  ")
        assertTrue(tracks is NotesOutcome.Success)
        val track = (tracks as NotesOutcome.Success).value.single()
        assertEquals("Search Track", track.title)
        assertEquals("Search Artist", track.artist)
        assertEquals("asset-search-1", track.audioAssetId)
        assertEquals(2000, track.startTime)
        assertEquals("music_notes", transport.musicSearchProduct)
        assertEquals("device-synthetic-0001", transport.musicSearchUuid)
        assertEquals("browse-synthetic-0001", transport.musicSearchBrowseSessionId)
        assertEquals("Synthetic Song", transport.musicSearchQuery)
        assertEquals("search-synthetic-0001", transport.musicSearchSessionId)

        val places = client.searchPlaces("Synthetic Place")
        assertTrue(places is NotesOutcome.Success)
        assertEquals(2, (places as NotesOutcome.Success).value.size)
        assertEquals("place-2", places.value[1].id)

        val gifs = client.fetchGifs("synthetic")
        assertTrue(gifs is NotesOutcome.Success)
        assertEquals(2, (gifs as NotesOutcome.Success).value.size)
        assertEquals("gif-2", gifs.value[1].id)
        assertEquals(true, gifs.value[1].isSticker)
        assertEquals("https://example.invalid/2.gif", gifs.value[1].previewUrl)
        assertEquals("synthetic", transport.gifQuery)
    }

    @Test
    fun pickerClientMapsHttpErrorsAndNeverRetries() = runBlocking {
        val transport = FakePickerTransport(
            ArrayDeque(
                listOf(
                    PickerHttpResponse(429, ""),
                    PickerHttpResponse(401, ""),
                    PickerHttpResponse(403, """{"message":"checkpoint_required"}"""),
                    PickerHttpResponse(200, """{"errors":[{"message":"synthetic"}]}"""),
                    PickerHttpResponse(200, """{"results":{"giphy_gifs":[]}}"""),
                    PickerHttpResponse(500, ""),
                    PickerHttpResponse(200, """{"status":"fail"}""")
                )
            )
        )
        val client = pickerClient(transport)

        assertEquals(NotesErrorCode.RATE_LIMITED, failureCode(client.fetchFirstMusicTrack()))
        assertEquals(1, transport.calls.size)
        assertEquals(NotesErrorCode.NOT_LOGGED_IN, failureCode(client.searchFirstPlace("Synthetic City")))
        assertEquals(2, transport.calls.size)
        assertEquals(NotesErrorCode.CHECKPOINT_REQUIRED, failureCode(client.searchFirstPlace("Synthetic City")))
        assertEquals(3, transport.calls.size)
        assertEquals(NotesErrorCode.SERVER_REJECTED, failureCode(client.searchFirstPlace("Synthetic City")))
        assertEquals(4, transport.calls.size)
        assertEquals(NotesErrorCode.SERVER_REJECTED, failureCode(client.fetchFirstGif()))
        assertEquals(5, transport.calls.size)
        assertEquals(NotesErrorCode.SERVER_REJECTED, failureCode(client.listCloseFriends()))
        assertEquals(6, transport.calls.size)

        val network = FakePickerTransport(ArrayDeque(), throwOnCall = true)
        val networkClient = pickerClient(network)
        assertEquals(NotesErrorCode.NETWORK_ERROR, failureCode(networkClient.fetchFirstMusicTrack()))

        val untouched = FakePickerTransport(ArrayDeque())
        val payloadClient = pickerClient(untouched)
        assertEquals(NotesErrorCode.INVALID_PAYLOAD, failureCode(payloadClient.searchFirstPlace("   ")))
        assertTrue(untouched.calls.isEmpty())
    }

    private fun pickerClient(transport: NotesPickerTransport): NotesPickerClient =
        NotesPickerClient(
            transport = transport,
            deviceIdProvider = { "device-synthetic-0001" },
            newBrowseSessionId = { "browse-synthetic-0001" },
            newRankToken = { "rank-synthetic-0001" },
            newSearchSessionId = { "search-synthetic-0001" }
        )

    private fun failureCode(outcome: NotesOutcome<*>): NotesErrorCode? =
        (outcome as? NotesOutcome.Failure)?.error?.code

    private fun musicBody(): String = """
        {
          "alacorn_session_id": "alacorn-synthetic",
          "items": [
            {
              "playlist": {
                "preview_items": [
                  {"track": null},
                  {
                    "track": {
                      "audio_cluster_id": "cluster-synthetic-1",
                      "audio_asset_id": "asset-synthetic-1",
                      "duration_in_ms": 90000,
                      "highlight_start_times_in_ms": [12345]
                    }
                  }
                ]
              }
            }
          ]
        }
    """.trimIndent()

    private fun placeBody(): String = """
        {
          "data": {
            "__typename": "Query",
            "ig_place_search": {
              "rank_token": "rank-synthetic-0001",
              "meta_places": [
                {
                  "id": "place-synthetic-1",
                  "name": "Synthetic Place",
                  "subtitle": "Synthetic City",
                  "latitude": 12.5,
                  "longitude": -7.25,
                  "profile_pic_url": null
                }
              ],
              "pinned_meta_place": null
            }
          }
        }
    """.trimIndent()

    private fun gifBody(): String =
        """{"results":{"giphy_gifs":[{"id":"synthetic-gif-0001","is_sticker":0}]}}"""

    private fun closeFriendsBody(): String = """
        {
          "members": [
            {"id": "2002", "username": "existing_member", "full_name": "Existing Member"}
          ],
          "suggested_users": [
            {"id": "3003", "username": "suggested_member", "full_name": "Suggested Member"}
          ],
          "fb_close_friends_count": 1,
          "status": "ok"
        }
    """.trimIndent()
}

private class FakePickerTransport(
    private val replies: ArrayDeque<PickerHttpResponse>,
    private val throwOnCall: Boolean = false
) : NotesPickerTransport {
    val calls = mutableListOf<String>()
    var musicUuid: String? = null
    var musicBrowseSessionId: String? = null
    val musicProduct: String = NotesPickerProtocol.MUSIC_PRODUCT
    var placeVariablesJson: String? = null
    var gifRequestSurface: String? = null
    var gifQuery: String? = null
    var gifMediaTypes: String? = null
    var membersIsListCreation: String? = null
    var membersPaginationEnabled: String? = null
    var membersPageSize: String? = null

    private fun next(op: String): PickerHttpResponse {
        calls.add(op)
        if (throwOnCall) throw IllegalStateException("synthetic network failure")
        return replies.removeFirstOrNull()
            ?: throw IllegalStateException("synthetic transport has no reply")
    }

    override suspend fun musicBrowser(
        uuid: String,
        browseSessionId: String
    ): PickerHttpResponse {
        musicUuid = uuid
        musicBrowseSessionId = browseSessionId
        return next("music")
    }

    var musicSearchProduct: String? = null
    var musicSearchUuid: String? = null
    var musicSearchBrowseSessionId: String? = null
    var musicSearchQuery: String? = null
    var musicSearchSessionId: String? = null

    override suspend fun musicSearchV2(
        product: String,
        uuid: String,
        browseSessionId: String,
        query: String,
        searchSessionId: String
    ): PickerHttpResponse {
        musicSearchProduct = product
        musicSearchUuid = uuid
        musicSearchBrowseSessionId = browseSessionId
        musicSearchQuery = query
        musicSearchSessionId = searchSessionId
        return next("music_search")
    }

    override suspend fun placeSearch(variablesJson: String): PickerHttpResponse {
        placeVariablesJson = variablesJson
        return next("place")
    }

    override suspend fun gifSearch(
        requestSurface: String,
        query: String,
        mediaTypes: String
    ): PickerHttpResponse {
        gifRequestSurface = requestSurface
        gifQuery = query
        gifMediaTypes = mediaTypes
        return next("gif")
    }

    override suspend fun closeFriendsMembers(
        isListCreation: String,
        paginationEnabled: String,
        pageSize: String
    ): PickerHttpResponse {
        membersIsListCreation = isListCreation
        membersPaginationEnabled = paginationEnabled
        membersPageSize = pageSize
        return next("members")
    }
}
