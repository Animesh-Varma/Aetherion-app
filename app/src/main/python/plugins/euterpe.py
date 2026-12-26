"""Aetherion plugin: show what you're scrobbling on Last.fm as an Instagram Note."""
import urllib.parse
from typing import Any, Callable, Dict, Optional

from aetherion.plugins import PluginLogger
from aetherion.ui import (
    BoolField,
    DropdownField,
    GifPickerField,
    StringField,
    StylePickerField,
    UIBuilder,
)

PLUGIN_ID = "euterpe"
PLUGIN_TITLE = "Euterpe"
PLUGIN_DESCRIPTION = "Show what you're scrobbling on Last.fm as an Instagram Note, with idle text, GIF and theme fallbacks."
PLUGIN_VERSION = "1.0.0"
PLUGIN_AUTHOR = "Animesh Varma"
PLUGIN_ACTION_LABEL = "Update note"
PLUGIN_PERMISSIONS = {
    "actions": ["notes.read", "notes.create"],
    "network_domains": ["ws.audioscrobbler.com"],
    "storage": True,
    "secrets": ["api_key"],
    "background_work": False,
}
PLUGIN_CONFIRM_RUN = True
PLUGIN_CONFIRM_TITLE = "Update your note?"
PLUGIN_CONFIRM_MESSAGE = "This replaces your current note with your Last.fm activity."

STYLE_OPTIONS = [
    {"id": "default", "label": "Default", "background_hex": "", "text_hex": ""},
    {"id": "mint", "label": "Mint", "background_hex": "#81fa8d", "text_hex": "#132020"},
    {"id": "sky", "label": "Sky", "background_hex": "#9fe8ee", "text_hex": "#132020"},
    {"id": "blush", "label": "Blush", "background_hex": "#ffd3ee", "text_hex": "#132020"},
    {"id": "disco", "label": "Disco", "background_hex": "#ff3fd5", "text_hex": "#132020"},
]
STYLE_PROTOCOL = {
    "mint": ("#81fa8d", "eoy_2026_battery"),
    "sky": ("#9fe8ee", "eoy_2026_poop"),
    "blush": ("#ffd3ee", "eoy_2026_zzz"),
    "disco": ("#ff3fd5", "eoy_2026_disco_ball"),
}
STYLE_TEXT_HEX = "#132020"

IDLE_MODES = ["Text", "GIF", "Text + theme", "GIF + theme"]
VISIBILITIES = {
    "friends": "FRIENDS",
    "all": "FRIENDS",
    "close friends": "CLOSE_FRIENDS",
    "close_friends": "CLOSE_FRIENDS",
    "closefriends": "CLOSE_FRIENDS",
}
MUSIC_STRING_FIELDS = (
    "audio_asset_id",
    "audio_cluster_id",
    "browse_session_id",
    "alacorn_session_id",
)
MUSIC_INT_FIELDS = ("start_time", "duration", "audio_apply_source")


def build_ui() -> UIBuilder:
    return UIBuilder(
        title=PLUGIN_TITLE,
        description=PLUGIN_DESCRIPTION,
        settings={
            "api_key": StringField(
                label="Last.fm API key",
                default="",
                description="Create an API key at last.fm/api/account/create.",
                persistent=True,
            ),
            "username": StringField(
                label="Last.fm username",
                default="",
                description="Your Last.fm profile name.",
                persistent=True,
            ),
            "playing_text": StringField(
                label="Text when playing",
                default="Listening to {title} — {artist}",
                description="Placeholders: {title}, {artist}, {album}.",
                persistent=True,
            ),
            "attach_music": BoolField(
                label="Attach the song",
                default=True,
                description="Try to attach the matching song from Instagram music search.",
                persistent=True,
            ),
            "style": StylePickerField(
                label="Theme",
                options=STYLE_OPTIONS,
                default="default",
                description="Color style for text and idle notes.",
                persistent=True,
            ),
            "idle_mode": DropdownField(
                label="When nothing is playing",
                options=IDLE_MODES,
                default="Text",
                description="What to show when Last.fm has no now-playing track.",
                persistent=True,
            ),
            "idle_text": StringField(
                label="Idle text",
                default="Not listening right now",
                description="Text used for idle notes.",
                persistent=True,
            ),
            "idle_gif": GifPickerField(
                label="Idle GIF",
                description="Shown when the idle mode includes GIF.",
            ),
            "visibility": DropdownField(
                label="Share with",
                options=["Friends", "Close friends"],
                default="Friends",
                description="Who can see your note.",
                persistent=True,
            ),
            "comments_enabled": BoolField(
                label="Allow comments",
                default=True,
                description="Let people comment on your note.",
                persistent=True,
            ),
        },
    )


def _clean_music(raw: Any) -> Optional[Dict[str, Any]]:
    if not isinstance(raw, dict):
        return None
    cleaned: Dict[str, Any] = {}
    for key in MUSIC_STRING_FIELDS:
        value = raw.get(key)
        if not isinstance(value, str) or not value.strip():
            return None
        cleaned[key] = value.strip()
    for key in MUSIC_INT_FIELDS:
        value = raw.get(key)
        if isinstance(value, bool) or not isinstance(value, int):
            return None
        cleaned[key] = value
    lyrics = raw.get("selected_lyrics")
    if isinstance(lyrics, str) and lyrics:
        cleaned["selected_lyrics"] = lyrics
    return cleaned


def _clean_gif(raw: Any) -> Optional[Dict[str, Any]]:
    if not isinstance(raw, dict):
        return None
    gif_id = raw.get("gif_media_id")
    if not isinstance(gif_id, str) or not gif_id.strip():
        return None
    payload: Dict[str, Any] = {"gif_media_id": gif_id.strip()}
    if isinstance(raw.get("is_sticker"), bool):
        payload["is_sticker"] = raw["is_sticker"]
    return payload


def _style_payload(options: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    style_id = str(options.get("style") or "default").strip().lower()
    if style_id in ("", "default"):
        return None
    if style_id not in STYLE_PROTOCOL:
        raise ValueError("Pick a valid theme.")
    background_hex, activation = STYLE_PROTOCOL[style_id]
    return {
        "text_color_hex": STYLE_TEXT_HEX,
        "secondary_text_color_hex": STYLE_TEXT_HEX,
        "background_color_hex": background_hex,
        "activation_type": activation,
    }


def _visibility(options: Dict[str, Any]) -> str:
    raw = str(options.get("visibility") or "Friends").strip()
    normalized = VISIBILITIES.get(raw.lower())
    if normalized is None:
        raise ValueError("Share with must be Friends or Close friends.")
    return normalized


def _lastfm_url(api_key: str, username: str) -> str:
    query = urllib.parse.urlencode(
        {
            "method": "user.getrecenttracks",
            "user": username,
            "api_key": api_key,
            "format": "json",
            "limit": "1",
        }
    )
    return "https://ws.audioscrobbler.com/2.0/?" + query


def _extract_track(payload: Any) -> Optional[Dict[str, Any]]:
    if not isinstance(payload, dict):
        return None
    if payload.get("error"):
        raise ValueError("Last.fm rejected the request. Check the API key and username.")
    recent = payload.get("recenttracks")
    if not isinstance(recent, dict):
        return None
    tracks = recent.get("track")
    if isinstance(tracks, dict):
        tracks = [tracks]
    if not isinstance(tracks, list) or not tracks:
        return None
    track = tracks[0]
    if not isinstance(track, dict):
        return None
    artist_data = track.get("artist")
    artist = artist_data.get("#text") if isinstance(artist_data, dict) else artist_data
    album_data = track.get("album")
    album = album_data.get("#text") if isinstance(album_data, dict) else album_data
    attr = track.get("@attr") if isinstance(track.get("@attr"), dict) else {}
    title = track.get("name")
    if not isinstance(title, str) or not title.strip():
        return None
    if not isinstance(artist, str):
        artist = ""
    return {
        "title": title.strip(),
        "artist": artist.strip(),
        "album": album.strip() if isinstance(album, str) else "",
        "now_playing": str(attr.get("nowplaying", "")).lower() == "true",
    }


def _format_text(template: str, track: Dict[str, str]) -> str:
    text = template.replace("{title}", track["title"])
    text = text.replace("{artist}", track["artist"])
    text = text.replace("{album}", track.get("album", ""))
    return " ".join(text.split()).strip()


def run(
    sdk: Any,
    options: Dict[str, Any],
    log: Optional[Callable[[str], None]] = None,
) -> Dict[str, Any]:
    options = options or {}
    logger = PluginLogger(sdk, log)
    try:
        api_key = str(options.get("api_key") or "").strip()
        username = str(options.get("username") or "").strip()
        if not api_key:
            raise ValueError("Add your Last.fm API key first.")
        if not username:
            raise ValueError("Add your Last.fm username first.")
        style = _style_payload(options)
        visibility = _visibility(options)
        comments_enabled = bool(options.get("comments_enabled", True))

        logger("Checking Last.fm…")
        net_response = sdk.net.get_json(_lastfm_url(api_key, username))
        if not isinstance(net_response, dict) or net_response.get("status") != "SUCCESS":
            error = None
            if isinstance(net_response, dict):
                error = net_response.get("error_message")
            raise ValueError(str(error or "Could not reach Last.fm."))
        data = net_response.get("data") if isinstance(net_response.get("data"), dict) else {}
        track = _extract_track(data.get("json"))

        music: Optional[Dict[str, Any]] = None
        gif: Optional[Dict[str, Any]] = None
        if track is not None and track["now_playing"]:
            template = str(options.get("playing_text") or "Listening to {title} — {artist}")
            text = _format_text(template, track)
            if not text:
                raise ValueError("Add text for when a song is playing.")
            if bool(options.get("attach_music", True)):
                logger("Looking for the song on Instagram…")
                music_response = sdk.notes.find_music(
                    query="{} {}".format(track["title"], track["artist"]).strip()
                )
                if isinstance(music_response, dict) and music_response.get("status") == "SUCCESS":
                    data = music_response.get("data") if isinstance(music_response.get("data"), dict) else {}
                    music = _clean_music(data.get("music"))
            color: Any = "music" if music is not None else (style if style is not None else "default")
        else:
            mode = str(options.get("idle_mode") or "Text").strip()
            if mode not in IDLE_MODES:
                raise ValueError("Pick a valid idle mode.")
            text = str(options.get("idle_text") or "").strip()
            use_gif = mode in ("GIF", "GIF + theme")
            use_style = mode in ("Text + theme", "GIF + theme")
            if use_gif:
                gif = _clean_gif(options.get("idle_gif"))
                if gif is None:
                    raise ValueError("Pick an idle GIF or change the idle mode.")
            if not text and gif is None:
                raise ValueError("Add idle text or pick an idle GIF.")
            if gif is not None:
                color = style if (use_style and style is not None) else "gif"
            else:
                color = style if use_style and style is not None else "default"

        logger("Updating your note…")
        response = sdk.notes.create(
            text=text,
            color=color,
            music=music,
            gif=gif,
            visibility=visibility,
            comments_enabled=comments_enabled,
        )
        status = response.get("status") if isinstance(response, dict) else None
        if status != "SUCCESS":
            error = None
            if isinstance(response, dict):
                error = response.get("error_message")
            error = str(error or "Could not update your note.")
            logger("Could not update your note.")
            return {"ok": False, "action": "notes.create", "status": status, "error": error}
        logger("Note updated.")
        return {
            "ok": True,
            "action": "notes.create",
            "status": status,
            "response": response,
            "message": "Note updated.",
            "has_music": music is not None,
            "has_gif": gif is not None,
            "playing": bool(track is not None and track["now_playing"]),
        }
    except Exception as exc:
        message = str(exc) or exc.__class__.__name__
        logger("Could not update your note.")
        return {"ok": False, "action": "notes.create", "error": message}
