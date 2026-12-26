class BaseModule:
    """Base class for all API modules. Provides access to the parent SDK."""
    def __init__(self, sdk):
        self._sdk = sdk