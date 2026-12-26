"""Aetherion plugin: look up a username and open their profile in Aetherion.

The Plugins UI renders the username field declared by ``build_ui()``. When run,
the plugin asks the host to fetch the profile and returns the data under
``view = "profile"`` so the app can open its profile viewer.
"""
import re
from typing import Any, Callable, Dict, Optional

from aetherion.plugins import PluginLogger
from aetherion.ui import StringField, UIBuilder

PLUGIN_ID = "profile_viewer"
PLUGIN_TITLE = "Profile Viewer"
PLUGIN_DESCRIPTION = "Open any Instagram profile inside Aetherion."
PLUGIN_VERSION = "1.0.0"
PLUGIN_AUTHOR = "Animesh Varma"
PLUGIN_ACTION_LABEL = "Open profile"
PLUGIN_PERMISSIONS = {
    "actions": ["profile.read"],
    "network_domains": [],
    "storage": False,
    "secrets": [],
    "background_work": False,
}

USERNAME_PATTERN = re.compile(r"^[A-Za-z0-9._]{1,30}$")


def build_ui() -> UIBuilder:
    """Return the UI schema rendered by the Plugins settings page."""
    return UIBuilder(
        title=PLUGIN_TITLE,
        description=PLUGIN_DESCRIPTION,
        settings={
            "username": StringField(
                label="Instagram username",
                default="",
                description="Username without @.",
            ),
        },
    )


def _normalize_username(raw: Any) -> str:
    username = str(raw or "").strip()
    if username.startswith("@"):
        username = username[1:]
    if (
        not username
        or not USERNAME_PATTERN.match(username)
        or username.startswith(".")
        or username.endswith(".")
        or ".." in username
    ):
        raise ValueError("Enter a valid Instagram username.")
    return username


def run(
    sdk: Any,
    options: Dict[str, Any],
    log: Optional[Callable[[str], None]] = None,
) -> Dict[str, Any]:
    """Fetch a profile through the host and return it for the profile viewer."""
    options = options or {}
    logger = PluginLogger(sdk, log)
    try:
        username = _normalize_username(options.get("username"))
        logger("Looking up profile…")
        response = sdk.profile.get_profile(username=username)
        status = response.get("status") if isinstance(response, dict) else None
        if status != "SUCCESS":
            error = None
            if isinstance(response, dict):
                error = response.get("error_message")
            error = str(error or "Profile lookup failed.")
            logger("Profile lookup failed.")
            return {"ok": False, "error": error}
        data = response.get("data")
        profile = data.get("profile") if isinstance(data, dict) else None
        if not isinstance(profile, dict):
            logger("Profile lookup failed.")
            return {"ok": False, "error": "Profile not found."}
        logger("Profile loaded.")
        return {
            "ok": True,
            "view": "profile",
            "profile": profile,
            "message": "Profile loaded.",
        }
    except Exception as exc:
        message = str(exc) or exc.__class__.__name__
        logger("Profile lookup error.")
        return {"ok": False, "error": message}
