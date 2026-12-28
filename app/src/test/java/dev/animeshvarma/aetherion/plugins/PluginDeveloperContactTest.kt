package dev.animeshvarma.aetherion.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PluginDeveloperContactTest {
    @Test
    fun validatesSimpleContactEmailsAndBuildsMailto() {
        assertEquals("animesh_varma@protonmail.com", PluginDeveloperContact.valid(" animesh_varma@protonmail.com "))
        assertEquals("mailto:animesh_varma@protonmail.com", PluginDeveloperContact.mailto("animesh_varma@protonmail.com"))
        assertNull(PluginDeveloperContact.valid(""))
        assertNull(PluginDeveloperContact.valid("not-an-email"))
        assertNull(PluginDeveloperContact.valid("a@b"))
        assertNull(PluginDeveloperContact.valid("a@b.com\nbad"))
        assertNull(PluginDeveloperContact.valid("a".repeat(250) + "@b.com"))
        assertNull(PluginDeveloperContact.mailto("bad@example"))
    }
}
