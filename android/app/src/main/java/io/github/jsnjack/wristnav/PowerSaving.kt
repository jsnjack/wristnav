package io.github.jsnjack.wristnav

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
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
    private val charge: BatteryManager? = context.getSystemService(BatteryManager::class.java)
    private val power: PowerManager? = context.getSystemService(PowerManager::class.java)
    private val mutableStopsGps = MutableStateFlow(readStopsGps())

    /** Power saving is on and stops the GPS while the screen is off. */
    val stopsGps: StateFlow<Boolean> = mutableStopsGps

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                log(intent.action)
                refresh()
            }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
            // For the log: Android slows apps down with the screen off.
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
            addAction(PowerManager.ACTION_DEVICE_LIGHT_IDLE_MODE_CHANGED)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    }

    private fun log(action: String?) = AppLog.i(
        when (action) {
            Intent.ACTION_SCREEN_ON -> "phone: screen on, ${battery()}"
            Intent.ACTION_SCREEN_OFF -> "phone: screen off, ${battery()}"
            else -> "phone: power saving ${power?.isPowerSaveMode}, idle ${power?.isDeviceIdleMode}, light idle ${power?.isDeviceLightIdleMode}, ${battery()}"
        },
    )

    /** The phone's battery, for the log. */
    fun battery(): String = "battery ${charge?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%, charging ${charge?.isCharging}"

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
