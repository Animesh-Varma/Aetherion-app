package dev.animeshvarma.aetherion.plugins

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginAppPickerPersistenceTest {

    private val field = PluginUiField(
        type = "app_picker",
        label = "Music apps",
        persistent = true
    )

    @Test
    fun validatesAndSanitizesSelectedPackageLists() {
        val valid = JsonArray(
            listOf(
                JsonPrimitive("com.google.android.apps.youtube.music"),
                JsonPrimitive("com.spotify.music"),
                JsonPrimitive("com.spotify.music")
            )
        )
        assertTrue(PluginPersistenceCodec.isValidValue(field, valid))
        val sanitized = PluginPersistenceCodec.sanitizePersistedValue(field, valid) as JsonArray
        assertEquals(2, sanitized.size)
        assertEquals(
            listOf("com.google.android.apps.youtube.music", "com.spotify.music"),
            sanitized.map { (it as JsonPrimitive).content }
        )
        assertFalse(PluginPersistenceCodec.isValidValue(field, JsonPrimitive("not-a-list")))
        assertFalse(PluginPersistenceCodec.isValidValue(field, JsonArray(listOf(JsonPrimitive("bad package!")))))
        val mixed = JsonArray(listOf(JsonPrimitive("com.ok.app"), JsonPrimitive("bad/package")))
        assertFalse(PluginPersistenceCodec.isValidValue(field, mixed))
        val cleaned = PluginPersistenceCodec.sanitizePersistedValue(field, mixed) as JsonArray
        assertEquals(listOf("com.ok.app"), cleaned.map { (it as JsonPrimitive).content })
        assertTrue(PluginPersistenceCodec.isPersistable(field))
    }
}
