import threading
from typing import Callable, Dict, List
from aetherion.core.transport import print_lock


class EventDispatcher:
    """Manages event listener registration for the Aetherion SDK."""

    def __init__(self):
        self._listeners: Dict[str, List[Callable]] = {}

    def _register(self, event_name: str):
        """Decorator factory to register a function to an event."""

        def decorator(func: Callable):
            if event_name not in self._listeners:
                self._listeners[event_name] = []
            self._listeners[event_name].append(func)
            return func

        return decorator

    # --- Notification Decorators ---
    @property
    def on_dm_received(self):
        return self._register("dm_received")

    @property
    def on_story_mention(self):
        return self._register("story_mention")

    @property
    def on_comment_mention(self):
        return self._register("comment_mention")

    @property
    def on_post_mention(self):
        return self._register("post_mention")

    @property
    def on_live_mention(self):
        return self._register("live_mention")

    @property
    def on_story_upload(self):
        return self._register("story_upload")

    @property
    def on_post_upload(self):
        return self._register("post_upload")

    @property
    def on_follower_gained(self):
        return self._register("follower_gained")

    @property
    def on_like_received(self):
        return self._register("like_received")

    @property
    def on_msg_request(self):
        return self._register("msg_request")

    # --- Plugin Intents & Exceptions ---
    @property
    def on_plugin_intent(self):
        return self._register("plugin_intent")

    @property
    def on_exception(self):
        return self._register("exception_received")

    # --- Developer Testing ---
    def mock_incoming_event(self, event_name: str, payload: Dict):
        """
        Allows simulation of incoming Android events locally to test plugins
        """
        LIGHT_PINK = '\033[38;2;255;209;220m'
        RESET = '\033[0m'

        # Thread-safe terminal printing
        with print_lock:
            print(f"\n{LIGHT_PINK}{'=' * 60}")
            print(f"[INCOMING EVENT] : {event_name.upper()}")
            print("[-] Payload Data:")
            for key, value in payload.items():
                if isinstance(value, dict):
                    print(f"  |-- {key}:")
                    for sub_key, sub_val in value.items():
                        print(f"      |-- {sub_key}: {sub_val}")
                else:
                    print(f"  |-- {key}: {value}")
            print(f"{'=' * 60}{RESET}")

        if event_name in self._listeners:
            for listener in self._listeners[event_name]:
                listener(payload)
        else:
            print(f"  > No listeners registered for {event_name}")