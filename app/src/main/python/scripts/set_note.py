"""Aetherion app script: share a Note on your account.

The app renders the script's fields: a note text box, a native music picker
and a sharing audience dropdown. Text, a song, or both can be shared; the
host validates the final Notes create payload.
"""
from typing import Any, Callable, Dict, Optional

from aetherion.scripts import ScriptLogger
from aetherion.ui import (
    DropdownField,
    MusicPickerField,
    StringField,
    UIBuilder,
)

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
    """Return the UI schema rendered by the Scripts tab."""
    return UIBuilder(
        title="Set note",
        description="Share a note on your account. Add text, a song, or both.",
        settings={
            "text": StringField(
                label="Note",
                default="",
                description="Write something short for your friends.",
            ),
            "music": MusicPickerField(
                label="Music",
                description="Pick a song to play with your note.",
            ),
            "visibility": DropdownField(
                label="Share with",
                options=["Friends", "Close friends"],
                default="Friends",
                description="Who can see your note.",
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
    logger = ScriptLogger(sdk, log)
    try:
        text = "" if options.get("text") is None else str(options.get("text")).strip()
        music = _music_payload(options)
        visibility = _visibility(options)
        if not text and music is None:
            raise ValueError("Write a note or pick a song first.")
        color = "music" if music is not None else "default"
        logger("Sharing your note…")
        response = sdk.notes.create(
            text=text,
            color=color,
            music=music,
            visibility=visibility,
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
            "color": color,
            "has_music": music is not None,
            "message": "Note shared.",
        }
    except Exception as exc:
        message = str(exc) or exc.__class__.__name__
        logger("Could not share your note.")
        return {"ok": False, "action": "notes.create", "error": message}
