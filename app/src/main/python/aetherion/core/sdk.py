from typing import Any, Dict, Optional
from aetherion.core.transport import BaseTransport, MockTransport
from aetherion.core.contract import build_action_request
from aetherion.core.events import EventDispatcher
from aetherion.ui.builder import UIBuilder

from aetherion.modules.notes import NotesModule
from aetherion.modules.feed import FeedModule
from aetherion.modules.posts import PostsModule
from aetherion.modules.stories import StoriesModule
from aetherion.modules.highlights import HighlightsModule
from aetherion.modules.profile import ProfileModule
from aetherion.modules.dm import DMModule
from aetherion.modules.groups import GroupsModule
from aetherion.modules.suggested_users import SuggestedUsersModule
from aetherion.modules.info import InfoModule
from aetherion.modules.account import AccountModule
from aetherion.modules.data_fetching import DataFetchingModule
from aetherion.modules.search import SearchModule
from aetherion.modules.live import LiveModule
from aetherion.modules.misc import MiscModule
from aetherion.modules.net import NetModule
from aetherion.modules.media import MediaModule

class AetherionSDK:
    def __init__(self, mock_mode: bool = False, transport: Optional[BaseTransport] = None):
        """
        Initializes the Aetherion SDK.
        :param mock_mode: If True, prints JSON to console instead of communicating with Android.
        """
        self.mock_mode = mock_mode
        self.transport = transport or (MockTransport() if mock_mode else MockTransport())
        self.events = EventDispatcher()

        # Attach API Modules
        self.notes = NotesModule(self)
        self.feed = FeedModule(self)
        self.posts = PostsModule(self)
        self.stories = StoriesModule(self)
        self.highlights = HighlightsModule(self)
        self.profile = ProfileModule(self)
        self.dm = DMModule(self)
        self.groups = GroupsModule(self)
        self.suggested_users = SuggestedUsersModule(self)
        self.info = InfoModule(self)
        self.account = AccountModule(self)
        self.data = DataFetchingModule(self)
        self.search = SearchModule(self)
        self.live = LiveModule(self)
        self.misc = MiscModule(self)
        self.net = NetModule(self)
        self.media = MediaModule(self)

    def register_ui(self, ui_builder: UIBuilder):
        """Registers the UI Schema. In Mock Mode, prints the controls to the console."""
        if self.mock_mode:
            print(f"\n[Aetherion Mock UI] Emulating Android UI for: {ui_builder.title}")
            print(f"Description: {ui_builder.description}")
            print("Available User Controls:")
            for key, field in ui_builder.settings.items():
                default_val = getattr(field, 'default', 'N/A')
                print(f"  - {key} [{field.field_type.upper()}]: {field.label} (Default: {default_val})")

    def execute_action(self, action: str, priority: str = "STANDARD", action_type: str = "WRITE", **kwargs) -> Dict[str, Any]:
        """
        Internal method used by all SDK modules to send commands to Kotlin.
        """
        request = build_action_request(
            action=action,
            payload=kwargs,
            priority=priority,
            action_type=action_type
        )
        return self.transport.send(request)