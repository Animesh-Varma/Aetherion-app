"""Aetherion plugin: share your current or latest track as an Instagram Note.

When the device exposes a playing media session, Euterpe uses that live now-playing track
without network polling. Otherwise it falls back to the public community Last.fm RSS feed
(lfm.xiffy.nl), which lists the latest scrobbled track, using only a Last.fm username; no
Last.fm API key or Pro subscription is needed. Official Last.fm API reads now require Pro.
"""
import hashlib
import json
import re
import time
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
PLUGIN_DESCRIPTION = "Show your current or latest track as an Instagram Note, with themes, normal colors and text + GIF idle fallbacks."
PLUGIN_VERSION = "0.0.1"
PLUGIN_AUTHOR = "Animesh Varma"
PLUGIN_ACTION_LABEL = "Update note"
PLUGIN_PERMISSIONS = {
    "actions": ["media.read", "notes.read", "notes.create"],
    "network_domains": ["lfm.xiffy.nl"],
    "storage": True,
    "secrets": [],
    "background_work": True,
}
PLUGIN_CONFIRM_RUN = True
PLUGIN_CONFIRM_TITLE = "Update your note?"
PLUGIN_CONFIRM_MESSAGE = "This replaces your current note with your current track or idle note."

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
COLOR_OPTIONS = [
    {"id": "default", "label": "Default", "background_hex": "", "text_hex": ""},
    {"id": "white", "label": "White", "background_hex": "#FFFFFF", "text_hex": "#111111"},
    {"id": "black", "label": "Black", "background_hex": "#121212", "text_hex": "#FFFFFF"},
    {"id": "gray", "label": "Gray", "background_hex": "#3A3A3C", "text_hex": "#FFFFFF"},
    {"id": "red", "label": "Red", "background_hex": "#FF3B30", "text_hex": "#FFFFFF"},
    {"id": "orange", "label": "Orange", "background_hex": "#FF9500", "text_hex": "#111111"},
    {"id": "yellow", "label": "Yellow", "background_hex": "#FFCC00", "text_hex": "#111111"},
    {"id": "green", "label": "Green", "background_hex": "#34C759", "text_hex": "#111111"},
    {"id": "teal", "label": "Teal", "background_hex": "#30B0C7", "text_hex": "#111111"},
    {"id": "blue", "label": "Blue", "background_hex": "#0A84FF", "text_hex": "#FFFFFF"},
    {"id": "purple", "label": "Purple", "background_hex": "#AF52DE", "text_hex": "#FFFFFF"},
    {"id": "pink", "label": "Pink", "background_hex": "#FF2D55", "text_hex": "#FFFFFF"},
]
COLOR_PROTOCOL = {
    item["id"]: (item["background_hex"], item["text_hex"])
    for item in COLOR_OPTIONS
    if item["id"] != "default"
}
STYLE_OPTIONS.extend(item for item in COLOR_OPTIONS if item["id"] != "default")

IDLE_MODES = [
    "Text",
    "GIF",
    "Text + GIF",
    "Text + theme",
    "GIF + theme",
    "Text + GIF + theme",
]
USERNAME_PATTERN = re.compile(r"^[A-Za-z0-9_.-]{1,64}$")
_AUTO_REFRESH_SECONDS = 6 * 60 * 60
_LAST_AUTO_SIGNATURE: Optional[str] = None
_LAST_AUTO_AT: float = 0.0
_LAST_LOCAL_TRACK: Optional[tuple] = None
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
                description="Required only if the optional Last.fm recent-scrobbles fallback is enabled; " +
                "reads the public RSS feed at lfm.xiffy.nl (no API key).",
                persistent=True,
            ),
            "playing_text": StringField(
                label="Note text when a track is found",
                default="Listening to {title} — {artist}",
                description="Placeholders: {title}, {artist}, {album}. Uses your current device track, " +
                "or the latest scrobbled Last.fm track when the device is not playing.",
                persistent=True,
            ),
            "lastfm_fallback": BoolField(
                label="Use Last.fm recent-scrobbles fallback",
                default=False,
                description="Off by default. When enabled and the device has no live now-playing access, reads the public community feed at lfm.xiffy.nl (username only). The feed lists the latest scrobbled track, not live now-playing.",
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
                description="Pick an animated theme or a normal color. Colors also work with music and GIF notes.",
                persistent=True,
            ),
            "idle_mode": DropdownField(
                label="When no track is found",
                options=IDLE_MODES,
                default="Text",
                description="Fallback when the Last.fm feed returns no tracks. Text + GIF sends both together; theme modes apply your theme/color.",
                persistent=True,
            ),
            "idle_text": StringField(
                label="Idle text",
                default="Not listening right now",
                description="Used by Text, Text + GIF, Text + theme and Text + GIF + theme idle modes.",
                persistent=True,
            ),
            "idle_gif": GifPickerField(
                label="Idle GIF",
                description="Used by GIF, Text + GIF, GIF + theme and Text + GIF + theme idle modes when no track is found. " +
                "Your idle GIF choice is stored as a non-sensitive config value for automatic idle notes; " +
                "per-note pickers in Set Note remain ephemeral.",
                persistent=True,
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
    if style_id in STYLE_PROTOCOL:
        background_hex, activation = STYLE_PROTOCOL[style_id]
        text_hex = STYLE_TEXT_HEX
    elif style_id in COLOR_PROTOCOL:
        background_hex, text_hex = COLOR_PROTOCOL[style_id]
        activation = "user_led_customization"
    else:
        raise ValueError("Pick a valid theme or normal color.")
    return {
        "text_color_hex": text_hex,
        "secondary_text_color_hex": text_hex,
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


def _normalize_track_part(raw: Any) -> str:
    return " ".join(str(raw or "").lower().replace("’", "'").split())


def run(
    sdk: Any,
    options: Dict[str, Any],
    log: Optional[Callable[[str], None]] = None,
) -> Dict[str, Any]:
    options = options or {}
    logger = PluginLogger(sdk, log)
    try:
        username = str(options.get("username") or "").strip()
        style = _style_payload(options)
        visibility = _visibility(options)
        comments_enabled = bool(options.get("comments_enabled", True))
        auto_sync = bool(options.get("_auto_sync", False))
        idle_check = bool(options.get("_idle_check", False))
        # The UI schema default is False (latest scrobbled track is not live now-playing).
        # Missing option keeps legacy fallback behavior for older callers/tests.
        allow_lastfm_fallback = bool(options.get("lastfm_fallback", True))

        source = "lastfm"
        track: Optional[Dict[str, Any]] = None
        media_status_known = False
        media_response = None
        try:
            media_response = sdk.media.now_playing()
        except Exception:
            media_response = None
        if isinstance(media_response, dict) and media_response.get("status") == "SUCCESS":
            media_data = media_response.get("data") if isinstance(media_response.get("data"), dict) else {}
            raw_track = media_data.get("track") if isinstance(media_data.get("track"), dict) else None
            if media_data.get("playing") and raw_track is not None:
                title = str(raw_track.get("title") or "").strip()
                artist = str(raw_track.get("artist") or "").strip()
                album = str(raw_track.get("album") or "").strip()
                if title:
                    track = {
                        "title": title,
                        "artist": artist,
                        "album": album,
                        "now_playing": True,
                        "source": "device",
                    }
                    source = "device"
                    media_status_known = True
            elif media_data.get("media_access") is True:
                # Notification access works and the host confirms nothing is playing:
                # switch to the idle note rather than showing a stale Last.fm scrobble.
                media_status_known = True
        if track is None and not idle_check and not media_status_known and allow_lastfm_fallback:
            if not username:
                raise ValueError("Add your Last.fm username first.")
            if not auto_sync:
                logger("Checking Last.fm…")
            net_response = sdk.net.get_text(_lastfm_feed_url(username))
            if not isinstance(net_response, dict) or net_response.get("status") != "SUCCESS":
                error = None
                if isinstance(net_response, dict):
                    error = net_response.get("error_message")
                raise ValueError(str(error or "Could not reach Last.fm."))
            data = net_response.get("data") if isinstance(net_response.get("data"), dict) else {}
            track = _extract_track(data.get("text"))
            if track is not None:
                track["source"] = "lastfm"

        music: Optional[Dict[str, Any]] = None
        gif: Optional[Dict[str, Any]] = None
        attach_music = bool(options.get("attach_music", True))
        if track is not None:
            template = str(options.get("playing_text") or "Listening to {title} — {artist}")
            text = _format_text(template, track)
            if not text:
                raise ValueError("Add text for when a track is found.")
            color_intent: Any = style if style is not None else (
                "music" if attach_music else "default"
            )
        else:
            mode = str(options.get("idle_mode") or "Text").strip()
            if mode not in IDLE_MODES:
                raise ValueError("Pick a valid idle mode.")
            text = str(options.get("idle_text") or "").strip()
            text_required = mode in ("Text", "Text + GIF", "Text + theme", "Text + GIF + theme")
            use_gif = mode in ("GIF", "Text + GIF", "GIF + theme", "Text + GIF + theme")
            if text_required and not text:
                raise ValueError("Add idle text or change the idle mode.")
            if use_gif:
                gif = _clean_gif(options.get("idle_gif"))
                if gif is None:
                    if auto_sync:
                        # An automatic run without a persisted idle GIF falls back to a text
                        # idle note instead of failing.
                        gif = None
                        if not text:
                            text = "Not listening right now"
                    else:
                        raise ValueError("Pick an idle GIF or change the idle mode.")
            if not text and gif is None:
                raise ValueError("Add idle text or pick an idle GIF.")
            color_intent = style if style is not None else ("gif" if gif is not None else "default")

        global _LAST_LOCAL_TRACK
        if source == "device" and track is not None:
            _LAST_LOCAL_TRACK = (
                _normalize_track_part(track.get("title", "")),
                _normalize_track_part(track.get("artist", "")),
            )
        elif (
            auto_sync
            and source == "lastfm"
            and track is not None
            and _LAST_LOCAL_TRACK is not None
        ):
            fallback_key = (
                _normalize_track_part(track.get("title", "")),
                _normalize_track_part(track.get("artist", "")),
            )
            if fallback_key == _LAST_LOCAL_TRACK:
                # The public feed still shows the last track that was played locally; keep the idle note.
                return {
                    "ok": True,
                    "action": "notes.create",
                    "status": "SUCCESS",
                    "message": "Ignoring previously played local track.",
                    "skipped": True,
                    "has_music": False,
                    "has_gif": False,
                    "playing": True,
                }
            # A different fallback track was accepted, so the stale local track is no longer recent.
            _LAST_LOCAL_TRACK = None

        signature_payload = {
            "username": username,
            "source": source,
            "track": track,
            "text": text,
            "style_or_color": style,
            "attach_music": attach_music if track is not None else False,
            "gif": gif,
            "visibility": visibility,
            "comments_enabled": comments_enabled,
            "lastfm_fallback": allow_lastfm_fallback,
        }
        signature = hashlib.sha256(
            json.dumps(signature_payload, sort_keys=True, default=str).encode("utf-8")
        ).hexdigest()
        global _LAST_AUTO_SIGNATURE, _LAST_AUTO_AT
        if (
            auto_sync
            and signature == _LAST_AUTO_SIGNATURE
            and (time.time() - _LAST_AUTO_AT) < _AUTO_REFRESH_SECONDS
        ):
            return {
                "ok": True,
                "action": "notes.create",
                "status": "SUCCESS",
                "message": "Note already up to date.",
                "skipped": True,
                "has_music": False,
                "has_gif": gif is not None,
                "playing": track is not None,
            }

        if track is not None and attach_music:
            logger("Looking for the song on Instagram…")
            music_response = sdk.notes.find_music(
                title=track["title"],
                artist=track["artist"] or None,
                album=track.get("album") or None,
            )
            if isinstance(music_response, dict) and music_response.get("status") == "SUCCESS":
                data = music_response.get("data") if isinstance(music_response.get("data"), dict) else {}
                music = _clean_music(data.get("music"))
            else:
                logger("Could not find an exact music match; using text.")

        color: Any
        if track is not None:
            color = style if style is not None else ("music" if music is not None else "default")
        else:
            color = color_intent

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
        if auto_sync:
            _LAST_AUTO_SIGNATURE = signature
            _LAST_AUTO_AT = time.time()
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
