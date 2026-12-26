from collections.abc import Mapping
from dataclasses import fields, is_dataclass
from typing import Any, Optional

from .base import BaseModule


# CreateInboxTrayItemRequest.note_create_params.note_style wire values.
NOTE_STYLE_VALUES = {
    "default": 0,
    "text": 0,
    "music": 1,
    "location": 5,
    "gif": 11,
}

# Named visibilities accepted by the host. The host maps these names to the
# protocol request.audience enum and rejects unknown values.
VISIBILITY_NAMES = ("ALL", "FRIENDS", "CLOSE_FRIENDS")

# Read scopes accepted by the host for notes.parse.
PARSE_SCOPES = ("profile", "inbox_tray", "own")


def _structured_payload(value: Any) -> Any:
    """Convert mapping/object inputs into a plain dict without dropping fields."""
    if value is None:
        return None
    if isinstance(value, Mapping):
        return dict(value)
    if is_dataclass(value) and not isinstance(value, type):
        return {field.name: getattr(value, field.name) for field in fields(value)}
    if isinstance(value, tuple) and hasattr(value, "_asdict"):
        return dict(value._asdict())
    data = getattr(value, "__dict__", None)
    if isinstance(data, dict):
        return {key: item for key, item in data.items() if not key.startswith("_")}
    return value


def _normalize_color(color: Any) -> Any:
    if color is None:
        return "default"
    if isinstance(color, bool):
        return color
    if isinstance(color, int):
        return color
    if isinstance(color, str):
        value = color.strip()
        lowered = value.lower()
        if lowered == "default":
            return "default"
        if lowered in NOTE_STYLE_VALUES:
            return NOTE_STYLE_VALUES[lowered]
        if value and (value.isdigit() or (value[0] in "+-" and value[1:].isdigit())):
            return int(value)
        # Unknown strings are passed through for the host to validate.
        return color
    return _structured_payload(color)


def _normalize_visibility(visibility: Any) -> Any:
    if visibility is None:
        return "ALL"
    if isinstance(visibility, str):
        return visibility.strip().upper().replace(" ", "_").replace("-", "_")
    return visibility


class NotesModule(BaseModule):
    def create(
        self,
        text: str,
        color: Any = "default",
        music: Any = None,
        visibility: str = "ALL",
        gif: Any = None,
        location: Any = None,
        comments_enabled: Optional[bool] = None,
        **options: Any,
    ):
        """Create an Instagram Note.

        ``text`` may be empty when an attachment (music, gif, or location) is
        supplied. Structured arguments are forwarded as plain dictionaries with
        their field names preserved; the host validates the final combination.

        - ``color``: ``"default"``, a ``note_style`` int/numeric string or named
          style (``"text"``/``"music"``/``"location"``/``"gif"``), or a
          customization object/dict with ``text_color_hex``,
          ``secondary_text_color_hex``, ``font_style``, ``activation_type``,
          ``customization_id``, ``custom_emoji``, ``background_color_hex`` and
          any extra theme keys.
        - ``music``: dict/object with ``start_time``, ``audio_cluster_id``,
          ``selected_lyrics``, ``duration``, ``audio_asset_id``,
          ``audio_apply_source``, ``browse_session_id``,
          ``alacorn_session_id``.
        - ``gif``: dict/object with ``gif_media_id`` and optional
          ``is_sticker``.
        - ``location``: dict/object with ``location_id``, ``location_id_type``,
          ``latitude``, ``longitude``.
        - ``visibility``: ``"ALL"``, ``"FRIENDS"``, or ``"CLOSE_FRIENDS"``
          (mapped to the audience enum by the host).
        - ``comments_enabled``: optional bool.
        - extra keyword options are forwarded in the payload for host-validated
          fields (for example ``external_content_uri`` or
          ``external_attribution_url``).
        """
        payload = dict(options)
        payload.update(
            text=text,
            color=_normalize_color(color),
            music=_structured_payload(music),
            visibility=_normalize_visibility(visibility),
            gif=_structured_payload(gif),
            location=_structured_payload(location),
            comments_enabled=comments_enabled,
        )
        return self._sdk.execute_action(
            action="notes.create",
            action_type="WRITE",
            **payload
        )

    def parse(
        self,
        target_username: Optional[str] = None,
        target_user_id: Optional[str] = None,
        scope: str = "profile",
    ):
        """Read notes.

        ``scope`` is one of ``"profile"`` (default), ``"inbox_tray"``, or
        ``"own"``. ``target_username`` and ``target_user_id`` are passed to the
        host, which resolves the username to a numeric user id when needed.
        """
        normalized_scope = scope.strip().lower() if isinstance(scope, str) else scope
        if normalized_scope not in PARSE_SCOPES:
            raise ValueError(
                "scope must be one of: " + ", ".join(PARSE_SCOPES)
            )
        return self._sdk.execute_action(
            action="notes.parse",
            action_type="READ",
            target_username=target_username,
            target_user_id=target_user_id,
            scope=normalized_scope,
        )

    def find_music(
        self,
        query: str = "",
        title: Optional[str] = None,
        artist: Optional[str] = None,
        album: Optional[str] = None,
    ):
        """Find a matching Instagram music track (READ).

        Pass ``title``/``artist`` (optionally ``album``) to let the host trial multiple
        queries and rank candidates for obscure or punctuation-heavy songs; plain ``query``
        keeps the legacy first-result behavior.
        """
        payload = {}
        if query:
            payload["query"] = query
        if title:
            payload["title"] = title
        if artist:
            payload["artist"] = artist
        if album:
            payload["album"] = album
        return self._sdk.execute_action(
            action="notes.find_music",
            action_type="READ",
            **payload,
        )

    def delete(
        self,
        note_id: Optional[str] = None,
        item_id: Optional[str] = None,
    ):
        """Delete a note.

        Passing no id keeps the legacy behavior and lets the host resolve the
        active own note. ``item_id`` is accepted as an alias for ``note_id``;
        the payload always uses the canonical ``note_id`` key.
        """
        if note_id is not None and item_id is not None and note_id != item_id:
            raise ValueError("note_id and item_id must match when both are provided")
        resolved_note_id = note_id if note_id is not None else item_id
        return self._sdk.execute_action(
            action="notes.delete",
            action_type="WRITE",
            note_id=resolved_note_id,
        )
