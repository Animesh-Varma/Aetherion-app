from .base import BaseModule

class FeedModule(BaseModule):
    def scroll(self, amount: int = 1):
        """Scrolls the main feed down by 'amount' posts."""
        return self._sdk.execute_action(action="feed.scroll", action_type="READ", amount=amount)

    def mark_interested(self, post_id: str, is_interested: bool = True):
        """Marks a post as interested or not interested."""
        return self._sdk.execute_action(action="feed.interested", action_type="WRITE", post_id=post_id, is_interested=is_interested)

    def save(self, post_id: str, collection_id: str = None):
        """Saves a post, optionally to a specific collection."""
        return self._sdk.execute_action(action="feed.save", action_type="WRITE", post_id=post_id, collection_id=collection_id)