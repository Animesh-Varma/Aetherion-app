package dev.animeshvarma.aetherion.notes

import dev.animeshvarma.aetherion.util.Constants
import java.util.Locale

/**
 * Captured v460 Notes GraphQL protocol constants and request envelope helpers.
 *
 * All values here are public protocol constants/doc ids or enum values extracted
 * programmatically from raw captures; no captured user content or IDs are included.
 */
object NotesApi {

    object Operations {
        const val CREATE_ITEM = "CreateInboxTrayItemRequest"
        const val DELETE_ITEM = "DeleteInboxTrayItemRequest"
        const val INBOX_TRAY = "InboxTrayRequest"
        const val INBOX_TRAY_FOR_USER = "InboxTrayRequestForUserQuery"
        const val LOG_IMPRESSION = "LogInboxTrayItemImpression"
        const val NOTE_CTAS = "GetNoteCtasRequest"
        const val LISTENING_NOW = "GetListeningNowResponseInfoRequest"
        const val SPOTIFY_ACCOUNT_LINKING = "SpotifyAccountLinkingRequest"
        const val AUDIO_SEARCH_FILTERS = "IGAudioSearchFiltersQuery"
        const val MADRID_VIEWER_FIELDS = "MadridViewerFieldsRefreshQuery"
        const val EMOJI_KEYWORDS = "EmojiKeywordsQuery"
        const val PLACE_SEARCH = "IGPlaceSearchQuery"
    }

    object DocIds {
        const val CREATE_ITEM = "35104002910578833053984833799"
        const val DELETE_ITEM = "14646146326205214391891070715"
        const val INBOX_TRAY = "26838444196340974419452988563"
        const val INBOX_TRAY_FOR_USER = "2035639072881785556751547212"
        const val LOG_IMPRESSION = "384097224916165206644018325363"
        const val NOTE_CTAS = "13332576508418486034718843293"
        const val LISTENING_NOW = "39649646912348311938553576526"
        const val SPOTIFY_ACCOUNT_LINKING = "31213530315320222448207065858"
        const val AUDIO_SEARCH_FILTERS = "37948914710780592350691208043"
        const val MADRID_VIEWER_FIELDS = "662272945530462809659172965"
        const val EMOJI_KEYWORDS = "66453589210693334573799660089"
        const val PLACE_SEARCH = "182496963816957186458261742509"

        // Optional v453 fallbacks kept for lenient clients.
        const val V453_INBOX_TRAY = "268384441910395482343607855827"
        const val V453_INBOX_TRAY_FOR_USER = "2035639072379070644555581930"
    }

    object RootFields {
        const val CREATE_ITEM = "xdt_create_inbox_tray_item"
        const val DELETE_ITEM = "xdt_delete_inbox_tray_item"
        const val INBOX_TRAY = "xdt_get_inbox_tray_items"
        const val INBOX_TRAY_FOR_USER = "xdt_get_inbox_tray_items"
        const val LOG_IMPRESSION = "xdt_log_inbox_tray_item_impression"
        const val NOTE_CTAS = "xdt_fetch_user_ctas_notes"
        const val LISTENING_NOW = "xdt_get_listening_now_info"
        const val SPOTIFY_ACCOUNT_LINKING = "fetch__XDTUserDict"
        const val AUDIO_SEARCH_FILTERS = "ig_audio_search_filters"
        const val MADRID_VIEWER_FIELDS = "viewer"
        const val EMOJI_KEYWORDS = "text_app_emoji_keywords"
        const val PLACE_SEARCH = "ig_place_search"
    }

    /** Per-screen x-ig-client-endpoint literals observed in v460 Notes captures. */
    object ClientEndpoints {
        const val NOTES_CREATION_SHEET = "IgNotesCreationFragment:notes_creation_sheet"
        const val NOTES_VIEWER = "NotesImmersiveViewerFragment:notes_immersive_viewer"
        const val SELF_NOTE_BOTTOM_SHEET = "SelfNoteBottomSheetFragment:note_self_note_bottom_sheet"
        const val DIRECT_INBOX = "DirectInboxFragment:direct_inbox"
        const val DIRECT_PENDING_INBOX = "DirectPendingInboxFragment:pending_inbox"
        const val MAIN_FEED = "MainFeedFragment:feed_timeline"
        const val PROFILE_SELF = "ProfileMediaTabFragment:self_profile"
        const val SELF_PROFILE = "SelfFragment:self_profile"
        const val SEARCH_TYPEAHEAD = "SingleSearchTypeaheadTabFragment:search_typeahead"
        const val MUSIC_BROWSER = "MusicBrowserHomeFragment:music_browser_home_fragment"
        const val AUDIENCE_PICKER = "AudiencePickerFragment:notes_audience_picker_sheet"
        const val PLACE_PICKER = "NearbyVenuesFragment:location_picker"
    }

    object Form {
        const val METHOD = "post"
        const val FORMAT = "json"
        const val SERVER_TIMESTAMPS = "true"
        const val LOCALE = "user"
        const val GRAPHQL_CLIENT_LIBRARY = Constants.GRAPHQL_CLIENT_LIBRARY
        const val PRIORITY = "u=3, i"

        fun fields(
            friendlyName: String,
            docId: String,
            variablesJson: String
        ): LinkedHashMap<String, String> = linkedMapOf(
            "method" to METHOD,
            "format" to FORMAT,
            "server_timestamps" to SERVER_TIMESTAMPS,
            "locale" to LOCALE,
            "fb_api_req_friendly_name" to friendlyName,
            "client_doc_id" to docId,
            "variables" to variablesJson
        )

        fun headers(
            friendlyName: String,
            rootField: String,
            docId: String,
            clientEndpoint: String? = null
        ): LinkedHashMap<String, String> = linkedMapOf(
            "x-fb-friendly-name" to friendlyName,
            "x-root-field-name" to rootField,
            "x-client-doc-id" to docId,
            "x-graphql-client-library" to GRAPHQL_CLIENT_LIBRARY,
            "priority" to PRIORITY
        ).apply {
            if (!clientEndpoint.isNullOrBlank()) {
                put("x-ig-client-endpoint", clientEndpoint)
            }
        }
    }

    enum class InboxTrayItemType(val wireValue: String) {
        NOTE("note"),
        AMBIENT_DATA("ambient_data"),
        FRIEND_MAP("friend_map");

        companion object {
            fun fromWire(value: String?): InboxTrayItemType? =
                entries.firstOrNull { it.wireValue == value }
        }
    }

    enum class NoteAudience(val wireValue: Int) {
        FRIENDS(0),
        CLOSE_FRIENDS(1);

        companion object {
            fun fromWire(value: Int): NoteAudience? =
                entries.firstOrNull { it.wireValue == value }

            fun fromVisibility(value: String?): NoteAudience? {
                val normalized = value
                    ?.trim()
                    ?.uppercase(Locale.ROOT)
                    ?.replace(' ', '_')
                    ?.replace('-', '_')
                return when (normalized) {
                    null, "", "ALL", "FRIENDS", "DEFAULT" -> FRIENDS
                    "CLOSE_FRIENDS", "CLOSE_FRIEND", "CLOSEFRIENDS" -> CLOSE_FRIENDS
                    else -> null
                }
            }
        }
    }

    enum class NoteStyle(val wireValue: Int) {
        DEFAULT(0),
        MUSIC(1),
        LOCATION(5),
        GIF(11);

        companion object {
            fun fromWire(value: Int): NoteStyle? =
                entries.firstOrNull { it.wireValue == value }
        }
    }

    enum class NoteCreationSource(val wireValue: Int) {
        COMPOSER(1);

        companion object {
            fun fromWire(value: Int): NoteCreationSource? =
                entries.firstOrNull { it.wireValue == value }
        }
    }

    enum class AudioApplySource(val wireValue: Int) {
        MUSIC_PICKER(15);

        companion object {
            fun fromWire(value: Int): AudioApplySource? =
                entries.firstOrNull { it.wireValue == value }
        }
    }

    enum class NoteActivationType(val wireValue: String) {
        USER_LED_CUSTOMIZATION("user_led_customization"),
        EOY_2026_BATTERY("eoy_2026_battery"),
        EOY_2026_POOP("eoy_2026_poop"),
        EOY_2026_ZZZ("eoy_2026_zzz"),
        EOY_2026_DISCO_BALL("eoy_2026_disco_ball");

        companion object {
            fun fromWire(value: String?): NoteActivationType? =
                entries.firstOrNull { it.wireValue == value }
        }
    }

    enum class NoteLocationIdType(val wireValue: String) {
        META_PLACE_ID("META_PLACE_ID");

        companion object {
            fun fromWire(value: String?): NoteLocationIdType? =
                entries.firstOrNull { it.wireValue == value }
        }
    }

    enum class NoteCtaSurface(val wireValue: String) {
        ALL("ALL");

        companion object {
            fun fromWire(value: String?): NoteCtaSurface? =
                entries.firstOrNull { it.wireValue == value }
        }
    }
}
