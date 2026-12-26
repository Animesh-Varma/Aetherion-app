package dev.animeshvarma.aetherion.plugins

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoSyncPollingPolicyTest {

    @Test
    fun parsesDropdownMinuteOptionsAndDefaultsToManifestBase() {
        assertNull(AutoSyncPollingPolicy.minutesFromSetting(null))
        assertNull(AutoSyncPollingPolicy.minutesFromSetting(JsonPrimitive("bogus")))
        assertNull(AutoSyncPollingPolicy.minutesFromSetting(JsonPrimitive(5)))
        listOf(1, 5, 10, 15, 30, 60).forEach { minutes ->
            assertEquals(minutes, AutoSyncPollingPolicy.minutesFromSetting(JsonPrimitive("$minutes min")))
            assertEquals(minutes * 60, AutoSyncPollingPolicy.baseSeconds(300, JsonPrimitive("$minutes min")))
        }
        assertEquals(300, AutoSyncPollingPolicy.baseSeconds(300, null))
        assertEquals(300, AutoSyncPollingPolicy.baseSeconds(300, JsonPrimitive("invalid")))
        assertEquals(600, AutoSyncPollingPolicy.baseSeconds(600, null))
    }

    @Test
    fun clampsUnsafePollingValuesTo60Through3600Seconds() {
        assertEquals(60, AutoSyncPollingPolicy.baseSeconds(300, JsonPrimitive("0 min")))
        assertEquals(60, AutoSyncPollingPolicy.baseSeconds(300, JsonPrimitive("1 min")))
        assertEquals(3600, AutoSyncPollingPolicy.baseSeconds(300, JsonPrimitive("999 min")))
        assertEquals(3600, AutoSyncPollingPolicy.baseSeconds(300, JsonPrimitive("60 min")))
        assertEquals(60, AutoSyncPollingPolicy.baseSeconds(0, null))
        assertEquals(3600, AutoSyncPollingPolicy.baseSeconds(99999, null))
    }
}
