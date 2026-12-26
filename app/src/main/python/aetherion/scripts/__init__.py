"""Backwards-compatible logger import; plugins should use ``aetherion.plugins``."""
from aetherion.plugins import PluginLogger, ScriptLogger

__all__ = ["PluginLogger", "ScriptLogger"]
