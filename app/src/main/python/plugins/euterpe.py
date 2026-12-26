"""Aetherion plugin: share your latest Last.fm track as an Instagram Note.

Uses the public community Last.fm RSS feed (lfm.xiffy.nl) with only a Last.fm username, so no
Last.fm API key or Pro subscription is needed. Official Last.fm API reads now require Pro.
"""
import re
import urllib.parse
import xml.etree.ElementTree as ET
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
PLUGIN_DESCRIPTION = "Show your latest Last.fm track as an Instagram Note, with idle text, GIF and theme fallbacks."
PLUGIN_VERSION = "1.1.0"
PLUGIN_AUTHOR = "Animesh Varma"
PLUGIN_ACTION_LABEL = "Update note"
PLUGIN_PERMISSIONS = {
    "actions": ["notes.read", "notes.create"],
    "network_domains": ["lfm.xiffy.nl"],
    "storage": True,
    "secrets": [],
    "background_work": True,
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
USERNAME_PATTERN = re.compile(r"^[A-Za-z0-9_.-]{1,64}$")
LASTFM_FEED_BASE = "https://lfm.xiffy.nl/"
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
            "username": StringField(
                label="Last.fm username",
                default="",
                description="Your public Last.fm profile name. Reads the public Last.fm RSS feed " +
                "at lfm.xiffy.nl; no API key is needed.",
                persistent=True,
            ),
            "playing_text": StringField(
                label="Note text when a track is found",
                default="Listening to {title} — {artist}",
                description="Placeholders: {title}, {artist}, {album}. Uses your latest Last.fm track.",
                persistent=True,
            ),
            "attach_music": BoolField(
                label="Attach matching song",
                default=True,
                description="Search Instagram music by title and artist and attach the closest match.",
                persistent=True,
            ),
            "style": StylePickerField(
                label="Theme",
                options=STYLE_OPTIONS,
                default="default",
                description="Color style for track and themed idle notes.",
                persistent=True,
            ),
            "idle_mode": DropdownField(
                label="When no track is found",
                options=IDLE_MODES,
                default="Text",
                description="Fallback when the Last.fm feed returns no tracks. Theme modes apply your theme.",
                persistent=True,
            ),
            "idle_text": StringField(
                label="Idle text",
                default="Not listening right now",
                description="Used by the Text and Text + theme idle modes.",
                persistent=True,
            ),
            "idle_gif": GifPickerField(
                label="Idle GIF",
                description="Only used by the GIF and GIF + theme idle modes when no track is found.",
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


def _lastfm_feed_url(username: str) -> str:
    if not USERNAME_PATTERN.match(username):
        raise ValueError("Enter a valid Last.fm username (letters, numbers, _, - or .).")
    return LASTFM_FEED_BASE + urllib.parse.quote(username, safe="")


def _local_name(tag: Any) -> str:
    text = str(tag)
    return text.rsplit("}", 1)[-1] if "}" in text else text


def _extract_track(xml_text: Any) -> Optional[Dict[str, Any]]:
    if not isinstance(xml_text, str) or not xml_text.strip():
        raise ValueError("Last.fm feed was empty. Check the username and try again.")
    try:
        root = ET.fromstring(xml_text)
    except Exception:
        raise ValueError("Last.fm feed was not readable. Try again later.")
    if _local_name(root.tag) == "error":
        raise ValueError("Last.fm feed rejected the request.")
    for item in root.iter():
        if _local_name(item.tag) != "item":
            continue
        fields: Dict[str, str] = {}
        for child in list(item):
            name = _local_name(child.tag)
            if name in ("title", "artist", "track", "album"):
                value = "".join(child.itertext()).strip()
                if value and name not in fields:
                    fields[name] = value
        title = fields.get("track", "").strip()
        artist = fields.get("artist", "").strip()
        if (not title or not artist) and fields.get("title"):
            parts = fields["title"].split(" - ", 1)
            if len(parts) == 2:
                artist = artist or parts[0].strip()
                title = title or parts[1].strip()
            else:
                title = title or fields["title"].strip()
        if not title:
            continue
        return {
            "title": title,
            "artist": artist,
            "album": fields.get("album", "").strip(),
            "now_playing": True,
        }
    return None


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
        username = str(options.get("username") or "").strip()
        if not username:
            raise ValueError("Add your Last.fm username first.")
        style = _style_payload(options)
        visibility = _visibility(options)
        comments_enabled = bool(options.get("comments_enabled", True))

        logger("Checking Last.fm…")
        net_response = sdk.net.get_text(_lastfm_feed_url(username))
        if not isinstance(net_response, dict) or net_response.get("status") != "SUCCESS":
            error = None
            if isinstance(net_response, dict):
                error = net_response.get("error_message")
            raise ValueError(str(error or "Could not reach Last.fm."))
        data = net_response.get("data") if isinstance(net_response.get("data"), dict) else {}
        track = _extract_track(data.get("text"))
        if track is not None and not track.get("artist"):
            raise ValueError("Last.fm feed returned a track without an artist.")

        music: Optional[Dict[str, Any]] = None
        gif: Optional[Dict[str, Any]] = None
        if track is not None:
            template = str(options.get("playing_text") or "Listening to {title} — {artist}")
            text = _format_text(template, track)
            if not text:
                raise ValueError("Add text for when a track is found.")
            if bool(options.get("attach_music", True)):
                logger("Looking for the song on Instagram…")
                music_response = sdk.notes.find_music(
                    title=track["title"],
                    artist=track["artist"],
                    album=track.get("album") or None,
                )
                if isinstance(music_response, dict) and music_response.get("status") == "SUCCESS":
                    data = music_response.get("data") if isinstance(music_response.get("data"), dict) else {}
                    music = _clean_music(data.get("music"))
                else:
                    logger("Could not find an exact music match; using text.")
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
            "playing": track is not None,
        }
    except Exception as exc:
        message = str(exc) or exc.__class__.__name__
        logger("Could not update your note.")
        return {"ok": False, "action": "notes.create", "error": message}
