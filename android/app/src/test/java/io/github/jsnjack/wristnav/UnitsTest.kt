package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.nav.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class UnitsTest {
    @Test
    fun distancesRoundForReading() {
        assertEquals("80 m", Units.distance(83.0, Locale.ROOT))
        assertEquals("630 m", Units.distance(627.0, Locale.ROOT))
        assertEquals("1.0 km", Units.distance(996.0, Locale.ROOT))
        assertEquals("1,3 km", Units.distance(1290.0, Locale.GERMANY))
    }

    @Test
    fun timerPaceAndSpeedReadAsOnTheWatch() {
        assertEquals("0:00", Units.clock(-3))
        assertEquals("31:04", Units.clock(1864))
        assertEquals("1:02:05", Units.clock(3725))
        assertEquals("13:27", Units.pace(2310.0, 1864))
        assertNull(Units.pace(0.0, 60))
        // Slower than an hour a kilometre: standing, not walking.
        assertNull(Units.pace(10.0, 3600))
        assertEquals("14.9", Units.speed(6200.0, 1500, Locale.ROOT))
        assertEquals("14,9", Units.speed(6200.0, 1500, Locale.GERMANY))
        assertNull(Units.speed(100.0, 0))
    }

    @Test
    fun durationsShowHoursPastAnHour() {
        assertEquals("1 min", Units.duration(10.0))
        assertEquals("16 min", Units.duration(950.0))
        assertEquals("1 h 05 min", Units.duration(3900.0))
    }
}
