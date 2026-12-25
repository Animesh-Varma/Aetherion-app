package dev.animeshvarma.aetherion.util

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceProfileAndConstantsTest {

    @Test
    fun v460ConstantsAndUserAgentMatchCapturedShape() {
        assertEquals("460.0.0.45.74", Constants.IG_VERSION)
        assertEquals("386614055", Constants.IG_VERSION_CODE)
        assertEquals("1144793459", Constants.IG_UA_BUILD)
        assertEquals("3brTv10i", Constants.X_IG_CAPABILITIES)
        assertEquals(
            "0f17aad0ab9ebf2e5ec66e1c2c92a45cf3966d5604cf15636c0826d23c1b500f",
            Constants.BLOKS_VERSION
        )
        assertEquals(
            "active=0;dcc=0;mit=0;alw=0;level=none;mode=0",
            Constants.TASOS_DCC_IDLE_BASELINE
        )
        assertEquals(44, Constants.TASOS_DCC_IDLE_BASELINE.length)

        val ua = DeviceProfile.formatUserAgent(
            versionName = "1.2.3.4.5",
            sdk = 30,
            release = "11",
            dpi = "420dpi",
            resolution = "720x1280",
            manufacturer = "example",
            model = "MODEL_A",
            device = "DEVICE_B",
            board = "hardware_c",
            locale = "en_US",
            uaBuild = "123456"
        )
        assertEquals(
            "Instagram 1.2.3.4.5 Android (30/11; 420dpi; 720x1280; example; MODEL_A; DEVICE_B; hardware_c; en_US; 123456)",
            ua
        )
    }
}
