package io.github.jsnjack.wristnav

import android.companion.CompanionDeviceService

/**
 * Android binds this while the linked watch is connected ([WatchCompanion]),
 * which starts the app and keeps it running. Without it a closed app hears
 * nothing from the watch, since only the [Navigator] listens to it.
 */
class WatchCompanionService : CompanionDeviceService() {
    override fun onCreate() {
        super.onCreate()
        AppLog.i("companion: the watch is connected")
        application.navigator.watchNear(true)
    }

    override fun onDestroy() {
        AppLog.i("companion: the watch is gone")
        application.navigator.watchNear(false)
        super.onDestroy()
    }
}
