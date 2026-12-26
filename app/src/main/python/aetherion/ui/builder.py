# src/aetherion/ui/builder.py
from typing import Dict, Any
from .fields import UIField

class UIBuilder:
    def __init__(self, title: str, description: str, settings: Dict[str, UIField]):
        """
        Creates a UI Schema for the Kotlin host to render.
        :param title: Name of the plugin.
        :param description: Brief info about what the plugin does.
        :param settings: A dictionary mapping variable names to UIFields.
        """
        self.title = title
        self.description = description
        self.settings = settings

    def to_schema(self) -> Dict[str, Any]:
        """Generates the JSON schema for Android."""
        return {
            "plugin_title": self.title,
            "plugin_description": self.description,
            "settings": {
                key: field.to_dict() for key, field in self.settings.items()
            }
        }