package dev.animeshvarma.aetherion.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PluginHubLinksTest {
    @Test
    fun operationsLinkTargetsSdkAvailabilityNotesSection() {
        assertEquals(
            "https://animesh-varma.github.io/Aetherion-SDK/#cat-notes",
            PluginHubLinks.OPERATIONS_URL
        )
        assertEquals("SDK operations status", PluginHubLinks.OPERATIONS_LABEL)
        assertEquals("plugin-hub-sdk-operations", PluginHubLinks.OPERATIONS_CONTENT_DESCRIPTION)
    }
}
