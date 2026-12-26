package dev.animeshvarma.aetherion.notes

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesFoundationTest {

    // ---------------------------------------------------------------------
    // Protocol constants / envelope
    // ---------------------------------------------------------------------

    @Test
    fun protocolConstantsAndEnumsMatchCapturedV460Values() {
        assertEquals("post", NotesApi.Form.METHOD)
        assertEquals("json", NotesApi.Form.FORMAT)
        assertEquals("true", NotesApi.Form.SERVER_TIMESTAMPS)
        assertEquals("user", NotesApi.Form.LOCALE)
        assertEquals("pando", NotesApi.Form.GRAPHQL_CLIENT_LIBRARY)
        assertEquals("35104002910578833053984833799", NotesApi.DocIds.CREATE_ITEM)
        assertEquals("14646146326205214391891070715", NotesApi.DocIds.DELETE_ITEM)
        assertEquals("26838444196340974419452988563", NotesApi.DocIds.INBOX_TRAY)
        assertEquals("2035639072881785556751547212", NotesApi.DocIds.INBOX_TRAY_FOR_USER)
        assertEquals("384097224916165206644018325363", NotesApi.DocIds.LOG_IMPRESSION)
        assertEquals("13332576508418486034718843293", NotesApi.DocIds.NOTE_CTAS)
        assertEquals("39649646912348311938553576526", NotesApi.DocIds.LISTENING_NOW)
        assertEquals("31213530315320222448207065858", NotesApi.DocIds.SPOTIFY_ACCOUNT_LINKING)
        assertEquals("37948914710780592350691208043", NotesApi.DocIds.AUDIO_SEARCH_FILTERS)
        assertEquals("662272945530462809659172965", NotesApi.DocIds.MADRID_VIEWER_FIELDS)
        assertEquals("66453589210693334573799660089", NotesApi.DocIds.EMOJI_KEYWORDS)
        assertEquals("EmojiKeywordsQuery", NotesApi.Operations.EMOJI_KEYWORDS)
        assertEquals("xdt_create_inbox_tray_item", NotesApi.RootFields.CREATE_ITEM)
        assertEquals("xdt_delete_inbox_tray_item", NotesApi.RootFields.DELETE_ITEM)
        assertEquals("xdt_get_inbox_tray_items", NotesApi.RootFields.INBOX_TRAY)
        assertEquals("xdt_get_inbox_tray_items", NotesApi.RootFields.INBOX_TRAY_FOR_USER)
        assertEquals("xdt_log_inbox_tray_item_impression", NotesApi.RootFields.LOG_IMPRESSION)
        assertEquals("xdt_fetch_user_ctas_notes", NotesApi.RootFields.NOTE_CTAS)
        assertEquals("text_app_emoji_keywords", NotesApi.RootFields.EMOJI_KEYWORDS)

        assertEquals("note", NotesApi.InboxTrayItemType.NOTE.wireValue)
        assertEquals("ambient_data", NotesApi.InboxTrayItemType.AMBIENT_DATA.wireValue)
        assertEquals("friend_map", NotesApi.InboxTrayItemType.FRIEND_MAP.wireValue)
        assertEquals(0, NotesApi.NoteAudience.FRIENDS.wireValue)
        assertEquals(1, NotesApi.NoteAudience.CLOSE_FRIENDS.wireValue)
        assertEquals(NotesApi.NoteAudience.CLOSE_FRIENDS, NotesApi.NoteAudience.fromVisibility("CLOSE_FRIENDS"))
        assertEquals(NotesApi.NoteAudience.CLOSE_FRIENDS, NotesApi.NoteAudience.fromVisibility("Close Friends"))
        assertEquals(NotesApi.NoteAudience.FRIENDS, NotesApi.NoteAudience.fromVisibility("ALL"))
        assertNull(NotesApi.NoteAudience.fromVisibility("FANS_ONLY"))
        assertEquals(0, NotesApi.NoteStyle.DEFAULT.wireValue)
        assertEquals(1, NotesApi.NoteStyle.MUSIC.wireValue)
        assertEquals(5, NotesApi.NoteStyle.LOCATION.wireValue)
        assertEquals(11, NotesApi.NoteStyle.GIF.wireValue)
        assertEquals(1, NotesApi.NoteCreationSource.COMPOSER.wireValue)
        assertEquals(15, NotesApi.AudioApplySource.MUSIC_PICKER.wireValue)
        assertEquals("META_PLACE_ID", NotesApi.NoteLocationIdType.META_PLACE_ID.wireValue)
        assertEquals("ALL", NotesApi.NoteCtaSurface.ALL.wireValue)
        assertNotNull(NotesApi.NoteActivationType.fromWire("eoy_2026_battery"))
        assertNotNull(NotesApi.NoteActivationType.fromWire("eoy_2026_poop"))
        assertNotNull(NotesApi.NoteActivationType.fromWire("eoy_2026_zzz"))
        assertNotNull(NotesApi.NoteActivationType.fromWire("eoy_2026_disco_ball"))
        assertNull(NotesApi.NoteActivationType.fromWire("not_an_activation"))
        assertNull(NotesApi.NoteStyle.fromWire(2))
    }

    @Test
    fun formFieldsAndHeadersMatchExactCapturedEnvelope() {
        val fields = NotesApi.Form.fields(
            friendlyName = NotesApi.Operations.CREATE_ITEM,
            docId = NotesApi.DocIds.CREATE_ITEM,
            variablesJson = "{\"synthetic\":true}"
        )
        assertEquals(
            listOf(
                "method",
                "format",
                "server_timestamps",
                "locale",
                "fb_api_req_friendly_name",
                "client_doc_id",
                "variables"
            ),
            fields.keys.toList()
        )
        assertEquals("post", fields["method"])
        assertEquals("json", fields["format"])
        assertEquals("true", fields["server_timestamps"])
        assertEquals("user", fields["locale"])
        assertEquals("CreateInboxTrayItemRequest", fields["fb_api_req_friendly_name"])
        assertEquals("35104002910578833053984833799", fields["client_doc_id"])

        val headers = NotesApi.Form.headers(
            friendlyName = NotesApi.Operations.CREATE_ITEM,
            rootField = NotesApi.RootFields.CREATE_ITEM,
            docId = NotesApi.DocIds.CREATE_ITEM,
            clientEndpoint = NotesApi.ClientEndpoints.NOTES_CREATION_SHEET
        )
        assertEquals("CreateInboxTrayItemRequest", headers["x-fb-friendly-name"])
        assertEquals("xdt_create_inbox_tray_item", headers["x-root-field-name"])
        assertEquals("35104002910578833053984833799", headers["x-client-doc-id"])
        assertEquals("pando", headers["x-graphql-client-library"])
        assertEquals(NotesApi.ClientEndpoints.NOTES_CREATION_SHEET, headers["x-ig-client-endpoint"])
        assertFalse(headers.containsKey("x-ig-www-claim"))
        assertTrue(headers.containsKey("priority"))
    }

    // ---------------------------------------------------------------------
    // Request builders / key ordering
    // ---------------------------------------------------------------------

    @Test
    fun createTextPayloadMatchesCapturedKeyOrderAndFlags() {
        val payload = NotesPayloadBuilders.buildCreateInboxTrayItemVariables(
            NoteCreateSpec(text = "synthetic text")
        )
        assertEquals(
            listOf(
                "should_fetch_hymo_dict",
                "should_fetch_friend_map_user",
                "should_fetch_school_note_dict",
                "should_fetch_friend_map_entrypoint",
                "should_fetch_events_map",
                "should_fetch_comment_info",
                "request",
                "is_saved_media_on_map_enabled",
                "is_location_likes_v2_enabled",
                "is_events_on_map_enabled"
            ),
            payload.keys.toList()
        )
        assertFalse(payload.bool("should_fetch_hymo_dict")!!)
        assertFalse(payload.bool("should_fetch_events_map")!!)
        assertTrue(payload.bool("is_saved_media_on_map_enabled")!!)
        assertFalse(payload.bool("is_location_likes_v2_enabled")!!)
        assertFalse(payload.bool("is_events_on_map_enabled")!!)

        val request = payload.obj("request")!!
        assertEquals(listOf("inbox_tray_item_type", "audience", "additional_params"), request.keys.toList())
        assertEquals("note", request.str("inbox_tray_item_type"))
        assertEquals("0", request.str("audience"))
        val params = request.obj("additional_params")!!.obj("note_create_params")!!
        assertEquals(
            listOf(
                "text",
                "external_content_uri",
                "note_style",
                "note_creation_source",
                "external_attribution_url",
                "comments_enabled"
            ),
            params.keys.toList()
        )
        assertEquals("synthetic text", params.str("text"))
        assertEquals("0", params.str("note_style"))
        assertEquals("1", params.str("note_creation_source"))
        assertTrue(params["external_content_uri"] is JsonNull)
        assertTrue(params["external_attribution_url"] is JsonNull)
        assertTrue(params["comments_enabled"] is JsonNull)
    }

    @Test
    fun createMusicPayloadMatchesCapturedKeyOrderAndEightMusicFields() {
        val music = MusicNoteCreateInfo(
            startTime = 1200,
            audioClusterId = "synthetic-cluster",
            selectedLyrics = null,
            duration = 30000,
            audioAssetId = "synthetic-asset",
            audioApplySource = NotesApi.AudioApplySource.MUSIC_PICKER.wireValue,
            browseSessionId = "synthetic-browse",
            alacornSessionId = "synthetic-alacorn"
        )
        val payload = NotesPayloadBuilders.buildCreateInboxTrayItemVariables(
            NoteCreateSpec(text = "", music = music)
        )
        val params = payload.obj("request")!!.obj("additional_params")!!
            .obj("note_create_params")!!
        assertEquals(
            listOf(
                "text",
                "note_creation_source",
                "note_create_info",
                "external_attribution_url",
                "note_style",
                "external_content_uri",
                "comments_enabled"
            ),
            params.keys.toList()
        )
        assertEquals("1", params.str("note_style"))
        val musicInfo = params.obj("note_create_info")!!
            .obj("music_note_create_info")!!
        assertEquals(
            listOf(
                "start_time",
                "audio_cluster_id",
                "selected_lyrics",
                "duration",
                "audio_asset_id",
                "audio_apply_source",
                "browse_session_id",
                "alacorn_session_id"
            ),
            musicInfo.keys.toList()
        )
        assertEquals("1200", musicInfo.str("start_time"))
        assertEquals("synthetic-cluster", musicInfo.str("audio_cluster_id"))
        assertTrue(musicInfo["selected_lyrics"] is JsonNull)
        assertEquals("30000", musicInfo.str("duration"))
        assertEquals("synthetic-asset", musicInfo.str("audio_asset_id"))
        assertEquals("15", musicInfo.str("audio_apply_source"))
        assertEquals("synthetic-browse", musicInfo.str("browse_session_id"))
        assertEquals("synthetic-alacorn", musicInfo.str("alacorn_session_id"))
    }

    @Test
    fun createCustomizationLocationAndGifPayloadsMatchCapturedShapes() {
        val custom = NoteCreateSpec(
            text = "colour",
            customization = NoteCustomization(
                textColorHex = "#111111",
                secondaryTextColorHex = "#222222",
                backgroundColorHex = "#333333",
                activationType = "eoy_2026_zzz",
                fontStyle = null,
                customizationId = null,
                customEmoji = null
            )
        )
        val customParams = NotesPayloadBuilders.buildCreateInboxTrayItemVariables(custom)
            .obj("request")!!.obj("additional_params")!!.obj("note_create_params")!!
        assertEquals(
            listOf(
                "text",
                "note_creation_source",
                "external_attribution_url",
                "note_customization",
                "note_style",
                "external_content_uri",
                "comments_enabled"
            ),
            customParams.keys.toList()
        )
        val customization = customParams.obj("note_customization")!!
        assertEquals(
            listOf(
                "text_color_hex",
                "secondary_text_color_hex",
                "font_style",
                "activation_type",
                "customization_id",
                "custom_emoji",
                "background_color_hex"
            ),
            customization.keys.toList()
        )
        assertEquals("eoy_2026_zzz", customization.str("activation_type"))
        assertEquals("0", customParams.str("note_style"))

        val location = NoteCreateSpec(
            text = "place",
            location = LocationNoteCreateInfo(
                longitude = 12.5,
                locationIdType = "META_PLACE_ID",
                locationId = "synthetic-place",
                latitude = -7.25
            )
        )
        val locationParams = NotesPayloadBuilders.buildCreateInboxTrayItemVariables(location)
            .obj("request")!!.obj("additional_params")!!.obj("note_create_params")!!
        assertEquals("5", locationParams.str("note_style"))
        val locationInfo = locationParams.obj("note_create_info")!!
            .obj("location_note_create_info")!!
        assertEquals(
            listOf("longitude", "location_id_type", "location_id", "latitude"),
            locationInfo.keys.toList()
        )
        assertEquals("META_PLACE_ID", locationInfo.str("location_id_type"))

        val gif = NoteCreateSpec(
            text = "",
            gif = GifNoteCreateInfo(isSticker = null, gifMediaId = "synthetic-gif")
        )
        val gifParams = NotesPayloadBuilders.buildCreateInboxTrayItemVariables(gif)
            .obj("request")!!.obj("additional_params")!!.obj("note_create_params")!!
        assertEquals("11", gifParams.str("note_style"))
        val gifInfo = gifParams.obj("note_create_info")!!
            .obj("gif_note_create_info")!!.obj("gif_params")!!
        assertEquals(listOf("is_sticker", "gif_media_id"), gifInfo.keys.toList())
        assertTrue(gifInfo["is_sticker"] is JsonNull)
        assertEquals("synthetic-gif", gifInfo.str("gif_media_id"))
    }

    @Test
    fun createGifCaptionCustomStyleAndCaptionedMusicLocationMatchSecondCapture() {
        val gifStyle = NotesPayloadBuilders.buildCreateInboxTrayItemVariables(
            NoteCreateSpec(
                text = "gif caption",
                gif = GifNoteCreateInfo(isSticker = null, gifMediaId = "synthetic-gif"),
                customization = NoteCustomization(
                    textColorHex = "#111111",
                    secondaryTextColorHex = "#222222",
                    backgroundColorHex = "#333333",
                    activationType = "eoy_2026_disco_ball"
                )
            )
        ).obj("request")!!.obj("additional_params")!!.obj("note_create_params")!!
        assertEquals(
            listOf(
                "text",
                "note_customization",
                "note_creation_source",
                "note_create_info",
                "external_attribution_url",
                "note_style",
                "external_content_uri",
                "comments_enabled"
            ),
            gifStyle.keys.toList()
        )
        assertEquals("11", gifStyle.str("note_style"))
        assertEquals(
            "eoy_2026_disco_ball",
            gifStyle.obj("note_customization")!!.str("activation_type")
        )
        assertEquals(
            "synthetic-gif",
            gifStyle.obj("note_create_info")!!.obj("gif_note_create_info")!!
                .obj("gif_params")!!.str("gif_media_id")
        )
        assertEquals("gif caption", gifStyle.str("text"))

        val musicCaption = NotesPayloadBuilders.buildCreateInboxTrayItemVariables(
            NoteCreateSpec(
                text = "music caption",
                music = MusicNoteCreateInfo(
                    0, "cluster", null, 1000, "asset", 15, "browse", "alacorn"
                )
            )
        ).obj("request")!!.obj("additional_params")!!.obj("note_create_params")!!
        assertEquals("music caption", musicCaption.str("text"))
        assertEquals("1", musicCaption.str("note_style"))
        assertEquals(
            "asset",
            musicCaption.obj("note_create_info")!!
                .obj("music_note_create_info")!!.str("audio_asset_id")
        )

        val locationCaption = NotesPayloadBuilders.buildCreateInboxTrayItemVariables(
            NoteCreateSpec(
                text = "location caption",
                location = LocationNoteCreateInfo(
                    longitude = 1.0,
                    locationIdType = "META_PLACE_ID",
                    locationId = "place",
                    latitude = 2.0
                )
            )
        ).obj("request")!!.obj("additional_params")!!.obj("note_create_params")!!
        assertEquals("location caption", locationCaption.str("text"))
        assertEquals("5", locationCaption.str("note_style"))
        assertEquals(
            "place",
            locationCaption.obj("note_create_info")!!
                .obj("location_note_create_info")!!.str("location_id")
        )

        val musicColor = NotesPayloadBuilders.buildCreateInboxTrayItemVariables(
            NoteCreateSpec(
                text = "x",
                music = MusicNoteCreateInfo(
                    0, "cluster", null, 1, "asset", 15, "browse", "alacorn"
                ),
                customization = NoteCustomization(
                    textColorHex = "#FFFFFF",
                    secondaryTextColorHex = "#FFFFFF",
                    backgroundColorHex = "#0A84FF",
                    activationType = "user_led_customization"
                )
            )
        ).obj("request")!!.obj("additional_params")!!.obj("note_create_params")!!
        assertEquals(
            listOf("text", "note_customization", "note_creation_source", "note_create_info"),
            musicColor.keys.take(4).toList()
        )
        assertEquals("1", musicColor.str("note_style"))
        assertEquals(
            "user_led_customization",
            musicColor.obj("note_customization")!!.str("activation_type")
        )
        assertEquals("#0A84FF", musicColor.obj("note_customization")!!.str("background_color_hex"))
    }

    @Test
    fun otherPayloadBuildersMatchCapturedShapesAndValidation() {
        assertEquals(listOf("item_id"), NotesPayloadBuilders.buildDeleteInboxTrayItemVariables("item-1").keys.toList())
        assertEquals(listOf("inbox_tray_item_ids"), NotesPayloadBuilders.buildImpressionVariables(listOf("item-1")).keys.toList())

        val tray = NotesPayloadBuilders.buildInboxTrayRequestVariables(listOf("item-1", "item-2"))
        assertEquals(
            listOf(
                "should_fetch_hymo_dict",
                "should_fetch_friend_map_user",
                "should_fetch_school_note_dict",
                "should_fetch_friend_map_entrypoint",
                "should_fetch_events_map",
                "should_fetch_comment_info",
                "request",
                "is_saved_media_on_map_enabled",
                "is_location_likes_v2_enabled",
                "is_events_on_map_enabled"
            ),
            tray.keys.toList()
        )
        val trayReq = tray.obj("request")!!
        assertEquals(
            listOf(
                "include_friend_map_pog",
                "include_quicksnap_pog",
                "include_events_pog",
                "inbox_tray_item_ids_on_client"
            ),
            trayReq.keys.toList()
        )
        assertTrue(tray.bool("should_fetch_friend_map_user")!!)
        assertTrue(tray.bool("should_fetch_friend_map_entrypoint")!!)
        assertTrue(trayReq.bool("include_friend_map_pog")!!)
        assertFalse(trayReq.bool("include_quicksnap_pog")!!)
        assertFalse(trayReq.bool("include_events_pog")!!)
        assertEquals(2, (trayReq["inbox_tray_item_ids_on_client"] as JsonArray).size)

        val forUser = NotesPayloadBuilders.buildInboxTrayRequestForUserVariables("1001")
        assertEquals(
            listOf(
                "user_id",
                "should_fetch_hymo_dict",
                "should_fetch_friend_map_user",
                "should_fetch_school_note_dict",
                "should_fetch_friend_map_entrypoint",
                "should_fetch_events_map",
                "should_fetch_comment_info",
                "is_saved_media_on_map_enabled",
                "is_location_likes_v2_enabled",
                "is_events_on_map_enabled"
            ),
            forUser.keys.toList()
        )
        assertEquals("1001", forUser.str("user_id"))
        assertEquals("false", forUser.str("should_fetch_friend_map_user"))
        assertEquals("true", forUser.str("is_saved_media_on_map_enabled"))
        assertEquals("false", forUser.str("is_location_likes_v2_enabled"))

        val ctas = NotesPayloadBuilders.buildNoteCtasVariables(3600)
        assertEquals("3600", ctas.obj("request")!!.str("timezone_offset_seconds"))
        assertEquals("ALL", ctas.obj("request")!!.str("surface"))
        assertEquals(listOf("timezone_offset_seconds", "surface"), ctas.obj("request")!!.keys.toList())
        assertTrue(NotesPayloadBuilders.buildListeningNowVariables().isEmpty())
        assertEquals("1001", NotesPayloadBuilders.buildSpotifyAccountLinkingVariables("1001").str("user_id"))
        assertEquals(
            listOf("locale"),
            NotesPayloadBuilders.buildEmojiKeywordsVariables("en_US").keys.toList()
        )
        assertEquals(
            "en_US",
            NotesPayloadBuilders.buildEmojiKeywordsVariables("en_US").str("locale")
        )

        assertThrows {
            NotesPayloadBuilders.buildCreateInboxTrayItemVariables(NoteCreateSpec(text = "   "))
        }
        assertThrows { NotesPayloadBuilders.buildDeleteInboxTrayItemVariables("  ") }
        assertThrows { NotesPayloadBuilders.buildImpressionVariables(emptyList()) }
        assertThrows { NotesPayloadBuilders.buildInboxTrayRequestForUserVariables("abc") }
        assertThrows {
            NotesPayloadBuilders.buildCreateInboxTrayItemVariables(
                NoteCreateSpec(
                    text = "",
                    music = MusicNoteCreateInfo(
                        0, "cluster", null, 1, "asset", 15, "browse", "alacorn"
                    ),
                    gif = GifNoteCreateInfo(null, "gif")
                )
            )
        }
    }

    // ---------------------------------------------------------------------
    // Response parsers
    // ---------------------------------------------------------------------

    @Test
    fun parseFullInboxTrayWithMusicThemeMetadataAndPlaceholders() {
        val body = """
            {
              "data": {
                "xdt_get_inbox_tray_items": {
                  "inbox_tray_items": [
                    {
                      "__is_XDTInboxTrayItem": true,
                      "inbox_tray_item_type": "note",
                      "inbox_tray_item_id": "item-synthetic-1",
                      "pog_info": {
                        "__is_XDTInboxTrayItemPogInfo": true,
                        "num_pog_users": 2,
                        "pog_style": "note",
                        "pog_users": [
                          {
                            "__typename": "XDTUserDict",
                            "strong_id__": "1001",
                            "id": "1001",
                            "__is_XDTUserDict": true,
                            "full_name": "Synthetic User",
                            "profile_pic_url": "https://example.invalid/p.png",
                            "username": "synthetic_user",
                            "friendship_status": null,
                            "birthday_today_visibility_for_viewer": "NONE",
                            "hymo_team": null
                          }
                        ]
                      },
                      "note_dict": {
                        "__typename": "XDTNoteDict",
                        "strong_id__": "note-synthetic-1",
                        "note_id": "note-synthetic-1",
                        "__is_XDTLazyNoteDict": true,
                        "text": "synthetic note body",
                        "note_style": 1,
                        "reaction_info": {
                          "__is_XDTNoteEmojiReactionsResponse": true,
                          "reactions": [],
                          "paging_info": {"max_id": null, "more_available": false}
                        },
                        "note_response_info": {
                          "__is_XDTNoteResponseInfo": true,
                          "music_note_response_info": {
                            "__is_XDTMusicNoteResponseInfo": true,
                            "music_info": {
                              "__is_XDTMusicInfo": true,
                              "music_asset_info": {
                                "__is_XDTTrackData": true,
                                "id": "track-1",
                                "display_artist": "Synthetic Artist",
                                "title": "Synthetic Track",
                                "is_explicit": false,
                                "progressive_download_url": "https://example.invalid/a.m4a",
                                "dash_manifest": null,
                                "audio_asset_id": "asset-1",
                                "artist_id": "artist-1",
                                "audio_cluster_id": "cluster-1",
                                "allows_saving": true,
                                "cover_artwork_uri": "https://example.invalid/c.jpg",
                                "cover_artwork_thumbnail_uri": "https://example.invalid/t.jpg",
                                "duration_in_ms": 30000,
                                "has_lyrics": true,
                                "lyrics": null
                              },
                              "music_consumption_info": {
                                "__is_XDTMusicConsumptionInfoDict": true,
                                "audio_asset_start_time_in_ms": 1200,
                                "overlap_duration_in_ms": 30000,
                                "derived_content_id": "derived-1",
                                "should_mute_audio": false,
                                "placeholder_profile_pic_url": "",
                                "should_mute_audio_reason": ""
                              }
                            },
                            "num_spotify_saves": 1,
                            "num_dsp_saves": 2,
                            "is_spotify_save_eligible": true,
                            "selected_lyrics": "synthetic lyrics",
                            "dsp_metadata": {
                              "__is_XDTDSPMetadata": true,
                              "linked_dsp": [],
                              "dsp_link_options": ["SPOTIFY"],
                              "dsp_track_metadata_list": [
                                {
                                  "dsp_name": "SPOTIFY",
                                  "has_user_saved": false,
                                  "dsp_track_id": "track-1"
                                }
                              ]
                            }
                          },
                          "listening_now_response_info": null,
                          "location_note_response_info": null,
                          "knowledge_graph_note_response_info": null,
                          "game_note_response_info": null,
                          "gif_note_response_info": null,
                          "hyperlink_note_response_info": null,
                          "original_audio_note_response_info": null,
                          "note_music_rec_info": null,
                          "poll_note_response_info": null
                        },
                        "audience": 0,
                        "is_emoji_only": false,
                        "is_first_note": false,
                        "external_attribution_url": null,
                        "external_content_uri": null,
                        "first_note_badge_enabled": null,
                        "expires_at": 2000000000,
                        "created_at": 1999913600,
                        "has_translation": false,
                        "update_viewer_birthday_visibility": false,
                        "author_id": "1001",
                        "is_unseen": false,
                        "can_reply": true,
                        "author": {
                          "__typename": "XDTUserDict",
                          "strong_id__": "1001",
                          "id": "1001",
                          "__is_XDTUserDict": true,
                          "full_name": "Synthetic User",
                          "profile_pic_url": "https://example.invalid/p.png",
                          "username": "synthetic_user",
                          "friendship_status": {"is_muting_friend_map_location": false},
                          "birthday_today_visibility_for_viewer": "NONE",
                          "hymo_team": null
                        },
                        "custom_theme": {
                          "__typename": "XDTNoteCustomTheme",
                          "__is_XDTNoteCustomTheme": true,
                          "customization_id": "custom-1",
                          "background_color_hex": "#111111",
                          "background_color_gradient_hexes": ["#111111", "#222222"],
                          "stroke_color": "#333333",
                          "text_color_hex": "#444444",
                          "secondary_text_color_hex": "#555555",
                          "activation_type": "eoy_2026_zzz",
                          "effect_activation_type": null,
                          "custom_emoji": "",
                          "num_uses": 3,
                          "note_theme_attribution_info": null,
                          "font_style": null
                        },
                        "note_comment_info": null
                      },
                      "note_group_dict": null,
                      "is_sparse_item": false,
                      "ambient_data_dict": null,
                      "friend_map_entrypoint": null
                    }
                  ],
                  "inbox_tray_metadata": {
                    "__is_XDTInboxTrayMetadata": true,
                    "ranking_session_id": "session-1",
                    "display_expired_ln_toast": false,
                    "should_show_grey_birthday_indicator": false,
                    "friend_apps_has_new": false,
                    "friend_apps_newest_ts": null,
                    "friend_apps_new_count": 0
                  }
                }
              }
            }
        """.trimIndent()
        val parsed = NotesResponseParser.parseInboxTray(body)
        assertEquals(1, parsed.items.size)
        val item = parsed.items.single()
        assertTrue(item.isXdtInboxTrayItem == true)
        assertEquals("note", item.inboxTrayItemType)
        assertEquals("item-synthetic-1", item.inboxTrayItemId)
        assertFalse(item.isSparseItem == true)
        assertEquals(2, item.pogInfo?.numPogUsers ?: -1)
        assertEquals("synthetic_user", item.pogInfo?.pogUsers?.single()?.username)
        val note = item.noteDict!!
        assertEquals("note-synthetic-1", note.noteId)
        assertEquals("synthetic note body", note.text)
        assertEquals(1, note.noteStyle ?: -1)
        assertEquals(0, note.audience ?: -1)
        assertTrue(note.isLazyNoteDict)
        assertFalse(note.isEmojiOnly == true)
        assertEquals(2000000000L, note.expiresAt ?: -1L)
        assertEquals(1999913600L, note.createdAt ?: -1L)
        assertEquals("1001", note.authorId)
        assertEquals("synthetic_user", note.author?.username)
        assertTrue(note.canReply == true)
        val theme = note.customTheme!!
        assertEquals("custom-1", theme.customizationId)
        assertEquals("#111111", theme.backgroundColorHex)
        assertEquals(listOf("#111111", "#222222"), theme.backgroundColorGradientHexes)
        assertEquals("eoy_2026_zzz", theme.activationType)
        assertEquals(3, theme.numUses ?: -1)
        val music = note.noteResponseInfo?.musicNoteResponseInfo!!
        assertEquals("Synthetic Track", music.musicInfo?.musicAssetInfo?.title)
        assertEquals(30000L, music.musicInfo?.musicAssetInfo?.durationInMs ?: -1L)
        assertEquals(1200L, music.musicInfo?.musicConsumptionInfo?.audioAssetStartTimeInMs ?: -1L)
        assertEquals("synthetic lyrics", music.selectedLyrics)
        assertEquals(2, music.numDspSaves ?: -1)
        assertEquals("SPOTIFY", music.dspMetadata?.dspTrackMetadataList?.single()?.dspName)
        assertNull(note.noteResponseInfo?.gifNoteResponseInfo)
        assertNull(note.noteResponseInfo?.locationNoteResponseInfo)
        assertEquals(0, parsed.sparseItemCount)
        assertEquals("session-1", parsed.metadata?.rankingSessionId)
    }

    @Test
    fun parseV453AliasRootMarkersAndSparseItems() {
        val body = """
            {
              "data": {
                "1${'$'}xdt_get_inbox_tray_items(request:${'$'}request)": {
                  "inbox_tray_items": [
                    {
                      "is_fulfilled__": {"name": "XDTInboxTrayItem"},
                      "inbox_tray_item_type": "note",
                      "inbox_tray_item_id": "item-alias-1",
                      "note_dict": {
                        "is_fulfilled__": {"name": "XDTLazyNoteDict"},
                        "note_id": "note-alias-1",
                        "text": "alias note",
                        "note_style": 0,
                        "author_id": "1001",
                        "custom_theme": {
                          "is_fulfilled__": {"name": "XDTNoteCustomTheme"},
                          "customization_id": "theme-alias",
                          "text_color_hex": "#000000"
                        }
                      },
                      "is_sparse_item": false
                    },
                    {
                      "inbox_tray_item_type": "note",
                      "inbox_tray_item_id": "item-alias-2",
                      "note_dict": null,
                      "is_sparse_item": true
                    },
                    {
                      "inbox_tray_item_type": "friend_map",
                      "inbox_tray_item_id": "item-friend-map",
                      "note_dict": null,
                      "is_sparse_item": false,
                      "friend_map_entrypoint": {"updates_count": 1}
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val parsed = NotesResponseParser.parseInboxTray(body)
        assertEquals(3, parsed.items.size)
        val full = parsed.items[0]
        assertTrue(full.isXdtInboxTrayItem == true)
        assertTrue(full.noteDict!!.isLazyNoteDict)
        assertEquals("alias note", full.noteDict?.text)
        assertTrue(full.noteDict?.customTheme?.isXdtNoteCustomTheme == true)
        assertEquals("theme-alias", full.noteDict?.customTheme?.customizationId)
        val sparse = parsed.items[1]
        assertTrue(sparse.isSparseItem == true)
        assertNull(sparse.noteDict)
        assertEquals(1, parsed.sparseItemCount)
        assertEquals("friend_map", parsed.items[2].inboxTrayItemType)
    }

    @Test
    fun parseTrayCacheMergesSparseItemsByItemIdAndNeverDeletesCachedNotes() {
        val cache = NotesTrayCache()
        val full = InboxTrayItem(
            inboxTrayItemType = "note",
            inboxTrayItemId = "item-1",
            noteDict = NoteDict(
                noteId = "item-1",
                text = "cached text",
                authorId = "1001",
                noteStyle = 0
            ),
            isSparseItem = false
        )
        val first = cache.merge(listOf(full))
        assertEquals("cached text", first.single().noteDict?.text)

        val sparse = InboxTrayItem(
            inboxTrayItemType = "note",
            inboxTrayItemId = "item-1",
            noteDict = null,
            isSparseItem = true
        )
        val merged = cache.merge(listOf(sparse))
        assertEquals(1, merged.size)
        assertTrue(merged.single().isSparseItem == true)
        assertEquals("cached text", merged.single().noteDict?.text)
        assertEquals("cached text", cache.snapshot().single().noteDict?.text)

        val fullReplacement = InboxTrayItem(
            inboxTrayItemType = "note",
            inboxTrayItemId = "item-2",
            noteDict = NoteDict(noteId = "item-2", text = "new text"),
            isSparseItem = false
        )
        val replaced = cache.merge(listOf(fullReplacement))
        assertEquals(listOf("item-2"), replaced.map { it.inboxTrayItemId })
    }

    @Test
    fun parseCreateDeleteImpressionsAndCtas() {
        val createBody = createSuccessBody(
            itemId = "note-synthetic-1",
            text = "synthetic created",
            style = 0,
            success = true
        )
        val created = NotesResponseParser.parseCreateInboxTrayItem(createBody)
        assertTrue(created.success == true)
        assertEquals("note-synthetic-1", created.inboxTrayItem?.noteDict?.noteId)
        assertEquals("synthetic created", created.inboxTrayItem?.noteDict?.text)
        assertNull(created.exceptionMessage)

        val rejected = NotesResponseParser.parseCreateInboxTrayItem(
            createErrorBody(success = false, message = "synthetic failure")
        )
        assertFalse(rejected.success == true)
        assertEquals("synthetic failure", rejected.exceptionMessage)
        assertEquals("SYNTHETIC", rejected.exceptionCause)

        val deleted = NotesResponseParser.parseDeleteInboxTrayItem(
            """{"data":{"xdt_delete_inbox_tray_item":null}}"""
        )
        assertTrue(deleted.success)
        val deleteRejected = NotesResponseParser.parseDeleteInboxTrayItem(
            """{"data":{"xdt_delete_inbox_tray_item":{"success":false,"exception_message":"synthetic delete failure"}}}"""
        )
        assertFalse(deleteRejected.success)
        assertEquals("synthetic delete failure", deleteRejected.exceptionMessage)

        assertTrue(NotesResponseParser.parseImpression("""{"data":{"xdt_log_inbox_tray_item_impression":true}}"""))
        assertFalse(NotesResponseParser.parseImpression("""{"data":{"xdt_log_inbox_tray_item_impression":false}}"""))

        val ctas = NotesResponseParser.parseNoteCtas(
            """
            {
              "data": {
                "1${'$'}xdt_fetch_user_ctas_notes(request:${'$'}request)": {
                  "cta_surfaces": [
                    {
                      "__is_XDTNotesSurfaceCTAs": true,
                      "surface": "ALL",
                      "cta_list": [
                        {"cta_id": null, "cta_type": "PROMPT", "text": "Synthetic prompt"}
                      ]
                    }
                  ]
                }
              }
            }
            """.trimIndent()
        )
        assertEquals(1, ctas.ctaSurfaces.size)
        assertTrue(ctas.ctaSurfaces.single().isXdtNotesSurfaceCtas)
        assertEquals("Synthetic prompt", ctas.ctaSurfaces.single().ctaList.single().text)
    }

    @Test
    fun errorMapperMapsHttpGraphqlAndCheckpointRateLimitStates() {
        assertEquals(NotesErrorCode.INVALID_PAYLOAD, NotesErrorMapper.invalidPayload().code)
        assertEquals(NotesErrorCode.NOT_LOGGED_IN, NotesErrorMapper.mapHttpOrBody(401, "")?.code)
        assertEquals(NotesErrorCode.RATE_LIMITED, NotesErrorMapper.mapHttpOrBody(429, "")?.code)
        assertEquals(
            NotesErrorCode.CHECKPOINT_REQUIRED,
            NotesErrorMapper.mapHttpOrBody(403, "checkpoint_required")?.code
        )
        assertEquals(
            NotesErrorCode.CHECKPOINT_REQUIRED,
            NotesErrorMapper.mapHttpOrBody(200, """{"message":"challenge_required"}""")?.code
        )
        assertEquals(
            NotesErrorCode.RATE_LIMITED,
            NotesErrorMapper.mapHttpOrBody(400, """{"error_type":"rate_limit"}""")?.code
        )
        assertEquals(
            NotesErrorCode.SERVER_REJECTED,
            NotesErrorMapper.mapHttpOrBody(200, """{"errors":[{"message":"synthetic"}]}""")?.code
        )
        assertEquals(
            NotesErrorCode.SERVER_REJECTED,
            NotesErrorMapper.mapHttpOrBody(500, "")?.code
        )
        assertNull(NotesErrorMapper.mapHttpOrBody(200, """{"data":{}}"""))
    }

    // ---------------------------------------------------------------------
    // Host client and action handler
    // ---------------------------------------------------------------------

    @Test
    fun notesClientMapsTransportFailuresAndSuccess() = runBlocking {
        val rateLimited = FakeTransport(
            mutableListOf(
                reply(429, ""),
                reply(200, """{"message":"challenge_required"}"""),
                reply(200, """{"errors":[{"message":"synthetic error"}]}"""),
                fail()
            )
        )
        val client = NotesClient(rateLimited, selfUserIdProvider = { "1001" })
        val limited = client.readInboxTray()
        assertTrue(limited is NotesOutcome.Failure)
        assertEquals(NotesErrorCode.RATE_LIMITED, (limited as NotesOutcome.Failure).error.code)

        val checkpoint = client.readInboxTray()
        assertEquals(
            NotesErrorCode.CHECKPOINT_REQUIRED,
            (checkpoint as NotesOutcome.Failure).error.code
        )
        val graphQlError = client.readInboxTray()
        assertEquals(
            NotesErrorCode.SERVER_REJECTED,
            (graphQlError as NotesOutcome.Failure).error.code
        )
        val network = client.readInboxTray()
        assertEquals(NotesErrorCode.NETWORK_ERROR, (network as NotesOutcome.Failure).error.code)

        val call = rateLimited.calls.first()
        assertEquals(NotesApi.Operations.INBOX_TRAY, call.friendlyName)
        assertEquals(NotesApi.RootFields.INBOX_TRAY, call.rootField)
        assertEquals(NotesApi.DocIds.INBOX_TRAY, call.docId)
        assertEquals(NotesApi.ClientEndpoints.MAIN_FEED, call.clientEndpoint)
    }

    @Test
    fun notesClientReadsTrayAndProfileAndCachesOwnNoteId() = runBlocking {
        val trayBody = trayBody(
            """{
              "inbox_tray_item_type":"note",
              "inbox_tray_item_id":"item-1",
              "note_dict":{"note_id":"item-1","text":"synthetic","note_style":0,"author_id":"1001","expires_at":12345}
            }"""
        )
        val transport = FakeTransport(
            mutableListOf(
                reply(200, trayBody),
                reply(200, """{"data":{"xdt_get_inbox_tray_items":{"inbox_tray_items":[],"inbox_tray_metadata":null}}}"""),
                reply(200, createSuccessBody("item-1", "synthetic created"))
            )
        )
        val client = NotesClient(transport, selfUserIdProvider = { "1001" })
        val tray = client.readInboxTray(listOf("known-1"))
        assertTrue(tray is NotesOutcome.Success)
        assertEquals("synthetic", (tray as NotesOutcome.Success).value.items.single().noteDict?.text)
        assertEquals("item-1", client.cachedOwnNoteId())
        assertEquals(12345L, client.cachedOwnNoteExpiresAt() ?: -1L)

        val profile = client.readProfileNote("1001")
        assertTrue(profile is NotesOutcome.Success)
        assertNull(client.cachedOwnNoteId())
        assertEquals(NotesApi.ClientEndpoints.PROFILE_SELF, transport.calls[1].clientEndpoint)

        val created = client.createNote(NoteCreateSpec(text = "synthetic created"))
        assertTrue(created is NotesOutcome.Success)
        assertEquals("item-1", (created as NotesOutcome.Success).value.note.noteId)
        assertEquals("item-1", client.cachedOwnNoteId())
        assertEquals(NotesApi.Operations.CREATE_ITEM, transport.calls[2].friendlyName)
        assertEquals(NotesApi.ClientEndpoints.NOTES_CREATION_SHEET, transport.calls[2].clientEndpoint)
    }

    @Test
    fun notesClientCreateServerRejectionIsServerRejectedWithoutRawLogging() = runBlocking {
        val secret = "server-diagnostic-that-must-not-be-copied"
        val transport = FakeTransport(
            mutableListOf(
                reply(200, createErrorBody(success = false, message = secret)),
                reply(200, """{"data":{"xdt_create_inbox_tray_item":{"success":false,"exception_message":"$secret"}}}"""),
                reply(200, """{"data":{"xdt_delete_inbox_tray_item":null}}""")
            )
        )
        val client = NotesClient(transport, selfUserIdProvider = { "1001" })
        val first = client.createNote(NoteCreateSpec(text = "synthetic"))
        assertEquals(
            NotesErrorCode.SERVER_REJECTED,
            (first as NotesOutcome.Failure).error.code
        )
        assertFalse(first.error.message.contains(secret))
        val second = client.createNote(NoteCreateSpec(text = "synthetic"))
        assertEquals(
            NotesErrorCode.SERVER_REJECTED,
            (second as NotesOutcome.Failure).error.code
        )
        val delete = client.deleteNote("item-1")
        assertTrue(delete is NotesOutcome.Success)
    }

    @Test
    fun actionRegistryIsAuthoritativeAndRequiresMatchingApproval() = runBlocking {
        assertEquals(NotesActionClassification.READ, NotesActionRegistry.classify("notes.parse"))
        assertEquals(NotesActionClassification.WRITE, NotesActionRegistry.classify("notes.create"))
        assertEquals(NotesActionClassification.WRITE, NotesActionRegistry.classify("notes.delete"))
        assertEquals(NotesApprovalClass.SIDE_EFFECT_WRITE, NotesActionRegistry.requiredApproval("notes.create"))
        assertEquals(NotesApprovalClass.DELETE, NotesActionRegistry.requiredApproval("notes.delete"))
        assertNull(NotesActionRegistry.requiredApproval("notes.parse"))
        assertNull(NotesActionRegistry.classify("notes.unknown"))

        val transport = FakeTransport(
            mutableListOf(
                reply(200, trayBody("""{"inbox_tray_item_type":"note","inbox_tray_item_id":"item-1","note_dict":{"note_id":"item-1","author_id":"1001","text":"synthetic"}}""")),
                reply(200, createSuccessBody("item-1", "synthetic created"))
            )
        )
        val client = NotesClient(transport, selfUserIdProvider = { "1001" })
        val handler = NotesActionHandler(client)

        val unknown = handler.handle(NotesActionRequest("notes.unknown"))
        assertEquals(NotesErrorCode.NOT_SUPPORTED, (unknown.error)?.code)

        val spoofCreate = handler.handle(
            NotesActionRequest(
                action = "notes.create",
                payload = Json.parseToJsonElement(
                    """{"text":"synthetic","classification":"READ","approval":true}"""
                ).jsonObject
            )
        )
        assertEquals(NotesErrorCode.APPROVAL_REQUIRED, spoofCreate.error?.code)

        val wrongClass = handler.handle(
            NotesActionRequest(
                action = "notes.create",
                payload = Json.parseToJsonElement("""{"text":"synthetic"}""").jsonObject,
                approval = NotesApprovalGrant(
                    action = "notes.create",
                    approved = true,
                    classification = NotesActionClassification.READ,
                    approvalClass = NotesApprovalClass.SIDE_EFFECT_WRITE
                )
            )
        )
        assertEquals(NotesErrorCode.APPROVAL_REQUIRED, wrongClass.error?.code)

        val wrongAction = handler.handle(
            NotesActionRequest(
                action = "notes.delete",
                payload = Json.parseToJsonElement("""{"note_id":"item-1"}""").jsonObject,
                approval = NotesApprovalGrant(
                    action = "notes.create",
                    approved = true,
                    classification = NotesActionClassification.WRITE,
                    approvalClass = NotesApprovalClass.SIDE_EFFECT_WRITE
                )
            )
        )
        assertEquals(NotesErrorCode.APPROVAL_REQUIRED, wrongAction.error?.code)

        val parse = handler.handle(
            NotesActionRequest(
                action = "notes.parse",
                payload = Json.parseToJsonElement("""{"scope":"profile","target_user_id":"1001"}""").jsonObject
            )
        )
        assertTrue(parse.ok)
        assertEquals("synthetic", parse.fields["notes"]!!.let { (it as JsonArray).single().jsonObject.str("text") })
        assertEquals(1, transport.calls.size)

        val create = handler.handle(
            NotesActionRequest(
                action = "notes.create",
                payload = Json.parseToJsonElement("""{"text":"synthetic created","visibility":"ALL"}""").jsonObject,
                approval = NotesApprovalGrant(
                    action = "notes.create",
                    approved = true,
                    classification = NotesActionClassification.WRITE,
                    approvalClass = NotesApprovalClass.SIDE_EFFECT_WRITE
                )
            )
        )
        assertTrue(create.ok)
        assertEquals(
            "item-1",
            create.fields["note"]!!.jsonObject.str("note_id")
        )
        assertEquals(2, transport.calls.size)
    }

    @Test
    fun actionCreateValidatesPayloadAndSupportsStructuredMusicLocationGif() = runBlocking {
        val transport = FakeTransport(
            mutableListOf(
                reply(200, createSuccessBody("item-1", "synthetic created"))
            )
        )
        val client = NotesClient(transport, selfUserIdProvider = { "1001" })
        val handler = NotesActionHandler(client)
        val grant = NotesApprovalGrant(
            action = "notes.create",
            approved = true,
            classification = NotesActionClassification.WRITE,
            approvalClass = NotesApprovalClass.SIDE_EFFECT_WRITE
        )

        val invalidVisibility = handler.handle(
            NotesActionRequest(
                "notes.create",
                Json.parseToJsonElement("""{"text":"x","visibility":"FANS_ONLY"}""").jsonObject,
                grant
            )
        )
        assertEquals(NotesErrorCode.INVALID_PAYLOAD, invalidVisibility.error?.code)
        assertTrue(transport.calls.isEmpty())

        val invalidColor = handler.handle(
            NotesActionRequest(
                "notes.create",
                Json.parseToJsonElement("""{"text":"x","color":"neon"}""").jsonObject,
                grant
            )
        )
        assertEquals(NotesErrorCode.INVALID_PAYLOAD, invalidColor.error?.code)
        assertTrue(transport.calls.isEmpty())

        val invalidCustom = handler.handle(
            NotesActionRequest(
                "notes.create",
                Json.parseToJsonElement(
                    """{"text":"x","color":{"text_color_hex":"#111111","secondary_text_color_hex":"#222222","background_color_hex":"#333333","activation_type":"unknown"}}"""
                ).jsonObject,
                grant
            )
        )
        assertEquals(NotesErrorCode.INVALID_PAYLOAD, invalidCustom.error?.code)

        val missingMusicFields = handler.handle(
            NotesActionRequest(
                "notes.create",
                Json.parseToJsonElement("""{"text":"","music":{"audio_asset_id":"a"}}""").jsonObject,
                grant
            )
        )
        assertEquals(NotesErrorCode.INVALID_PAYLOAD, missingMusicFields.error?.code)
        assertTrue(transport.calls.isEmpty())

        val created = handler.handle(
            NotesActionRequest(
                "notes.create",
                Json.parseToJsonElement(
                    """
                    {
                      "text": "",
                      "color": "default",
                      "music": {
                        "audio_asset_id": "asset-1",
                        "audio_cluster_id": "cluster-1",
                        "start_time": 0,
                        "duration": 1000,
                        "audio_apply_source": 15,
                        "selected_lyrics": null,
                        "browse_session_id": "browse-1",
                        "alacorn_session_id": "alacorn-1"
                      },
                      "visibility": "ALL"
                    }
                    """.trimIndent()
                ).jsonObject,
                grant
            )
        )
        assertTrue(created.ok)
        val sentVars = Json.parseToJsonElement(transport.calls.single().variablesJson).jsonObject
        val params = sentVars.obj("request")!!.obj("additional_params")!!
            .obj("note_create_params")!!
        assertEquals("1", params.str("note_style"))
        assertEquals("asset-1", params.obj("note_create_info")!!
            .obj("music_note_create_info")!!.str("audio_asset_id"))
    }

    @Test
    fun actionDeleteUsesCacheExplicitIdAndFreshStateRead() = runBlocking {
        val deleteResponse = """{"data":{"xdt_delete_inbox_tray_item":null}}"""
        val emptyProfile = """{"data":{"xdt_get_inbox_tray_items":{"inbox_tray_items":[],"inbox_tray_metadata":null}}}"""
        val ownProfile = trayBody(
            """{"inbox_tray_item_type":"note","inbox_tray_item_id":"item-fresh","note_dict":{"note_id":"item-fresh","text":"synthetic","author_id":"1001"}}"""
        )
        val transport = FakeTransport(
            mutableListOf(
                // A. fresh state read shows no note -> already absent, no delete call
                reply(200, emptyProfile),
                // B. fresh state read resolves own note; explicit mismatch refuses
                reply(200, ownProfile),
                // C. resolved delete + follow-up verification read
                reply(200, deleteResponse),
                reply(200, emptyProfile),
                // D. cached delete + follow-up verification read
                reply(200, deleteResponse),
                reply(200, emptyProfile)
            )
        )
        val client = NotesClient(transport, selfUserIdProvider = { "1001" })
        val handler = NotesActionHandler(client)
        val deleteGrant = NotesApprovalGrant(
            action = "notes.delete",
            approved = true,
            classification = NotesActionClassification.WRITE,
            approvalClass = NotesApprovalClass.DELETE
        )

        // No cache: first read empty -> already absent, no delete request.
        val alreadyAbsent = handler.handle(
            NotesActionRequest(
                "notes.delete",
                Json.parseToJsonElement("{}").jsonObject,
                deleteGrant
            )
        )
        assertTrue(alreadyAbsent.ok)
        assertTrue(alreadyAbsent.fields.bool("already_absent")!!)
        assertTrue(alreadyAbsent.fields.bool("verified")!!)
        assertTrue(transport.calls.all { it.friendlyName == NotesApi.Operations.INBOX_TRAY_FOR_USER })

        // Fresh read resolves item-fresh; explicit mismatch refuses before delete.
        val wrongExplicit = handler.handle(
            NotesActionRequest(
                "notes.delete",
                Json.parseToJsonElement("""{"note_id":"item-wrong"}""").jsonObject,
                deleteGrant
            )
        )
        assertEquals(NotesErrorCode.ITEM_ID_MISMATCH, wrongExplicit.error?.code)
        assertEquals(2, transport.calls.size)

        // Cache now resolved by the read; delete and follow-up read verify.
        val resolved = handler.handle(
            NotesActionRequest(
                "notes.delete",
                Json.parseToJsonElement("""{"note_id":"item-fresh"}""").jsonObject,
                deleteGrant
            )
        )
        assertTrue(resolved.ok)
        assertEquals("item-fresh", resolved.fields.str("deleted_item_id"))
        assertTrue(resolved.fields.bool("verified")!!)
        assertNull(client.cachedOwnNoteId())
        assertEquals(NotesApi.Operations.DELETE_ITEM, transport.calls[2].friendlyName)
        assertEquals(NotesApi.ClientEndpoints.NOTES_VIEWER, transport.calls[2].clientEndpoint)

        // Cached delete path (remember cache again).
        client.rememberOwnNoteId("item-cached")
        val cachedDelete = handler.handle(
            NotesActionRequest(
                "notes.delete",
                Json.parseToJsonElement("{}").jsonObject,
                deleteGrant
            )
        )
        assertTrue(cachedDelete.ok)
        assertEquals("item-cached", cachedDelete.fields.str("deleted_item_id"))
        assertEquals(NotesApi.Operations.DELETE_ITEM, transport.calls[4].friendlyName)

        client.rememberOwnNoteId("item-cached")
        val mismatchCached = handler.handle(
            NotesActionRequest(
                "notes.delete",
                Json.parseToJsonElement("""{"note_id":"item-other"}""").jsonObject,
                deleteGrant
            )
        )
        assertEquals(NotesErrorCode.ITEM_ID_MISMATCH, mismatchCached.error?.code)
        assertEquals(6, transport.calls.size)

        // Fresh state read first (ownProfile) then checkpoint on delete.
        client.clearOwnNoteId()
        val checkpointTransport = FakeTransport(
            mutableListOf(
                reply(200, ownProfile),
                reply(200, """{"message":"checkpoint_required"}""")
            )
        )
        val checkpointClient = NotesClient(checkpointTransport, selfUserIdProvider = { "1001" })
        val checkpointHandler = NotesActionHandler(checkpointClient)
        val checkpoint = checkpointHandler.handle(
            NotesActionRequest(
                "notes.delete",
                Json.parseToJsonElement("{}").jsonObject,
                deleteGrant
            )
        )
        assertEquals(NotesErrorCode.CHECKPOINT_REQUIRED, checkpoint.error?.code)
        assertEquals(2, checkpointTransport.calls.size)
        assertEquals(NotesApi.Operations.DELETE_ITEM, checkpointTransport.calls[1].friendlyName)
    }

    @Test
    fun actionDeleteRefusesWithoutResolvedItemIdOrSelfId() = runBlocking {
        val transport = FakeTransport(mutableListOf())
        val client = NotesClient(transport, selfUserIdProvider = { "" })
        val handler = NotesActionHandler(client)
        val grant = NotesApprovalGrant(
            action = "notes.delete",
            approved = true,
            classification = NotesActionClassification.WRITE,
            approvalClass = NotesApprovalClass.DELETE
        )
        val unresolved = handler.handle(
            NotesActionRequest(
                "notes.delete",
                Json.parseToJsonElement("{}").jsonObject,
                grant
            )
        )
        assertEquals(NotesErrorCode.ITEM_ID_UNRESOLVED, unresolved.error?.code)
        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun actionParseResolvesUsernameAndRejectsUnknownTarget() = runBlocking {
        val profileBody = trayBody(
            """{"inbox_tray_item_type":"note","inbox_tray_item_id":"item-1","note_dict":{"note_id":"item-1","text":"synthetic","author_id":"2002","author":{"id":"2002","username":"other","full_name":"Other"}}}"""
        )
        val transport = FakeTransport(
            mutableListOf(
                reply(200, profileBody),
                reply(200, """{"message":"challenge_required"}""")
            )
        )
        val client = NotesClient(transport, selfUserIdProvider = { "1001" })
        val handler = NotesActionHandler(client) { username ->
            if (username == "other") "2002" else null
        }
        val parsed = handler.handle(
            NotesActionRequest(
                "notes.parse",
                Json.parseToJsonElement("""{"target_username":"other","scope":"profile"}""").jsonObject
            )
        )
        assertTrue(parsed.ok)
        val note = (parsed.fields["notes"] as JsonArray).single().jsonObject
        assertEquals("2002", note.str("author_id"))
        assertEquals("other", note.str("author_username"))
        assertEquals("profile", note.str("source"))
        assertEquals(NotesApi.Operations.INBOX_TRAY_FOR_USER, transport.calls.single().friendlyName)
        assertEquals(NotesApi.ClientEndpoints.SEARCH_TYPEAHEAD, transport.calls.single().clientEndpoint)

        val unknown = handler.handle(
            NotesActionRequest(
                "notes.parse",
                Json.parseToJsonElement("""{"target_username":"missing"}""").jsonObject
            )
        )
        assertEquals(NotesErrorCode.USERNAME_NOT_RESOLVED, unknown.error?.code)

        val inbox = handler.handle(
            NotesActionRequest(
                "notes.parse",
                Json.parseToJsonElement("""{"scope":"inbox_tray"}""").jsonObject
            )
        )
        assertEquals(NotesErrorCode.CHECKPOINT_REQUIRED, inbox.error?.code)
        assertEquals(NotesApi.Operations.INBOX_TRAY, transport.calls.last().friendlyName)
    }

    @Test
    fun parseGifLocationPlaceholdersAndListeningNow() {
        val tray = """
            {
              "data": {
                "xdt_get_inbox_tray_items": {
                  "inbox_tray_items": [
                    {
                      "inbox_tray_item_type": "note",
                      "inbox_tray_item_id": "item-place-1",
                      "note_dict": {
                        "note_id": "item-place-1",
                        "text": "place note",
                        "note_style": 5,
                        "author_id": "1001",
                        "note_response_info": {
                          "music_note_response_info": null,
                          "listening_now_response_info": {
                            "__is_XDTListeningNowResponseInfo": true,
                            "listening_now_state": "ACTIVE",
                            "music_info": {
                              "music_asset_info": {
                                "id": "track-ln",
                                "display_artist": "Synthetic LN Artist",
                                "title": "Synthetic LN Track",
                                "audio_asset_id": "ln-asset",
                                "audio_cluster_id": "ln-cluster",
                                "duration_in_ms": 45000
                              }
                            },
                            "num_spotify_saves": 4,
                            "last_valid_timestamp": 123456,
                            "dsp_metadata": null
                          },
                          "location_note_response_info": {
                            "__is_XDTLocationNoteResponseInfo": true,
                            "location_id": "place-1",
                            "location_name": "Synthetic Place",
                            "latitude": 1.5,
                            "longitude": -2.5
                          },
                          "gif_note_response_info": {
                            "__is_XDTGIFNoteResponseInfo": true,
                            "gif_info": {
                              "id": "gif-1",
                              "gif_media_id": "gif-media-1",
                              "is_sticker": false
                            }
                          },
                          "poll_note_response_info": {"unknown": "kept-as-element"}
                        }
                      },
                      "is_sparse_item": false
                    }
                  ],
                  "inbox_tray_metadata": null
                }
              }
            }
        """.trimIndent()
        val parsed = NotesResponseParser.parseInboxTray(tray)
        val note = parsed.items.single().noteDict!!
        val info = note.noteResponseInfo!!
        val listening = info.listeningNowResponseInfo!!
        assertEquals(true, listening.isListeningNowResponseInfo)
        assertEquals("ACTIVE", listening.listeningNowState)
        assertEquals("Synthetic LN Track", listening.musicInfo?.musicAssetInfo?.title)
        assertEquals(4, listening.numSpotifySaves)
        val location = info.locationNoteResponseInfo as JsonObject
        assertEquals("Synthetic Place", location.str("location_name"))
        val gif = info.gifNoteResponseInfo as JsonObject
        assertEquals("gif-media-1", gif.obj("gif_info")!!.str("gif_media_id"))
        val poll = info.pollNoteResponseInfo as JsonObject
        assertEquals("kept-as-element", poll.str("unknown"))

        val listeningRoot = """
            {
              "data": {
                "xdt_get_listening_now_info": {
                  "__is_XDTListeningNowResponseInfo": true,
                  "listening_now_state": "IDLE",
                  "music_info": null,
                  "num_spotify_saves": null,
                  "num_dsp_saves": null,
                  "is_spotify_save_eligible": null,
                  "last_valid_timestamp": null,
                  "dsp_metadata": null
                }
              }
            }
        """.trimIndent()
        val root = NotesResponseParser.parseListeningNow(listeningRoot)
        assertTrue(root?.isListeningNowResponseInfo == true)
        assertEquals("IDLE", root?.listeningNowState)
        assertNull(root?.musicInfo)
    }

    @Test
    fun notesClientLogsImpressionsAndReadsCtasWithCapturedEnvelopes() = runBlocking {
        val transport = FakeTransport(
            mutableListOf(
                reply(200, """{"data":{"xdt_log_inbox_tray_item_impression":true}}"""),
                reply(
                    200,
                    """{"data":{"xdt_fetch_user_ctas_notes":{"cta_surfaces":[]}}}"""
                )
            )
        )
        val client = NotesClient(transport, selfUserIdProvider = { "1001" })
        val impression = client.logImpressions(listOf("item-1", "item-2"))
        assertTrue(impression is NotesOutcome.Success)
        assertEquals(NotesApi.Operations.LOG_IMPRESSION, transport.calls[0].friendlyName)
        assertEquals(NotesApi.RootFields.LOG_IMPRESSION, transport.calls[0].rootField)
        assertEquals(NotesApi.DocIds.LOG_IMPRESSION, transport.calls[0].docId)
        assertEquals(NotesApi.ClientEndpoints.DIRECT_INBOX, transport.calls[0].clientEndpoint)
        val impressionVars = Json.parseToJsonElement(transport.calls[0].variablesJson).jsonObject
        assertEquals(2, (impressionVars["inbox_tray_item_ids"] as JsonArray).size)

        val ctas = client.readNoteCtas(19800)
        assertTrue(ctas is NotesOutcome.Success)
        assertEquals(NotesApi.Operations.NOTE_CTAS, transport.calls[1].friendlyName)
        assertEquals(NotesApi.RootFields.NOTE_CTAS, transport.calls[1].rootField)
        assertEquals(NotesApi.ClientEndpoints.SELF_PROFILE, transport.calls[1].clientEndpoint)
    }

    @Test
    fun actionCreateSupportsCloseFriendsAndGifCaptionCustomStyle() = runBlocking {
        val transport = FakeTransport(
            mutableListOf(
                reply(200, createSuccessBody("item-cf", "close friends", audience = 1)),
                reply(
                    200,
                    createSuccessBody("item-gif", "gif caption", style = 11, audience = 0)
                )
            )
        )
        val client = NotesClient(transport, selfUserIdProvider = { "1001" })
        val handler = NotesActionHandler(client)
        val grant = NotesApprovalGrant(
            action = "notes.create",
            approved = true,
            classification = NotesActionClassification.WRITE,
            approvalClass = NotesApprovalClass.SIDE_EFFECT_WRITE
        )
        val closeFriends = handler.handle(
            NotesActionRequest(
                "notes.create",
                Json.parseToJsonElement(
                    """{"text":"close friends","visibility":"CLOSE_FRIENDS"}"""
                ).jsonObject,
                grant
            )
        )
        assertTrue(closeFriends.ok)
        val closeFriendsVars =
            Json.parseToJsonElement(transport.calls[0].variablesJson).jsonObject
        assertEquals(
            "1",
            closeFriendsVars.obj("request")!!.str("audience")
        )

        val gifStyle = handler.handle(
            NotesActionRequest(
                "notes.create",
                Json.parseToJsonElement(
                    """
                    {
                      "text": "gif caption",
                      "visibility": "ALL",
                      "gif": {"gif_media_id": "gif-media-1", "is_sticker": null},
                      "color": {
                        "text_color_hex": "#111111",
                        "secondary_text_color_hex": "#222222",
                        "background_color_hex": "#333333",
                        "activation_type": "eoy_2026_disco_ball"
                      }
                    }
                    """.trimIndent()
                ).jsonObject,
                grant
            )
        )
        assertTrue(gifStyle.ok)
        val gifVars = Json.parseToJsonElement(transport.calls[1].variablesJson).jsonObject
        val params = gifVars.obj("request")!!.obj("additional_params")!!
            .obj("note_create_params")!!
        assertEquals(
            listOf(
                "text",
                "note_customization",
                "note_creation_source",
                "note_create_info",
                "external_attribution_url",
                "note_style",
                "external_content_uri",
                "comments_enabled"
            ),
            params.keys.toList()
        )
        assertEquals("11", params.str("note_style"))
        assertEquals("eoy_2026_disco_ball", params.obj("note_customization")!!.str("activation_type"))
        assertEquals(
            "gif-media-1",
            params.obj("note_create_info")!!.obj("gif_note_create_info")!!
                .obj("gif_params")!!.str("gif_media_id")
        )
        assertEquals("item-gif", client.cachedOwnNoteId())
    }

    @Test
    fun replaceSemanticsUpdatesOwnNoteIdFromEachCreateResponse() = runBlocking {
        val transport = FakeTransport(
            mutableListOf(
                reply(200, createSuccessBody("item-first", "first")),
                reply(200, createSuccessBody("item-second", "second")),
                reply(200, createSuccessBody("item-third", "third", audience = 1))
            )
        )
        val client = NotesClient(transport, selfUserIdProvider = { "1001" })
        assertTrue(client.createNote(NoteCreateSpec(text = "first")) is NotesOutcome.Success)
        assertEquals("item-first", client.cachedOwnNoteId())
        assertTrue(client.createNote(NoteCreateSpec(text = "second")) is NotesOutcome.Success)
        assertEquals("item-second", client.cachedOwnNoteId())
        val third = client.createNote(
            NoteCreateSpec(
                text = "third",
                audience = NotesApi.NoteAudience.CLOSE_FRIENDS
            )
        )
        assertTrue(third is NotesOutcome.Success)
        assertEquals("item-third", client.cachedOwnNoteId())
        assertTrue(transport.calls.all { it.friendlyName == NotesApi.Operations.CREATE_ITEM })
        assertEquals("1", Json.parseToJsonElement(transport.calls.last().variablesJson)
            .jsonObject.obj("request")!!.str("audience"))
    }

    @Test
    fun parsePopulatedForUserQueryWithoutMetadata() {
        val body = """
            {
              "data": {
                "__typename": "Query",
                "strong_id__": null,
                "xdt_get_inbox_tray_items": {
                  "inbox_tray_items": [
                    {
                      "__is_XDTInboxTrayItem": true,
                      "inbox_tray_item_type": "note",
                      "inbox_tray_item_id": "item-profile-1",
                      "pog_info": {
                        "__is_XDTInboxTrayItemPogInfo": true,
                        "num_pog_users": 1,
                        "pog_style": "note",
                        "pog_users": []
                      },
                      "note_dict": {
                        "__typename": "XDTNoteDict",
                        "strong_id__": "item-profile-1",
                        "note_id": "item-profile-1",
                        "__is_XDTLazyNoteDict": true,
                        "text": "profile note",
                        "note_style": 0,
                        "reaction_info": {"reactions": [], "paging_info": {"max_id": null, "more_available": false}},
                        "note_response_info": {
                          "__is_XDTNoteResponseInfo": true,
                          "music_note_response_info": null,
                          "listening_now_response_info": null,
                          "location_note_response_info": null,
                          "knowledge_graph_note_response_info": null,
                          "game_note_response_info": null,
                          "gif_note_response_info": null,
                          "hyperlink_note_response_info": null,
                          "original_audio_note_response_info": null,
                          "note_music_rec_info": null,
                          "poll_note_response_info": null
                        },
                        "audience": 0,
                        "is_emoji_only": false,
                        "is_first_note": false,
                        "external_attribution_url": null,
                        "external_content_uri": null,
                        "first_note_badge_enabled": null,
                        "expires_at": 2000000000,
                        "created_at": 1999913600,
                        "has_translation": false,
                        "update_viewer_birthday_visibility": false,
                        "author_id": "1001",
                        "is_unseen": false,
                        "can_reply": true,
                        "author": {
                          "__typename": "XDTUserDict",
                          "strong_id__": "1001",
                          "__is_XDTUserDict": true,
                          "birthday_today_visibility_for_viewer": "NONE",
                          "hymo_team": null,
                          "id": "1001",
                          "full_name": "Synthetic User",
                          "profile_pic_url": "https://example.invalid/p.png",
                          "username": "synthetic_user",
                          "friendship_status": null
                        },
                        "custom_theme": {
                          "__typename": "XDTNoteCustomTheme",
                          "__is_XDTNoteCustomTheme": true,
                          "customization_id": "custom-2",
                          "background_color_hex": "#111111",
                          "background_color_gradient_hexes": [
                            "#111111", "#222222", "#333333", "#444444", "#555555",
                            "#666666", "#777777", "#888888", "#999999"
                          ],
                          "stroke_color": "#333333",
                          "text_color_hex": "#444444",
                          "secondary_text_color_hex": "#444444",
                          "activation_type": "eoy_2026_battery",
                          "effect_activation_type": null,
                          "custom_emoji": "",
                          "num_uses": null,
                          "note_theme_attribution_info": null,
                          "font_style": null
                        },
                        "note_comment_info": null
                      },
                      "note_group_dict": null,
                      "is_sparse_item": false,
                      "ambient_data_dict": null,
                      "friend_map_entrypoint": null
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val parsed = NotesResponseParser.parseInboxTray(
            body,
            NotesApi.RootFields.INBOX_TRAY_FOR_USER
        )
        assertNull(parsed.metadata)
        assertEquals(1, parsed.items.size)
        val note = parsed.items.single().noteDict!!
        assertEquals("profile note", note.text)
        assertEquals("synthetic_user", note.author?.username)
        assertEquals(9, note.customTheme?.backgroundColorGradientHexes?.size)
        assertEquals("eoy_2026_battery", note.customTheme?.activationType)
    }

    @Test
    fun impressionPolicyOnlyLogsFriendMapItemsNeverNotes() = runBlocking {
        val tray = trayBody(
            """
            {
              "inbox_tray_item_type": "note",
              "inbox_tray_item_id": "item-note-1",
              "note_dict": {"note_id": "item-note-1", "text": "synthetic", "author_id": "1001"},
              "is_sparse_item": false
            },
            {
              "inbox_tray_item_type": "friend_map",
              "inbox_tray_item_id": "item-map-1",
              "note_dict": null,
              "is_sparse_item": false,
              "friend_map_entrypoint": {"updates_count": 0}
            }
            """.trimIndent()
        )
        val transport = FakeTransport(
            mutableListOf(
                reply(200, tray),
                reply(200, """{"data":{"xdt_log_inbox_tray_item_impression":true}}""")
            )
        )
        val client = NotesClient(transport, selfUserIdProvider = { "1001" })
        val result = client.readInboxTray()
        assertTrue(result is NotesOutcome.Success)
        val items = (result as NotesOutcome.Success).value.items
        assertEquals(listOf("item-map-1"), NotesImpressionPolicy.eligibleIds(items))

        val noteImpression = client.logImpressions(listOf("item-note-1"))
        assertEquals(
            NotesErrorCode.INVALID_PAYLOAD,
            (noteImpression as NotesOutcome.Failure).error.code
        )
        assertEquals(1, transport.calls.size)

        val mapImpression = client.logImpressions(NotesImpressionPolicy.eligibleIds(items))
        assertTrue(mapImpression is NotesOutcome.Success)
        assertEquals(2, transport.calls.size)
        assertEquals(NotesApi.Operations.LOG_IMPRESSION, transport.calls[1].friendlyName)
    }

    @Test
    fun successfulResponseContentKeywordsAreNeverErrorMapped() {
        val successBody = """
            {"data":{"xdt_create_inbox_tray_item":{"success":true,
              "note_dict":{"note_id":"item-1","text":"checkpoint rate_limit login_required","author_id":"1001"}}}}
        """.trimIndent()
        assertNull(NotesErrorMapper.mapHttpOrBody(200, successBody))
        assertEquals(
            NotesErrorCode.CHECKPOINT_REQUIRED,
            NotesErrorMapper.mapHttpOrBody(200, """{"message":"challenge_required"}""")?.code
        )
        assertFalse(NotesErrorMapper.networkError().retryable)
    }

    @Test
    fun ownScopeRejectsTargetFieldsAndReportsOwnSource() = runBlocking {
        val profile = trayBody(
            """
            {
              "inbox_tray_item_type": "note",
              "inbox_tray_item_id": "item-own-1",
              "note_dict": {"note_id": "item-own-1", "text": "synthetic", "author_id": "1001"},
              "is_sparse_item": false
            }
            """.trimIndent()
        )
        val transport = FakeTransport(mutableListOf(reply(200, profile)))
        val handler = NotesActionHandler(NotesClient(transport, selfUserIdProvider = { "1001" }))
        val own = handler.handle(
            NotesActionRequest("notes.parse", Json.parseToJsonElement("""{"scope":"own"}""").jsonObject)
        )
        assertTrue(own.ok)
        val note = own.fields["notes"] as JsonArray
        assertEquals("own", (note.single() as JsonObject)["source"]?.let { (it as JsonPrimitive).content })
        assertEquals(1, transport.calls.size)

        val withTarget = handler.handle(
            NotesActionRequest(
                "notes.parse",
                Json.parseToJsonElement("""{"scope":"own","target_user_id":"1002"}""").jsonObject
            )
        )
        assertFalse(withTarget.ok)
        assertEquals(NotesErrorCode.INVALID_PAYLOAD, withTarget.error?.code)
        assertEquals(1, transport.calls.size)
    }

    @Test
    fun expiredCachedOwnNoteIdIsIgnored() {
        val client = NotesClient(FakeTransport(mutableListOf()), selfUserIdProvider = { "1001" })
        client.rememberOwnNoteId("item-expired", 1_000_000_000L)
        assertNull(client.cachedOwnNoteId())
        val futureSeconds = System.currentTimeMillis() / 1000L + 3600L
        client.rememberOwnNoteId("item-live", futureSeconds)
        assertEquals("item-live", client.cachedOwnNoteId())
    }

    // ---------------------------------------------------------------------
    // Helpers / synthetic fixtures (no capture values)
    // ---------------------------------------------------------------------

    private fun reply(code: Int, body: String): () -> NotesGraphQlHttpResult =
        { NotesGraphQlHttpResult(code, body) }

    private fun fail(): () -> NotesGraphQlHttpResult =
        { throw IllegalStateException("synthetic network failure") }

    private fun assertThrows(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected IllegalArgumentException", threw)
    }

    private fun createSuccessBody(
        itemId: String,
        text: String,
        style: Int = 0,
        success: Boolean = true,
        audience: Int = 0
    ): String = """
        {
          "data": {
            "xdt_create_inbox_tray_item": {
              "inbox_tray_item": {
                "inbox_tray_item_type": "note",
                "inbox_tray_item_id": "$itemId",
                "note_dict": {
                  "note_id": "$itemId",
                  "text": "$text",
                  "note_style": $style,
                  "audience": $audience,
                  "author_id": "1001",
                  "created_at": 1999913600,
                  "expires_at": 2000000000,
                  "reaction_info": {"reactions": [], "paging_info": {"max_id": null, "more_available": false}},
                  "note_response_info": {"music_note_response_info": null}
                },
                "is_sparse_item": false
              },
              "inbox_tray_metadata": null,
              "success": $success,
              "exception_message": null,
              "exception_cause": null
            }
          }
        }
    """.trimIndent()

    private fun createErrorBody(success: Boolean, message: String): String = """
        {
          "data": {
            "xdt_create_inbox_tray_item": {
              "inbox_tray_item": null,
              "inbox_tray_metadata": null,
              "success": $success,
              "exception_message": "$message",
              "exception_cause": "SYNTHETIC"
            }
          }
        }
    """.trimIndent()

    private fun trayBody(vararg itemJson: String): String = """
        {
          "data": {
            "xdt_get_inbox_tray_items": {
              "inbox_tray_items": [${itemJson.joinToString(",")}],
              "inbox_tray_metadata": null
            }
          }
        }
    """.trimIndent()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toBoolean()
}

private data class RecordedCall(
    val friendlyName: String,
    val rootField: String,
    val docId: String,
    val variablesJson: String,
    val clientEndpoint: String?
)

private class FakeTransport(
    private val replies: MutableList<() -> NotesGraphQlHttpResult>
) : NotesGraphQlTransport {
    val calls = mutableListOf<RecordedCall>()

    override suspend fun post(
        friendlyName: String,
        rootField: String,
        docId: String,
        variablesJson: String,
        clientEndpoint: String?
    ): NotesGraphQlHttpResult {
        calls.add(
            RecordedCall(
                friendlyName = friendlyName,
                rootField = rootField,
                docId = docId,
                variablesJson = variablesJson,
                clientEndpoint = clientEndpoint
            )
        )
        if (replies.isEmpty()) throw IllegalStateException("synthetic transport has no reply")
        return replies.removeAt(0).invoke()
    }
}
