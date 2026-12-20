package io.github.jsnjack.wristnav

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Units
import io.github.jsnjack.wristnav.route.TravelMode
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the app alive while a walk lasts, so reroute requests from the watch
 * get answered with the screen off. Its notification shows the status and
 * has Stop and Reroute now. The type is connectedDevice: the app serves a
 * paired watch, and it needs no location in the background.
 */
class NavigationService : Service() {
    private val scope = MainScope()
    private val navigator get() = application.navigator

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_navigation), NotificationManager.IMPORTANCE_LOW),
        )
        startForeground(NOTIFICATION_ID, notification(navigator.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        scope.launch {
            navigator.state.collect { state ->
                if (state.phase != Phase.NAVIGATING && state.phase != Phase.FREE) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    manager.notify(NOTIFICATION_ID, notification(state))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> navigator.stop()
            ACTION_REROUTE -> navigator.rerouteNow()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(state: NavState): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        if (state.phase == Phase.FREE) {
            // A free ride has no route to reroute.
            return Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(if (state.mode == TravelMode.CYCLE) R.string.free_ride else R.string.free_walk))
                .setContentText(getString(R.string.notification_free))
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
