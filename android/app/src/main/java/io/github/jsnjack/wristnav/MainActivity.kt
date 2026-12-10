package io.github.jsnjack.wristnav

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.search.Favourite
import io.github.jsnjack.wristnav.share.SharedText
import io.github.jsnjack.wristnav.ui.MainActions
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.transit.Trip
import io.github.jsnjack.wristnav.ui.MainScreen
import io.github.jsnjack.wristnav.ui.MainUi
import io.github.jsnjack.wristnav.ui.RouteMap
import io.github.jsnjack.wristnav.ui.SettingsScreen
import io.github.jsnjack.wristnav.ui.WristnavTheme

/**
 * The only screen. Google Maps shares land here (SEND text/plain), and so do
 * geo: links; both go straight to planning (docs/sharing.md).
 */
class MainActivity : ComponentActivity() {
    private val navigator by lazy { application.navigator }
    private var afterLocationPermission: (() -> Unit)? = null

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        navigator.refreshHere()
        val action = afterLocationPermission
        afterLocationPermission = null
        // Without permission the navigator reports that it has no start position.
        action?.invoke()
    }

    /** Import GPX: any file, since providers label .gpx files differently; Gpx.parse decides. */
    private val openTrack = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) withLocation { navigator.importTrack(uri) }
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        navigator.sendToWatch()
    }

    private val actions = object : MainActions {
        override fun query(text: String) = navigator.suggest(text)

        override fun search(text: String) = withLocation { navigator.find(text, pickFirst = false) }

        override fun choose(place: Place) = withLocation { navigator.choose(place) }

        override fun pick(point: LatLon) = withLocation { navigator.pick(point) }

        override fun mode(mode: TravelMode) = navigator.setMode(mode)

        override fun transitOptions(options: TransitOptions) = navigator.setTransitOptions(options)

        override fun chooseTrip(trip: Trip) = navigator.chooseTrip(trip)

        override fun backToTrips() = navigator.backToTrips()

        override fun moreTrips(later: Boolean) = navigator.moreTrips(later)

        override fun send() = this@MainActivity.send()

        override fun cancel() = navigator.cancel()

        override fun reroute() = navigator.rerouteNow()

        override fun stop() = navigator.stop()

        override fun replaceWalk() = navigator.replaceWalk()

        override fun keepWalk() = navigator.keepWalk()

        override fun importTrack() = openTrack.launch(arrayOf("*/*"))

        override fun saveFavourite(favourite: Favourite) = navigator.saveFavourite(favourite)

        override fun removeFavourite(favourite: Favourite) = navigator.removeFavourite(favourite)

        override fun settings() {
            showSettings.value = true
        }
    }

    private val showSettings = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && !handle(intent)) {
            // The map starts where the walker is, so ask for the position up front.
            withLocation { }
        }
        setContent {
            WristnavTheme {
                var settingsOpen by showSettings
                if (settingsOpen) {
                    val values by navigator.settings.values.collectAsStateWithLifecycle()
                    val watch by navigator.watch.state.collectAsStateWithLifecycle()
                    BackHandler { settingsOpen = false }
                    SettingsScreen(values, BuildConfig.VERSION_NAME, watch.app, navigator.settings::update) { settingsOpen = false }
                } else {
                    val nav by navigator.state.collectAsStateWithLifecycle()
                    val search by navigator.search.collectAsStateWithLifecycle()
                    val watch by navigator.watch.state.collectAsStateWithLifecycle()
                    val here by navigator.here.collectAsStateWithLifecycle()
                    val values by navigator.settings.values.collectAsStateWithLifecycle()
                    val heldShare by navigator.heldShare.collectAsStateWithLifecycle()
                    val transitWhen by navigator.transitWhen.collectAsStateWithLifecycle()
                    val saved by navigator.saved.collectAsStateWithLifecycle()
                    val ui = MainUi(
                        nav, search, watch, here, values.travelMode,
                        shareDuringWalk = heldShare != null,
                        transit = navigator.transitOptions(values, transitWhen),
                        saved = saved,
                    )
                    MainScreen(ui, actions) { model, padding, onPick ->
                        RouteMap(model, padding, onPick, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        navigator.watch.refresh()
        navigator.refreshHere()
    }

    /** Starts on a shared place, a geo: link or a GPX file; false when the intent has none. */
    private fun handle(intent: Intent?): Boolean {
        val file = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "content" || it.scheme == "file" }
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (file != null) {
            showSettings.value = false
            withLocation { navigator.importTrack(file) }
            return true
        }
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> SharedText.fromShare(
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT),
                intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT),
            )
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        if (text.isNullOrBlank()) return false
        showSettings.value = false
        withLocation { navigator.share(text) }
        return true
    }

    private fun withLocation(action: () -> Unit) {
        if (navigator.hasLocationPermission()) {
            action()
            return
        }
        afterLocationPermission = action
        locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    /** The ongoing notification needs permission; navigation works without it. */
    private fun send() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            navigator.sendToWatch()
        } else {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
