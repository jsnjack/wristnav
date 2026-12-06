package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.nav.Units
import org.junit.Assert.assertEquals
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
    fun durationsShowHoursPastAnHour() {
        assertEquals("1 min", Units.duration(10.0))
        assertEquals("16 min", Units.duration(950.0))
        assertEquals("1 h 05 min", Units.duration(3900.0))
    }
}
