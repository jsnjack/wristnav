package io.github.jsnjack.wristnav

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Units
import io.github.jsnjack.wristnav.route.TravelMode
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps the app alive while a walk lasts, so reroute requests from the watch
 * get answered with the screen off. Its notification shows the status and
 * has Stop and Reroute now. The type is connectedDevice, since the app serves
 * a paired watch, and location, for a watch whose own GPS has no fix
 * (nav.PhoneGps); it also runs while only that is needed.
 */
class NavigationService : Service() {
    private val scope = MainScope()
    private val navigator get() = application.navigator

    override fun onCreate() {
        super.onCreate()
        AppLog.i("service: started")
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_navigation), NotificationManager.IMPORTANCE_LOW),
        )
        enterForeground()
        scope.launch {
            combine(navigator.state, navigator.phoneGpsRunning, navigator.powerSavingStopsGps) { state, _, _ -> state }.collect { state ->
                if (!navigator.needsService) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    manager.notify(NOTIFICATION_ID, notification(state))
                }
            }
        }
    }

    /**
     * With the location type, so the phone's GPS can stand in for the
     * watch's with the screen off. Android grants that while the app is on
     * the screen, or at any time once the walker set up phone GPS in Settings;
     * otherwise the service runs without it.
     */
    private fun enterForeground() {
        val notification = notification(navigator.state.value)
        val connected = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            try {
                startForeground(NOTIFICATION_ID, notification, connected or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                navigator.serviceHasLocation = true
                return
            } catch (e: SecurityException) {
                AppLog.w("service: without the phone's GPS, the app is not on the screen")
                startForeground(NOTIFICATION_ID, notification, connected)
                navigator.serviceRefused()
                return
            }
        }
        startForeground(NOTIFICATION_ID, notification, connected)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == null && !navigator.serviceHasLocation) enterForeground()
        when (intent?.action) {
            ACTION_STOP -> navigator.stop()
            ACTION_REROUTE -> navigator.rerouteNow()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        AppLog.i("service: ended")
        scope.cancel()
        navigator.serviceHasLocation = false
        super.onDestroy()
    }

    private fun notification(state: NavState): Notification {
        // Whatever the walk, first what the walker can change: the watch waits for this phone's GPS.
        val saving = getString(R.string.notification_power_saving)
            .takeIf { navigator.phoneGpsRunning.value && navigator.powerSavingStopsGps.value }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        if (state.phase != Phase.NAVIGATING && state.phase != Phase.FREE) {
            // A ride started on the watch, which has no GPS for now.
            return Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.notification_phone_gps_title))
                .setContentText(saving ?: getString(R.string.notification_phone_gps))
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_NAVIGATION)
                .build()
        }
        if (state.phase == Phase.FREE) {
            // A free ride has no route to reroute.
            return Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(if (state.mode == TravelMode.CYCLE) R.string.free_ride else R.string.free_walk))
                .setContentText(saving ?: getString(R.string.notification_free))
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_NAVIGATION)
                .addAction(action(ACTION_STOP, R.string.action_stop))
                .build()
        }
        val name = state.place?.name.orEmpty()
        // The length of the route as planned: the phone does not follow the
        // walk, so it cannot count down what is left.
        val length = state.route?.let { Units.distance(it.distanceMetres) }.orEmpty()
        val text = when {
            saving != null -> saving
            state.problem != null -> getString(R.string.notification_problem)
            state.reroutes > 0 -> resources.getQuantityString(R.plurals.notification_rerouted, state.reroutes, state.reroutes, length)
            else -> getString(R.string.notification_on_watch, length)
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title, name))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .addAction(action(ACTION_STOP, R.string.action_stop))
            .addAction(action(ACTION_REROUTE, R.string.action_reroute_now))
            .build()
    }

    private fun action(name: String, label: Int): Notification.Action {
        val intent = PendingIntent.getService(
            this, name.hashCode(), Intent(this, NavigationService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(null, getString(label), intent).build()
    }

    private companion object {
        const val CHANNEL = "navigation"
        const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "io.github.jsnjack.wristnav.STOP"
        const val ACTION_REROUTE = "io.github.jsnjack.wristnav.REROUTE"
    }
}
