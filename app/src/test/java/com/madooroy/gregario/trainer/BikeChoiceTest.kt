package com.madooroy.gregario.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeChoiceTest {
    @Test fun `Grupetto is this tablet`() {
        assertEquals("127.0.0.1", BikeChoice.DEFAULT.host)
        assertEquals("Grupetto", BikeChoice.DEFAULT.name)
    }

    @Test fun `SmartSpin2K uses its typed address, trimmed`() {
        assertEquals("192.168.1.57", BikeChoice(BikeChoice.Kind.SS2K, " 192.168.1.57 ").host)
        assertEquals("smartspin2k.local", BikeChoice(BikeChoice.Kind.SS2K, "smartspin2k.local").host)
    }

    @Test fun `SmartSpin2K without a usable address has no host`() {
        assertNull(BikeChoice(BikeChoice.Kind.SS2K, "").host)
        assertNull(BikeChoice(BikeChoice.Kind.SS2K, "192.168.1").host)
        assertTrue(BikeChoice(BikeChoice.Kind.SS2K, "").lookFor.contains("settings"))
    }

    @Test fun `addresses and names`() {
        assertTrue(BikeChoice.validHost("10.0.0.255"))
        assertTrue(BikeChoice.validHost("ss2k"))
        assertFalse(BikeChoice.validHost("192.168.1.300"))
        assertFalse(BikeChoice.validHost("192.168.1"))
        assertFalse(BikeChoice.validHost("http://192.168.1.5"))
        assertFalse(BikeChoice.validHost("192.168.1.5:8081"))
        assertFalse(BikeChoice.validHost("my bike"))
        assertFalse(BikeChoice.validHost("-bad.local"))
    }

    @Test fun `unknown stored kind falls back to Grupetto`() {
        assertEquals(BikeChoice.Kind.GRUPETTO, BikeChoice.Kind.of(null))
        assertEquals(BikeChoice.Kind.GRUPETTO, BikeChoice.Kind.of("wahoo"))
        assertEquals(BikeChoice.Kind.SS2K, BikeChoice.Kind.of("ss2k"))
    }

    @Test fun `SmartSpin2K over Bluetooth rides through Gregario's own bridge on this tablet`() {
        val b = BikeChoice(BikeChoice.Kind.SS2K, "", bluetooth = true)
        assertEquals("127.0.0.1", b.host)
        assertEquals(BleFtmsBridge.PORT, b.port)
        assertTrue(b.viaBluetooth)
        assertTrue(b.holdsAfterDisconnect)                       // the SS2K holds its target whatever the link
        assertEquals(DirConLink.PORT, BikeChoice(BikeChoice.Kind.SS2K, "192.168.1.5").port)
        assertFalse(BikeChoice(BikeChoice.Kind.GRUPETTO, bluetooth = true).viaBluetooth)
        assertEquals(DirConLink.PORT, BikeChoice(BikeChoice.Kind.GRUPETTO, bluetooth = true).port)
    }

    @Test fun `only a SmartSpin2K is picked from a Bluetooth search`() {
        assertTrue(BleFtmsBridge.isSmartSpin("SmartSpin2k"))
        assertTrue(BleFtmsBridge.isSmartSpin("SmartSpin2k-1A2B"))
        assertTrue(BleFtmsBridge.isSmartSpin("SS2K garage"))
        assertFalse(BleFtmsBridge.isSmartSpin("Grupetto"))
        assertFalse(BleFtmsBridge.isSmartSpin("KICKR CORE 1234"))
        assertFalse(BleFtmsBridge.isSmartSpin(null))
    }

    @Test fun `DirCon UUIDs survive the trip through the bridge`() {
        for (u in listOf(BleFtmsBridge.INDOOR_BIKE_DATA, BleFtmsBridge.CONTROL_POINT, BleFtmsBridge.HEART_RATE))
            assertEquals(u, BleFtmsBridge.uuidAt(BleFtmsBridge.uuidBytes(u)))
        assertEquals("00002ad9-0000-1000-8000-00805f9b34fb", BleFtmsBridge.CONTROL_POINT.toString())
    }
}
