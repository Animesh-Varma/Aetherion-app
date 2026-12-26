package dev.animeshvarma.aetherion.plugins

internal val ALL_TEST_PERMISSIONS = PluginPermissions(
    actions = listOf("notes.read", "notes.create", "notes.delete", "profile.read"),
    networkDomains = listOf("ws.audioscrobbler.com"),
    storage = true,
    secrets = listOf("api_key")
)
