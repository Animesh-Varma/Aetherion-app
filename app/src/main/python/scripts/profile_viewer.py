"""Aetherion app script: look up a username and open their profile in Aetherion.

The Scripts tab renders the username field declared by ``build_ui()``. When
run, the script asks the host to fetch the profile and returns the data under
``view = "profile"`` so the app can open its profile viewer.
"""
import re
from typing import Any, Callable, Dict, Optional

from aetherion.scripts import ScriptLogger
from aetherion.ui import StringField, UIBuilder

USERNAME_PATTERN = re.compile(r"^[A-Za-z0-9._]{1,30}$")


def build_ui() -> UIBuilder:
    """Return the UI schema rendered by the Scripts tab."""
    return UIBuilder(
        title="View profile",
        description="Enter an Instagram username to open their profile inside Aetherion.",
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
    logger = ScriptLogger(sdk, log)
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
