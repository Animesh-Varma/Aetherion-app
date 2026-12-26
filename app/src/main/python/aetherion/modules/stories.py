from .base import BaseModule

class StoriesModule(BaseModule):
    def parse(self, story_id: str):
        return self._sdk.execute_action(action="story.parse", action_type="READ", story_id=story_id)

    def add_music(self, story_id: str, music_id: str):
        return self._sdk.execute_action(action="story.add_music", action_type="WRITE", story_id=story_id, music_id=music_id)

    def like(self, story_id: str):
        return self._sdk.execute_action(action="story.like", action_type="WRITE", story_id=story_id)

    def comment(self, story_id: str, text: str):
        return self._sdk.execute_action(action="story.comment", action_type="WRITE", story_id=story_id, text=text)

    def direct_message(self, story_id: str, text: str):
        return self._sdk.execute_action(action="story.direct_message", action_type="WRITE", story_id=story_id, text=text)