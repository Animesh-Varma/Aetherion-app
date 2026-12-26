from typing import Optional
from .base import BaseModule

class ProfileModule(BaseModule):
    def get_followers(self, username: Optional[str] = None):
        return self._sdk.execute_action(action="profile.get_followers", action_type="READ", username=username)

    def get_following(self, username: Optional[str] = None):
        return self._sdk.execute_action(action="profile.get_following", action_type="READ", username=username)

    def follow(self, username: str):
        return self._sdk.execute_action(action="profile.follow", action_type="WRITE", username=username)

    def unfollow(self, username: str):
        return self._sdk.execute_action(action="profile.unfollow", action_type="WRITE", username=username)

    def get_post_count(self, username: Optional[str] = None):
        return self._sdk.execute_action(action="profile.get_post_count", action_type="READ", username=username)

    def get_total_views_likes(self, username: Optional[str] = None):
        return self._sdk.execute_action(action="profile.get_total_views_likes", action_type="READ", username=username)

    def parse_report_post_reel(self, username: str):
        return self._sdk.execute_action(action="profile.parse_report", action_type="READ", username=username)

    def update_description(self, text: str):
        return self._sdk.execute_action(action="profile.add_description", action_type="WRITE", text=text)

    def parse_description(self, username: Optional[str] = None):
        return self._sdk.execute_action(action="profile.parse_description", action_type="READ", username=username)

    def add_link(self, url: str, title: str):
        return self._sdk.execute_action(action="profile.add_link", action_type="WRITE", url=url, title=title)

    def parse_link(self, username: Optional[str] = None):
        return self._sdk.execute_action(action="profile.parse_link", action_type="READ", username=username)

    def update_pfp(self, image_path: str):
        return self._sdk.execute_action(action="profile.add_pfp", action_type="WRITE", image_path=image_path)

    def parse_pfp(self, username: Optional[str] = None):
        return self._sdk.execute_action(action="profile.parse_pfp", action_type="READ", username=username)

    def update_music(self, music_id: str):
        return self._sdk.execute_action(action="profile.add_music", action_type="WRITE", music_id=music_id)

    def parse_music(self, username: Optional[str] = None):
        return self._sdk.execute_action(action="profile.parse_music", action_type="READ", username=username)

    def get_pinned_posts(self, username: Optional[str] = None):
        return self._sdk.execute_action(action="profile.get_pinned_posts", action_type="READ", username=username)

    def get_profile(self, username: str):
        """Read a user's profile view data (header, links, highlights, posts)."""
        return self._sdk.execute_action(action="profile.get", action_type="READ", username=username)