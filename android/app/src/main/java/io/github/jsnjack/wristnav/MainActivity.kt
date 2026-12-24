package io.github.jsnjack.wristnav

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.jsnjack.wristnav.history.Journey
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.search.Favourite
import io.github.jsnjack.wristnav.search.SavedRoute
import io.github.jsnjack.wristnav.share.SharedText
import io.github.jsnjack.wristnav.ui.HistoryActions
import io.github.jsnjack.wristnav.ui.HistoryScreen
import io.github.jsnjack.wristnav.ui.JourneyScreen
import io.github.jsnjack.wristnav.ui.MainActions
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.transit.Trip
import io.github.jsnjack.wristnav.ui.MainScreen
import io.github.jsnjack.wristnav.ui.MainUi
import io.github.jsnjack.wristnav.ui.RouteMap
import io.github.jsnjack.wristnav.ui.SavedRoutesActions
import io.github.jsnjack.wristnav.ui.SavedRoutesScreen
import io.github.jsnjack.wristnav.ui.SettingsScreen
import io.github.jsnjack.wristnav.ui.WristnavTheme
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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

    // Settings, "Phone GPS": each step that succeeds asks for the next one missing.
    private val phoneGpsPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        navigator.refreshTakesOver()
        when {
            granted[Manifest.permission.ACCESS_FINE_LOCATION] != false && granted.values.any { it } -> setUpPhoneGps()
            // Android no longer asks after two refusals; its settings page still can.
            granted.isNotEmpty() && granted.keys.none(::shouldShowRequestPermissionRationale) ->
                startActivity(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    /** Android's own dialog about the watch; its answer comes through WatchCompanion.link. */
    private val linkWatch = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }

    /** Asks for the first thing still missing for the phone's GPS to take over by itself. */
    private fun setUpPhoneGps() {
        val companion = navigator.companion
        val location = Manifest.permission.ACCESS_FINE_LOCATION
        when {
            !companion.linked && !companion.canSeePaired() -> phoneGpsPermission.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
            !companion.linked -> chooseWatch()
            checkSelfPermission(location) != PackageManager.PERMISSION_GRANTED ->
                phoneGpsPermission.launch(arrayOf(location, Manifest.permission.ACCESS_COARSE_LOCATION))
            !navigator.phoneGpsTakesOver.value -> phoneGpsPermission.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
        }
    }

    private fun chooseWatch() {
        val paired = navigator.companion.paired()
        val watch = WatchCompanion.watchAmong(paired, navigator.watch.state.value.deviceName)
        when {
            watch != null -> link(watch)
            paired.isEmpty() -> Toast.makeText(this, R.string.phone_gps_no_watch, Toast.LENGTH_LONG).show()
            else -> AlertDialog.Builder(this)
                .setTitle(R.string.phone_gps_choose)
                .setItems(paired.map { it.name }.toTypedArray()) { _, i -> link(paired[i]) }
                .show()
        }
    }

    private fun link(watch: WatchCompanion.Paired) {
        navigator.companion.link(
            watch.address,
            onAsk = { linkWatch.launch(IntentSenderRequest.Builder(it).build()) },
            onDone = { linked ->
                navigator.refreshTakesOver()
                if (linked) setUpPhoneGps() else Toast.makeText(this, R.string.phone_gps_not_linked, Toast.LENGTH_LONG).show()
            },
        )
    }

    private val actions = object : MainActions {
        override fun query(text: String, start: Boolean) = navigator.suggest(text, start)

        override fun search(text: String) = withLocation { navigator.find(text, pickFirst = false) }

        // A start the walker names needs no position.
        override fun searchStart(text: String) = navigator.findStart(text)

        override fun startFrom(place: Place?) = if (place == null) withLocation { navigator.startFrom(null) } else navigator.startFrom(place)

        override fun pickStart(point: LatLon) = navigator.pickStart(point)

        override fun choose(place: Place) = withLocation { navigator.choose(place) }

        override fun pick(point: LatLon) = withLocation { navigator.pick(point) }

        override fun mode(mode: TravelMode) = navigator.setMode(mode)

        override fun transitOptions(options: TransitOptions) = navigator.setTransitOptions(options)

        override fun chooseTrip(trip: Trip) = navigator.chooseTrip(trip)

        override fun backToTrips() = navigator.backToTrips()

        override fun moreTrips(later: Boolean) = navigator.moreTrips(later)

        override fun send() = this@MainActivity.send()

        override fun sendFromHere(viaStart: Boolean) = navigator.sendFromHere(viaStart)

        override fun cancelSending() = navigator.cancelSending()

        override fun skipStart() = navigator.skipStart()

        override fun saveRoute(route: SavedRoute) = navigator.saveRoute(route)

        override fun removeRoute(route: SavedRoute) = navigator.removeRoute(route)

        override fun savedRoutes() {
            showRoutes.value = true
        }

        override fun cancel() = navigator.cancel()

        override fun reroute() = navigator.rerouteNow()

        override fun stop() = navigator.stop()

        override fun startFree() = navigator.startFree()

        override fun replaceWalk() = navigator.replaceWalk()

        override fun keepWalk() = navigator.keepWalk()

        override fun importTrack() = openTrack.launch(arrayOf("*/*"))

        override fun saveFavourite(favourite: Favourite) = navigator.saveFavourite(favourite)

        override fun removeFavourite(favourite: Favourite) = navigator.removeFavourite(favourite)

        override fun settings() {
            showSettings.value = true
        }

        override fun history() {
            showHistory.value = true
        }

        override fun changeToWalk() = navigator.changeEndedToWalk()

        override fun changeToRun(journey: Journey) = navigator.changeRun(journey, true)
    }

    private val routesActions = object : SavedRoutesActions {
        override fun back() {
            showRoutes.value = false
        }

        override fun open(route: SavedRoute) {
            showRoutes.value = false
            if (route.from == null) withLocation { navigator.openRoute(route) } else navigator.openRoute(route)
        }

        override fun rename(route: SavedRoute, name: String) = navigator.renameRoute(route, name)

        override fun remove(route: SavedRoute) = navigator.removeRoute(route)
    }

    private val historyActions = object : HistoryActions {
        override suspend fun diagnostics(start: Instant) = navigator.rideDiagnostics(start)

        override fun back() {
            if (openJourney.value != null) openJourney.value = null else showHistory.value = false
        }

        override fun open(journey: Journey) {
            openJourney.value = journey.id
        }

        override fun rename(journey: Journey, title: String) = navigator.renameJourney(journey, title)

        override fun delete(journey: Journey) {
            openJourney.value = null
            navigator.deleteJourney(journey)
        }

        override fun changeMode(journey: Journey, mode: TravelMode) = navigator.changeMode(journey, mode)

        override fun changeRun(journey: Journey, run: Boolean) = navigator.changeRun(journey, run)

        override fun deleteAll() = navigator.deleteHistory()

        override fun goThere(journey: Journey) = leaveHistory { navigator.goThere(journey) }

        override fun sameWay(journey: Journey) = leaveHistory { navigator.sameWay(journey) }

        override fun gpx(journey: Journey) {
            lifecycleScope.launch {
                val uri = navigator.gpx(journey) ?: return@launch
                val send = Intent(Intent.ACTION_SEND)
                    .setType("application/gpx+xml")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(send, null))
            }
        }
    }

    /** Back to the map, then plans from the walker's position. */
    private fun leaveHistory(action: () -> Unit) {
        openJourney.value = null
        showHistory.value = false
        withLocation(action)
    }

    private val showSettings = mutableStateOf(false)
    private val showHistory = mutableStateOf(false)
    private val showRoutes = mutableStateOf(false)

    /** The journey open in History, by id, so it closes when deleted. */
    private val openJourney = mutableStateOf<Long?>(null)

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
                val historyOpen by showHistory
                val routesOpen by showRoutes
                val journeyId by openJourney
                if (historyOpen && !settingsOpen) {
                    val journeys by navigator.journeys.collectAsStateWithLifecycle()
                    BackHandler { historyActions.back() }
                    val zone = ZoneId.systemDefault()
                    val journey = journeys.firstOrNull { it.id == journeyId }
                    // The list keeps its filter and scroll position while a journey is open.
                    val saved = rememberSaveableStateHolder()
                    if (journey != null) {
                        JourneyScreen(journey, zone, historyActions) { model, padding ->
                            RouteMap(model, padding, null, Modifier.fillMaxSize())
                        }
                    } else {
                        saved.SaveableStateProvider("history") {
                            HistoryScreen(journeys, LocalDate.now(zone), zone, historyActions, navigator.sketches) { model, padding ->
                                RouteMap(model, padding, null, Modifier.fillMaxSize())
                            }
                        }
                    }
                } else if (settingsOpen) {
                    val values by navigator.settings.values.collectAsStateWithLifecycle()
                    val watch by navigator.watch.state.collectAsStateWithLifecycle()
                    BackHandler { settingsOpen = false }
                    val takesOver by navigator.phoneGpsTakesOver.collectAsStateWithLifecycle()
                    SettingsScreen(
                        values, BuildConfig.VERSION_NAME, watch.app,
                        phoneGpsReady = takesOver,
                        allTheTime = packageManager.backgroundPermissionOptionLabel.toString(),
                        onPhoneGps = ::setUpPhoneGps,
                        onChange = navigator.settings::update,
                    ) { settingsOpen = false }
                } else if (routesOpen) {
                    val saved by navigator.saved.collectAsStateWithLifecycle()
                    BackHandler { routesActions.back() }
                    SavedRoutesScreen(saved.routes, routesActions)
                } else {
                    val nav by navigator.state.collectAsStateWithLifecycle()
                    val search by navigator.search.collectAsStateWithLifecycle()
                    val watch by navigator.watch.state.collectAsStateWithLifecycle()
                    val here by navigator.here.collectAsStateWithLifecycle()
                    val values by navigator.settings.values.collectAsStateWithLifecycle()
                    val heldShare by navigator.heldShare.collectAsStateWithLifecycle()
                    val transitWhen by navigator.transitWhen.collectAsStateWithLifecycle()
                    val saved by navigator.saved.collectAsStateWithLifecycle()
                    val journeys by navigator.journeys.collectAsStateWithLifecycle()
                    val sending by navigator.sending.collectAsStateWithLifecycle()
                    val times by navigator.times.collectAsStateWithLifecycle()
                    val powerSaving by navigator.powerSavingStopsGps.collectAsStateWithLifecycle()
                    val ui = MainUi(
                        nav, search, watch, here, values.travelMode,
                        shareDuringWalk = heldShare != null,
                        transit = navigator.transitOptions(values, transitWhen),
                        saved = saved,
                        lastJourney = journeys.firstOrNull(),
                        sending = sending,
                        times = times,
                        powerSaving = powerSaving,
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

    override fun onStart() {
        super.onStart()
        navigator.shown()
    }

    override fun onStop() {
        navigator.hidden()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        navigator.watch.refresh()
        navigator.refreshHere()
        navigator.resumed()
    }

    /** Starts on a shared place, a geo: link or a GPX file; false when the intent has none. */
    private fun handle(intent: Intent?): Boolean {
        val file = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "content" || it.scheme == "file" }
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (file != null) {
            closeScreens()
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
        closeScreens()
        withLocation { navigator.share(text) }
        return true
    }

    /** A share or a file goes to the map, from Settings, History or the saved routes too. */
    private fun closeScreens() {
        showRoutes.value = false
        showSettings.value = false
        showHistory.value = false
        openJourney.value = null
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
