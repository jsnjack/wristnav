package io.github.jsnjack.wristnav

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Whether the phone's power saving keeps its GPS off while the screen is
 * off, so that it cannot stand in for the watch's (docs/navigation.md, "The
 * phone's GPS"). On 24 December 2026 a Samsung routine switched power saving
 * on at midnight, in the middle of a ride. One per process, so its receiver
 * stays registered.
 */
class PowerSaving(context: Context) {
    private val power: PowerManager? = context.getSystemService(PowerManager::class.java)
    private val mutableStopsGps = MutableStateFlow(readStopsGps())

    /** Power saving is on and stops the GPS while the screen is off. */
    val stopsGps: StateFlow<Boolean> = mutableStopsGps

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), Context.RECEIVER_NOT_EXPORTED)
    }

    /** Reads it again, for a change whose broadcast came late or not at all. */
    fun refresh() {
        mutableStopsGps.value = readStopsGps()
    }

    private fun readStopsGps(): Boolean = stopsGps(power?.locationPowerSaveMode ?: PowerManager.LOCATION_MODE_NO_CHANGE)

    companion object {
        /** FOREGROUND_ONLY leaves the app its GPS, since NavigationService runs in the foreground. */
        fun stopsGps(locationMode: Int): Boolean = when (locationMode) {
            PowerManager.LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF,
            PowerManager.LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF,
            PowerManager.LOCATION_MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF,
            -> true
            else -> false
        }
    }
}
