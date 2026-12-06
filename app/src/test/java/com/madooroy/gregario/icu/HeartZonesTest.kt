package com.madooroy.gregario.icu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.madooroy.gregario.workout.MiniJson

class HeartZonesTest {
    private val z = HeartZones(listOf(118, 140, 155, 167, 185), lthr = 167, max = 185, resting = 42)

    @Test fun `zones by each zone's top`() {
        assertEquals(1, z.zone(100)); assertEquals(1, z.zone(118))
        assertEquals(2, z.zone(119)); assertEquals(2, z.zone(130))
        assertEquals(5, z.zone(185)); assertEquals(5, z.zone(199))   // above the last top: last zone
    }

    @Test fun `percent of max, of reserve and of LTHR`() {
        assertEquals("70% max", z.label(130, HeartZones.Mode.MAX))
        assertEquals("62% HRR", z.label(130, HeartZones.Mode.HRR))   // (130-42)/(185-42)
        assertEquals("78% LTHR", z.label(130, HeartZones.Mode.LTHR))
        assertEquals(HeartZones.Mode.values().toList(), z.modes)
    }

    @Test fun `a percentage the settings can't give is left out of the cycle`() {
        val noMax = z.copy(max = null)
        assertEquals(listOf(HeartZones.Mode.LTHR), noMax.modes)
        assertNull(noMax.label(130, HeartZones.Mode.HRR))
        assertEquals(emptyList<HeartZones.Mode>(), z.copy(max = null, lthr = null).modes)
    }

    @Test fun `saved and read back`() {
        assertEquals(z, HeartZones.decode(z.encode()))
        assertEquals(HeartZones(listOf(118, 140)), HeartZones.decode(HeartZones(listOf(118, 140)).encode()))
        assertNull(HeartZones.decode(null)); assertNull(HeartZones.decode("junk"))
    }

    @Test fun `zones that don't rise or look wrong are refused`() {
        assertNull(HeartZones.of(listOf(140), 167, 185, 42))
        assertNull(HeartZones.of(listOf(140, 130, 150), 167, 185, 42))
        assertEquals(null, HeartZones.of(listOf(118, 140), 167, 400, 42)!!.max)
    }

    @Test fun `bar starts below zone 1 by zone 2's width`() {
        assertEquals(96, z.barLow); assertEquals(185, z.barHigh)
    }

    @Test fun `read from the athlete's ride sport settings and resting heart rate`() {
        val athlete = MiniJson.parse("""{"icu_resting_hr":42,"sportSettings":[
            {"types":["Run"],"hr_zones":[150,160,170,180,190]},
            {"types":["Ride","VirtualRide"],"ftp":323,"hr_zones":[118,140,155,167,185],"lthr":167,"max_hr":185}]}""")
        assertEquals(z, IcuJson.rideHeartZones(athlete))
        assertNull(IcuJson.rideHeartZones(MiniJson.parse("""{"sportSettings":[{"types":["Ride"],"ftp":300}]}""")))
        val (ftp, zones) = IcuApi("k", http = { _, _ -> """{"icu_resting_hr":42,"sportSettings":[{"types":["VirtualRide"],"indoor_ftp":323,"hr_zones":[118,140,155,167,185],"lthr":167,"max_hr":185}]}""" }).rideProfile()
        assertEquals(323, ftp); assertEquals(z, zones)
    }
}
