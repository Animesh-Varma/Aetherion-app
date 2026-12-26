"""Example Aetherion app script: exercise the Notes module.

The Scripts tab loads this module, renders the schema from ``build_ui()``,
collects option values, and calls ``run(sdk, options, log)`` with an SDK
instance whose transport is provided by the host app.

All identifiers, texts, and media values below are synthetic placeholders;
supply real values in the UI at runtime.
"""
from typing import Any, Callable, Dict, Optional

from aetherion.scripts import ScriptLogger
from aetherion.ui import (
    BoolField,
    DropdownField,
    StringField,
    UIBuilder,
)

MODES = ["read_inbox_tray", "read_profile", "create", "delete"]
READ_SCOPES = ["profile", "inbox_tray", "own"]
VISIBILITIES = ["ALL", "FRIENDS", "CLOSE_FRIENDS"]
COLOR_MODES = ["default", "custom", "text", "music", "location", "gif"]
ACTIVATION_TYPES = [
    "none",
    "eoy_2026_battery",
    "eoy_2026_poop",
    "eoy_2026_zzz",
    "eoy_2026_disco_ball",
]


def build_ui() -> UIBuilder:
    """Return the UI schema rendered by the Scripts tab."""
    settings = {
        "mode": DropdownField(
            label="Mode",
            options=MODES,
            default="read_profile",
            description="Operation to run: read inbox tray, read a profile note, create, or delete.",
            persistent=True,
        ),
        "scope": DropdownField(
            label="Read scope",
            options=READ_SCOPES,
            default="profile",
            description="Scope for read_profile (profile, inbox_tray, or own). read_inbox_tray always uses inbox_tray.",
            persistent=True,
        ),
        "target_user_id": StringField(
            label="Target user id",
            default="",
            description="Optional numeric user id for read_profile (synthetic placeholder: empty).",
        ),
        "target_username": StringField(
            label="Target username",
            default="",
            description="Optional username without @ for read_profile (leave empty for self).",
        ),
        "text": StringField(
            label="Note text",
            default="",
            description="Note text for create; may be empty when music, gif, or location is attached.",
        ),
        "visibility": DropdownField(
            label="Visibility",
            options=VISIBILITIES,
            default="ALL",
            description="Audience for create.",
            persistent=True,
        ),
        "color": DropdownField(
            label="Color / note style",
            options=COLOR_MODES,
            default="default",
            description="default, custom (uses the hex/activation fields), text, music, location, or gif.",
            persistent=True,
        ),
        "text_color_hex": StringField(
            label="Text color hex",
            default="",
            description="Custom color text_color_hex, e.g. #112233 (used when color is custom).",
            persistent=True,
        ),
        "secondary_text_color_hex": StringField(
            label="Secondary text color hex",
            default="",
            description="Custom color secondary_text_color_hex (used when color is custom).",
            persistent=True,
        ),
        "background_color_hex": StringField(
            label="Background color hex",
            default="",
            description="Custom color background_color_hex (used when color is custom).",
            persistent=True,
        ),
        "activation_type": DropdownField(
            label="Activation type",
            options=ACTIVATION_TYPES,
            default="none",
            description="Custom color activation_type; none omits it.",
            persistent=True,
        ),
        "audio_asset_id": StringField(
            label="Audio asset id",
            default="",
            description="Music attachment audio_asset_id.",
        ),
        "audio_cluster_id": StringField(
            label="Audio cluster id",
            default="",
            description="Music attachment audio_cluster_id.",
        ),
        "start_time": StringField(
            label="Start time (ms)",
            default="",
            description="Music attachment start_time as an integer.",
        ),
        "duration": StringField(
            label="Duration (ms)",
            default="",
            description="Music attachment duration as an integer.",
        ),
        "audio_apply_source": StringField(
            label="Audio apply source",
            default="",
            description="Music attachment audio_apply_source as an integer.",
        ),
        "browse_session_id": StringField(
            label="Browse session id",
            default="",
            description="Music attachment browse_session_id from the host composer flow.",
        ),
        "alacorn_session_id": StringField(
            label="Alacorn session id",
            default="",
            description="Music attachment alacorn_session_id from the host composer flow.",
        ),
        "selected_lyrics": StringField(
            label="Selected lyrics",
            default="",
            description="Music attachment selected_lyrics line.",
        ),
        "gif_media_id": StringField(
            label="GIF media id",
            default="",
            description="GIF attachment gif_media_id.",
        ),
        "is_sticker": BoolField(
            label="Is sticker",
            default=False,
            description="Whether the GIF attachment is a sticker.",
        ),
        "location_id": StringField(
            label="Location id",
            default="",
            description="Location attachment location_id.",
        ),
        "location_id_type": StringField(
            label="Location id type",
            default="",
            description="Location attachment location_id_type, e.g. META_PLACE_ID.",
        ),
        "latitude": StringField(
            label="Latitude",
            default="",
            description="Location latitude as a decimal string, e.g. 12.345.",
        ),
        "longitude": StringField(
            label="Longitude",
            default="",
            description="Location longitude as a decimal string, e.g. -67.89.",
        ),
        "comments_enabled": BoolField(
            label="Comments enabled",
            default=True,
            description="Whether comments are enabled on the created note.",
            persistent=True,
        ),
        "note_id": StringField(
            label="Note id",
            default="",
            description="Note id for delete; leave empty to let the host resolve the active own note.",
        ),
    }
    return UIBuilder(
        title="Notes test",
        description="Read, create, or delete Instagram Notes through the Aetherion SDK.",
        settings=settings,
    )


def _text(options: Dict[str, Any], key: str) -> str:
    value = options.get(key)
    if value is None:
        return ""
    return str(value).strip()


def _flag(options: Dict[str, Any], key: str, default: bool = False) -> bool:
    value = options.get(key, default)
    if value is None:
        return default
    if isinstance(value, bool):
        return value
    if isinstance(value, str):
        lowered = value.strip().lower()
        if lowered in ("true", "1", "yes", "on"):
            return True
        if lowered in ("false", "0", "no", "off", ""):
            return False
    return bool(value)


def _optional_int(options: Dict[str, Any], key: str) -> Optional[int]:
    raw = _text(options, key)
    if not raw:
        return None
    try:
        return int(raw)
    except (TypeError, ValueError):
        raise ValueError("{} must be an integer".format(key))


def _optional_float(options: Dict[str, Any], key: str) -> Optional[float]:
    raw = _text(options, key)
    if not raw:
        return None
    try:
        return float(raw)
    except (TypeError, ValueError):
        raise ValueError("{} must be a decimal number".format(key))


def _build_color(options: Dict[str, Any], log: Callable[[str], None]) -> Any:
    color = _text(options, "color").lower() or "default"
    if color not in COLOR_MODES:
        raise ValueError("color must be one of: " + ", ".join(COLOR_MODES))
    if color != "custom":
        return color
    customization = {}
    for key in ("text_color_hex", "secondary_text_color_hex", "background_color_hex"):
        value = _text(options, key)
        if value:
            customization[key] = value
    activation = _text(options, "activation_type").lower()
    if activation == "none" or activation not in ACTIVATION_TYPES:
        raise ValueError(
            "custom color requires activation_type in: "
            + ", ".join(a for a in ACTIVATION_TYPES if a != "none")
        )
    if len(customization) != 3:
        raise ValueError(
            "custom color requires all three of text_color_hex, "
            "secondary_text_color_hex, background_color_hex"
        )
    customization["activation_type"] = activation
    log("Using custom color fields: " + ", ".join(sorted(customization)))
    return customization


def _build_music(options: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    music = {}
    for key in ("start_time", "duration", "audio_apply_source"):
        value = _optional_int(options, key)
        if value is not None:
            music[key] = value
    for key in (
        "audio_asset_id",
        "audio_cluster_id",
        "browse_session_id",
        "alacorn_session_id",
        "selected_lyrics",
    ):
        value = _text(options, key)
        if value:
            music[key] = value
    return music or None


def _build_gif(options: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    gif_media_id = _text(options, "gif_media_id")
    if not gif_media_id:
        return None
    return {
        "gif_media_id": gif_media_id,
        "is_sticker": _flag(options, "is_sticker", False),
    }


def _build_location(options: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    location = {}
    location_id = _text(options, "location_id")
    if location_id:
        location["location_id"] = location_id
    location_id_type = _text(options, "location_id_type")
    if location_id_type:
        location["location_id_type"] = location_id_type
    latitude = _optional_float(options, "latitude")
    if latitude is not None:
        location["latitude"] = latitude
    longitude = _optional_float(options, "longitude")
    if longitude is not None:
        location["longitude"] = longitude
    return location or None


def _finish(
    logger: Callable[[str], None],
    mode: str,
    action: str,
    response: Any,
    summary: Dict[str, Any],
) -> Dict[str, Any]:
    status = response.get("status") if isinstance(response, dict) else None
    ok = status == "SUCCESS"
    result = {
        "ok": ok,
        "mode": mode,
        "action": action,
        "status": status,
        "response": response,
    }
    result.update(summary)
    if ok:
        logger("{} succeeded ({})".format(action, status))
    else:
        error = None
        if isinstance(response, dict):
            error = response.get("error_message")
        result["error"] = error or "host returned a non-success response"
        logger("{} failed: {}".format(action, result["error"]))
    return result


def run(
    sdk: Any,
    options: Dict[str, Any],
    log: Optional[Callable[[str], None]] = None,
) -> Dict[str, Any]:
    """Run the selected Notes action and return a JSON-serializable summary."""
    options = options or {}
    logger = ScriptLogger(sdk, log)
    mode = _text(options, "mode").lower() or "read_profile"
    try:
        if mode not in MODES:
            raise ValueError("mode must be one of: " + ", ".join(MODES))
        logger("Running notes script in mode: {}".format(mode))

        if mode == "read_inbox_tray":
            scope = "inbox_tray"
            logger("Reading notes (scope=inbox_tray)")
            response = sdk.notes.parse(scope=scope)
            return _finish(logger, mode, "notes.parse", response, {"scope": scope})

        if mode == "read_profile":
            scope = _text(options, "scope").lower() or "profile"
            if scope not in READ_SCOPES:
                raise ValueError("scope must be one of: " + ", ".join(READ_SCOPES))
            target_username = _text(options, "target_username") or None
            target_user_id = _text(options, "target_user_id") or None
            if scope == "own":
                target_username = None
                target_user_id = None
            logger(
                "Reading notes (scope={}, target_username_present={}, target_user_id_present={})".format(
                    scope, bool(target_username), bool(target_user_id)
                )
            )
            response = sdk.notes.parse(
                target_username=target_username,
                target_user_id=target_user_id,
                scope=scope,
            )
            return _finish(
                logger,
                mode,
                "notes.parse",
                response,
                {
                    "scope": scope,
                    "target_username": target_username,
                    "target_user_id": target_user_id,
                },
            )

        if mode == "create":
            visibility = _text(options, "visibility").upper() or "ALL"
            if visibility not in VISIBILITIES:
                raise ValueError("visibility must be one of: " + ", ".join(VISIBILITIES))
            text = "" if options.get("text") is None else str(options.get("text"))
            color = _build_color(options, logger)
            music = _build_music(options)
            gif = _build_gif(options)
            location = _build_location(options)
            if color == "music" and music is None:
                raise ValueError("color music requires at least one music field")
            comments_enabled = _flag(options, "comments_enabled", True)
            logger(
                "Creating note (visibility={}, color={}, music={}, gif={}, location={}, comments_enabled={})".format(
                    visibility,
                    "custom" if isinstance(color, dict) else color,
                    music is not None,
                    gif is not None,
                    location is not None,
                    comments_enabled,
                )
            )
            response = sdk.notes.create(
                text=text,
                color=color,
                music=music,
                visibility=visibility,
                gif=gif,
                location=location,
                comments_enabled=comments_enabled,
            )
            return _finish(
                logger,
                mode,
                "notes.create",
                response,
                {
                    "visibility": visibility,
                    "color": "custom" if isinstance(color, dict) else color,
                    "has_music": music is not None,
                    "has_gif": gif is not None,
                    "has_location": location is not None,
                },
            )

        # mode == "delete"
        note_id = _text(options, "note_id") or None
        if note_id is None:
            logger("Deleting note (active own note resolved by host)")
        else:
            logger("Deleting note (note_id_present=true)")
        response = sdk.notes.delete(note_id=note_id)
        return _finish(logger, mode, "notes.delete", response, {"note_id": note_id})
    except Exception as exc:
        message = str(exc) or exc.__class__.__name__
        logger("Notes script error ({}): {}".format(mode, message))
        return {"ok": False, "mode": mode, "error": message}
