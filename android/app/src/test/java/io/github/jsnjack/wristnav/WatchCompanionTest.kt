package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.WatchCompanion.Paired
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class WatchCompanionTest {
    private val headphones = Paired("Headphones", "00:00:00:00:00:01")
    private val watch = Paired("Forerunner 255", "00:00:00:00:00:02")
    private val renamed = Paired("Running watch", "00:00:00:00:00:03")

    @Test
    fun findsTheWatchByTheNameInGarminConnect() {
        assertEquals(renamed, WatchCompanion.watchAmong(listOf(headphones, watch, renamed), "running watch"))
    }

    @Test
    fun findsTheOnlyForerunnerWhenTheNameDiffers() {
        assertEquals(watch, WatchCompanion.watchAmong(listOf(headphones, watch), "My watch"))
        assertEquals(watch, WatchCompanion.watchAmong(listOf(headphones, watch), null))
    }

    @Test
    fun leavesTheChoiceToTheWalkerWhenItIsNotClear() {
        val second = Paired("Forerunner 255", "00:00:00:00:00:04")
        assertNull(WatchCompanion.watchAmong(listOf(watch, second), "Forerunner 255"))
        assertNull(WatchCompanion.watchAmong(listOf(headphones), "Forerunner 255"))
        assertNull(WatchCompanion.watchAmong(emptyList(), null))
    }

    @Test
    fun keepsTheAddressOutOfLogs() {
        assertFalse("$watch".contains("00:"))
    }
}
