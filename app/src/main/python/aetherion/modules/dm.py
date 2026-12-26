from typing import List, Optional
from .base import BaseModule

class DMModule(BaseModule):
    def set_theme(self, thread_id: str, theme_name: str):
        return self._sdk.execute_action(action="dm.set_theme", action_type="WRITE", thread_id=thread_id, theme_name=theme_name)

    def draw(self, thread_id: str, drawing_data: str):
        return self._sdk.execute_action(action="dm.draw", action_type="WRITE", thread_id=thread_id, drawing_data=drawing_data)

    def parse_messages(self, thread_id: str, chunk_size: int = 20, offset: int = 0):
        return self._sdk.execute_action(action="dm.parse_messages", action_type="READ", thread_id=thread_id, chunk_size=chunk_size, offset=offset)

    def send_message(self, thread_id: str, text: str, chunk_msg: bool = False):
        return self._sdk.execute_action(action="dm.send_message", action_type="WRITE", thread_id=thread_id, text=text, chunk_msg=chunk_msg)

    def mark_seen(self, thread_id: str, message_id: Optional[str] = None):
        return self._sdk.execute_action(action="dm.mark_seen", action_type="WRITE", thread_id=thread_id, message_id=message_id)

    def simulate_typing(self, thread_id: str, is_typing: bool):
        return self._sdk.execute_action(action="dm.simulate_typing", action_type="WRITE", thread_id=thread_id, is_typing=is_typing)

    def unsend_message(self, thread_id: str, message_id: str):
        return self._sdk.execute_action(action="dm.unsend_message", action_type="WRITE", thread_id=thread_id, message_id=message_id)

    def react(self, thread_id: str, message_id: str, reaction: str):
        return self._sdk.execute_action(action="dm.react", action_type="WRITE", thread_id=thread_id, message_id=message_id, reaction=reaction)

    def remove_reaction(self, thread_id: str, message_id: str):
        return self._sdk.execute_action(action="dm.remove_reaction", action_type="WRITE", thread_id=thread_id, message_id=message_id)

    def send_media(self, thread_id: str, media_path: str, media_type: str):
        return self._sdk.execute_action(action="dm.send_media", action_type="WRITE", thread_id=thread_id, media_path=media_path, media_type=media_type)

    def parse_media(self, thread_id: str, message_id: str):
        return self._sdk.execute_action(action="dm.parse_media", action_type="READ", thread_id=thread_id, message_id=message_id)

    def stage_media(self, media_path: str):
        return self._sdk.execute_action(action="dm.stage_media", action_type="WRITE", media_path=media_path)

    def send_sticker(self, thread_id: str, sticker_id: str):
        return self._sdk.execute_action(action="dm.send_sticker", action_type="WRITE", thread_id=thread_id, sticker_id=sticker_id)

    def react_sticker(self, thread_id: str, message_id: str, sticker_id: str):
        return self._sdk.execute_action(action="dm.react_sticker", action_type="WRITE", thread_id=thread_id, message_id=message_id, sticker_id=sticker_id)

    def reply_to(self, thread_id: str, message_id: str, text: str):
        return self._sdk.execute_action(action="dm.reply_to", action_type="WRITE", thread_id=thread_id, message_id=message_id, text=text)

    def accept_request(self, thread_id: str):
        return self._sdk.execute_action(action="dm.accept_request", action_type="WRITE", thread_id=thread_id)

    def reject_request(self, thread_id: str):
        return self._sdk.execute_action(action="dm.reject_request", action_type="WRITE", thread_id=thread_id)