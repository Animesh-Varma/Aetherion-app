import json
import threading
from abc import ABC, abstractmethod
from typing import Any, Dict

# Global lock to prevent threaded prints from colliding in the terminal
print_lock = threading.Lock()


class BaseTransport(ABC):
    """Abstract base class for IPC transport layers."""

    @abstractmethod
    def send(self, request: Dict[str, Any]) -> Dict[str, Any]:
        """
        Sends a JSON dictionary to the host and waits for a response.
        """
        pass


class MockTransport(BaseTransport):
    """Mock transport layer for local development and testing."""

    def send(self, request: Dict[str, Any]) -> Dict[str, Any]:
        LIGHT_BLUE = '\033[38;2;186;218;255m'  # For Write Actions
        LIGHT_MINT = '\033[38;2;178;235;213m'  # For Read Actions
        RESET = '\033[0m'

        action = request.get("action", "unknown")
        action_type = request.get("action_type", "WRITE").upper()
        payload = request.get("payload", {})

        color = LIGHT_MINT if action_type == "READ" else LIGHT_BLUE

        # Thread-safe terminal printing
        with print_lock:
            print(f"\n{color}[ACTION EXECUTED] -> {action} ({action_type})")

            if action == "notes.create":
                print(f"  |-- Text  : '{payload.get('text')}'")
                print(f"  |-- Color : {payload.get('color')}")
            elif action == "notes.delete":
                print("  |-- Status: Note removed.")
            elif action == "feed.scroll":
                print(f"  |-- Amount: {payload.get('amount')} posts")
            elif action.startswith("post.comment"):
                print(f"  |-- Target: {payload.get('comment_id', 'post')}")
                print(f"  |-- Action: {action.split('.')[-1].upper()}")
            elif action == "dm.send_message":
                print(f"  |-- Target: Thread {payload.get('thread_id')}")
                print(f"  |-- Text  : '{payload.get('text')}'")
            elif action == "misc.log_info":
                print(f"  |-- Info  : {payload.get('message')}")
            else:
                print(f"  |-- Payload: {payload}")

            print(f"{RESET}", end="")

        return {
            "request_id": request.get("request_id"),
            "status": "SUCCESS",
            "data": {"mocked": True},
            "error_message": None
        }