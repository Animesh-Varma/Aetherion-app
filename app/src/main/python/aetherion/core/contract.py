import time
import uuid
from typing import Any, Dict, Optional

def build_action_request(
    action: str,
    payload: Dict[str, Any],
    priority: str = "STANDARD",
    action_type: str = "WRITE",
    request_id: Optional[str] = None
) -> Dict[str, Any]:
    """
    Builds the dynamic JSON contract to be sent to Kotlin.
    Non-essential fields use defaults.
    """
    return {
        "request_id": request_id or str(uuid.uuid4()),
        "timestamp": time.time(),
        "action": action,
        "action_type": action_type,
        "priority": priority,
        "payload": payload
    }