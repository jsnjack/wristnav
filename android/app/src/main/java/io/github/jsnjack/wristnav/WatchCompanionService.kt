package io.github.jsnjack.wristnav

import android.companion.CompanionDeviceService
import android.util.Log

/**
 * Android binds this while the linked watch is connected ([WatchCompanion]),
 * which starts the app and keeps it running. Without it a closed app hears
 * nothing from the watch, since only the [Navigator] listens to it.
 */
class WatchCompanionService : CompanionDeviceService() {
    override fun onCreate() {
        super.onCreate()
        Log.i(WatchLink.TAG, "companion: the watch is connected")
        application.navigator.watchNear(true)
    }

    override fun onDestroy() {
        Log.i(WatchLink.TAG, "companion: the watch is gone")
        application.navigator.watchNear(false)
        super.onDestroy()
    }
}
