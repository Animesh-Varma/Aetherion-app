# src/aetherion/ui/fields.py
from typing import Any, List, Optional, Dict

class UIField:
    """Base class for all UI Fields."""
    def __init__(self, field_type: str, label: str, default: Any = None, description: str = "", persistent: bool = False):
        self.field_type = field_type
        self.label = label
        self.default = default
        self.description = description
        self.persistent = bool(persistent)

    def to_dict(self) -> Dict[str, Any]:
        return {
            "type": self.field_type,
            "label": self.label,
            "default": self.default,
            "description": self.description,
            "persistent": self.persistent
        }

class BoolField(UIField):
    def __init__(self, label: str, default: bool = False, description: str = "", persistent: bool = False):
        super().__init__("bool", label, default, description, persistent=persistent)

class IntField(UIField):
    def __init__(self, label: str, default: int = 0, description: str = "",
                 min_val: Optional[int] = None, max_val: Optional[int] = None,
                 persistent: bool = False):
        super().__init__("integer", label, default, description, persistent=persistent)
        self.min_val = min_val
        self.max_val = max_val

    def to_dict(self) -> Dict[str, Any]:
        data = super().to_dict()
        if self.min_val is not None: data["min"] = self.min_val
        if self.max_val is not None: data["max"] = self.max_val
        return data

class StringField(UIField):
    def __init__(self, label: str, default: str = "", description: str = "", persistent: bool = False,
                 multiline: bool = False):
        super().__init__("string", label, default, description, persistent=persistent)
        self.multiline = bool(multiline)

    def to_dict(self) -> Dict[str, Any]:
        data = super().to_dict()
        if self.multiline:
            data["multiline"] = True
        return data

class DropdownField(UIField):
    def __init__(self, label: str, options: List[str], default: str = "", description: str = "",
                 persistent: bool = False):
        # Fallback to the first option if no default is provided
        if not default and options:
            default = options[0]
        super().__init__("dropdown", label, default, description, persistent=persistent)
        self.options = options

    def to_dict(self) -> Dict[str, Any]:
        data = super().to_dict()
        data["options"] = self.options
        return data

class OAuthField(UIField):
    def __init__(self, label: str, provider: str, icon: str, description: str = "",
                 persistent: bool = False):
        super().__init__("oauth", label, default=None, description=description, persistent=persistent)
        self.provider = provider
        self.icon = icon

    def to_dict(self) -> Dict[str, Any]:
        data = super().to_dict()
        data["provider"] = self.provider
        data["icon"] = self.icon
        data.pop("default", None)
        return data


class MusicPickerField(UIField):
    """A song picker rendered with the host app's native music picker.

    Scripts receive the selected track as a mapping (or ``None`` when no song
    is selected), ready to pass to ``notes.create(music=...)``. The stored
    value includes session data for the current picker session, so it is not
    persistent by default.
    """

    def __init__(self, label: str, description: str = "", persistent: bool = False):
        super().__init__("music_picker", label, default=None, description=description,
                         persistent=persistent)


class LocationPickerField(UIField):
    """A place picker rendered with the host app's native location search.

    The selected value is a mapping with ``location_id``, ``location_id_type``,
    ``latitude``, ``longitude`` plus optional display fields, ready to pass to
    ``notes.create(location=...)``. It is ephemeral by default.
    """

    def __init__(self, label: str, description: str = "", persistent: bool = False):
        super().__init__("location_picker", label, default=None, description=description,
                         persistent=persistent)


class GifPickerField(UIField):
    """A GIF picker rendered with the host app's native GIF search.

    The selected value is a mapping with ``gif_media_id``, ``is_sticker`` and
    optional display fields, ready to pass to ``notes.create(gif=...)``.
    """

    def __init__(self, label: str, description: str = "", persistent: bool = False):
        super().__init__("gif_picker", label, default=None, description=description,
                         persistent=persistent)


class StylePickerField(UIField):
    """A style/color picker rendered with the host app's native swatch row.

    ``options`` is a list of dicts like::

        {"id": "mint", "label": "Mint",
         "background_hex": "#81fa8d", "text_hex": "#132020"}

    The selected value is the option ``id`` string. The script maps that id to
    whatever note customization payload it needs.
    """

    def __init__(self, label: str, options: List[Dict[str, Any]], default: str = "",
                 description: str = "", persistent: bool = False):
        ids = [str(option.get("id", "")) for option in options]
        if not default and options:
            default = ids[0]
        super().__init__("style_picker", label, default, description, persistent=persistent)
        self.options = [dict(option) for option in options]

    def to_dict(self) -> Dict[str, Any]:
        data = super().to_dict()
        data["styles"] = self.options
        return data


class AppPickerField(UIField):
    """Persistent picker for installed/observed apps (for example music apps).

    The host renders a selectable list of apps (package name + label) and stores the
    selected package names as a JSON list of strings. Defaults to no selected apps.
    """

    def __init__(self, label: str, description: str = "", persistent: bool = False):
        super().__init__("app_picker", label, default=[], description=description,
                         persistent=persistent)

    def to_dict(self) -> Dict[str, Any]:
        data = super().to_dict()
        data["default"] = list(self.default or [])
        return data
