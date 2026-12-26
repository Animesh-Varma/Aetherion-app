"""Aetherion plugin: share a detailed Note on your account.

Fields declare text, music (search + suggestions), location search, GIF picker,
style/color swatches, audience and comments. The plugin maps each picker value
to the Notes create payload accepted by the host.
"""
from typing import Any, Callable, Dict, Optional

from aetherion.plugins import PluginLogger
from aetherion.ui import (
    BoolField,
    DropdownField,
    GifPickerField,
    LocationPickerField,
    MusicPickerField,
    StringField,
    StylePickerField,
    UIBuilder,
)

PLUGIN_ID = "set_note"
PLUGIN_TITLE = "Set Note"
PLUGIN_DESCRIPTION = "Share a note with text, music, location, GIF, color and audience options."
PLUGIN_VERSION = "1.0.0"
PLUGIN_AUTHOR = "Animesh Varma"
PLUGIN_ACTION_LABEL = "Share note"
PLUGIN_PERMISSIONS = {
    "actions": ["notes.create"],
    "network_domains": [],
    "storage": True,
    "secrets": [],
    "background_work": False,
}
PLUGIN_CONFIRM_RUN = True
PLUGIN_CONFIRM_TITLE = "Share this note?"
PLUGIN_CONFIRM_MESSAGE = "This replaces your current note on the account."

STYLE_OPTIONS = [
    {
        "id": "default",
        "label": "Default",
        "background_hex": "",
        "text_hex": "",
    },
    {
        "id": "mint",
        "label": "Mint",
        "background_hex": "#81fa8d",
        "text_hex": "#132020",
    },
    {
        "id": "sky",
        "label": "Sky",
        "background_hex": "#9fe8ee",
        "text_hex": "#132020",
    },
    {
        "id": "blush",
        "label": "Blush",
        "background_hex": "#ffd3ee",
        "text_hex": "#132020",
    },
    {
        "id": "disco",
        "label": "Disco",
        "background_hex": "#ff3fd5",
        "text_hex": "#132020",
    },
]

# Captured v460 style/theme protocol presets: (background hex, activation_type).
STYLE_PROTOCOL = {
    "mint": ("#81fa8d", "eoy_2026_battery"),
    "sky": ("#9fe8ee", "eoy_2026_poop"),
    "blush": ("#ffd3ee", "eoy_2026_zzz"),
    "disco": ("#ff3fd5", "eoy_2026_disco_ball"),
}
STYLE_TEXT_HEX = "#132020"

VISIBILITIES = {
    "friends": "FRIENDS",
    "all": "FRIENDS",
    "close friends": "CLOSE_FRIENDS",
    "close_friends": "CLOSE_FRIENDS",
    "closefriends": "CLOSE_FRIENDS",
}
STRING_MUSIC_FIELDS = (
    "audio_asset_id",
    "audio_cluster_id",
    "browse_session_id",
    "alacorn_session_id",
)
INT_MUSIC_FIELDS = (
    "start_time",
    "duration",
    "audio_apply_source",
)


def build_ui() -> UIBuilder:
    """Return the UI schema rendered by the Plugins settings page."""
    return UIBuilder(
        title=PLUGIN_TITLE,
        description=PLUGIN_DESCRIPTION,
        settings={
            "text": StringField(
                label="Note",
                default="",
                description="Write something short for your friends. Leave empty when sharing music, location or a GIF.",
            ),
            "music": MusicPickerField(
                label="Music",
                description="Search for a song or pick a suggestion.",
            ),
            "location": LocationPickerField(
                label="Location",
                description="Search for a place to tag in your note.",
            ),
            "gif": GifPickerField(
                label="GIF",
                description="Search for a GIF or sticker.",
            ),
            "style": StylePickerField(
                label="Style",
                options=STYLE_OPTIONS,
                default="default",
                description="Color style for text and GIF notes.",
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


def _music_payload(options: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    raw = options.get("music")
    if raw is None:
        return None
    if not isinstance(raw, dict):
        raise ValueError("Pick a song again.")
    music: Dict[str, Any] = {}
    for key in STRING_MUSIC_FIELDS:
        value = raw.get(key)
        if not isinstance(value, str) or not value.strip():
            raise ValueError("Pick a song again.")
        music[key] = value.strip()
    for key in INT_MUSIC_FIELDS:
        value = raw.get(key)
        if isinstance(value, bool) or not isinstance(value, int):
            raise ValueError("Pick a song again.")
        music[key] = value
    lyrics = raw.get("selected_lyrics")
    if isinstance(lyrics, str) and lyrics:
        music["selected_lyrics"] = lyrics
    return music


def _location_payload(options: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    raw = options.get("location")
    if raw is None:
        return None
    if not isinstance(raw, dict):
        raise ValueError("Pick a place again.")
    location_id = raw.get("location_id")
    if not isinstance(location_id, str) or not location_id.strip():
        raise ValueError("Pick a place again.")
    latitude = raw.get("latitude")
    longitude = raw.get("longitude")
    if (
        isinstance(latitude, bool)
        or isinstance(longitude, bool)
        or not isinstance(latitude, (int, float))
        or not isinstance(longitude, (int, float))
    ):
        raise ValueError("Pick a place again.")
    location_id_type = raw.get("location_id_type")
    if not isinstance(location_id_type, str) or not location_id_type.strip():
        location_id_type = "META_PLACE_ID"
    return {
        "location_id": location_id.strip(),
        "location_id_type": location_id_type.strip(),
        "latitude": float(latitude),
        "longitude": float(longitude),
    }


def _gif_payload(options: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    raw = options.get("gif")
    if raw is None:
        return None
    if not isinstance(raw, dict):
        raise ValueError("Pick a GIF again.")
    gif_media_id = raw.get("gif_media_id")
    if not isinstance(gif_media_id, str) or not gif_media_id.strip():
        raise ValueError("Pick a GIF again.")
    payload: Dict[str, Any] = {"gif_media_id": gif_media_id.strip()}
    is_sticker = raw.get("is_sticker")
    if isinstance(is_sticker, bool):
        payload["is_sticker"] = is_sticker
    return payload


def _style_payload(options: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    style_id = str(options.get("style") or "default").strip().lower()
    if style_id in ("", "default"):
        return None
    if style_id not in STYLE_PROTOCOL:
        raise ValueError("Pick a valid style.")
    background_hex, activation_type = STYLE_PROTOCOL[style_id]
    return {
        "text_color_hex": STYLE_TEXT_HEX,
        "secondary_text_color_hex": STYLE_TEXT_HEX,
        "background_color_hex": background_hex,
        "activation_type": activation_type,
    }


def _visibility(options: Dict[str, Any]) -> str:
    raw = str(options.get("visibility") or "Friends").strip()
    normalized = VISIBILITIES.get(raw.lower())
    if normalized is None:
        raise ValueError("Share with must be Friends or Close friends.")
    return normalized


def run(
    sdk: Any,
    options: Dict[str, Any],
    log: Optional[Callable[[str], None]] = None,
) -> Dict[str, Any]:
    """Share a note through the host Notes module."""
    options = options or {}
    logger = PluginLogger(sdk, log)
    try:
        text = "" if options.get("text") is None else str(options.get("text")).strip()
        music = _music_payload(options)
        location = _location_payload(options)
        gif = _gif_payload(options)
        style = _style_payload(options)
        visibility = _visibility(options)
        comments_enabled = bool(options.get("comments_enabled", True))

        attachments = [value for value in (music, location, gif) if value is not None]
        if len(attachments) > 1:
            raise ValueError("Choose one of music, location, or GIF.")
        if style is not None and (music is not None or location is not None):
            raise ValueError("Styles work with text or GIF notes.")
        if not text and not attachments:
            raise ValueError("Write a note or add music, a location, or a GIF.")
        if gif is not None and style is not None:
            color: Any = style
        elif gif is not None:
            color = "gif"
        elif music is not None:
            color = "music"
        elif location is not None:
            color = "location"
        elif style is not None:
            color = style
        else:
            color = "default"

        logger("Sharing your note…")
        response = sdk.notes.create(
            text=text,
            color=color,
            music=music,
            visibility=visibility,
            gif=gif,
            location=location,
            comments_enabled=comments_enabled,
        )
        status = response.get("status") if isinstance(response, dict) else None
        if status != "SUCCESS":
            error = None
            if isinstance(response, dict):
                error = response.get("error_message")
            error = str(error or "Could not share your note.")
            logger("Could not share your note.")
            return {
                "ok": False,
                "action": "notes.create",
                "status": status,
                "error": error,
            }
        logger("Note shared.")
        return {
            "ok": True,
            "action": "notes.create",
            "status": status,
            "response": response,
            "visibility": visibility,
            "color": "custom" if isinstance(color, dict) else color,
            "has_music": music is not None,
            "has_location": location is not None,
            "has_gif": gif is not None,
            "has_style": style is not None,
            "message": "Note shared.",
        }
    except Exception as exc:
        message = str(exc) or exc.__class__.__name__
        logger("Could not share your note.")
        return {"ok": False, "action": "notes.create", "error": message}
