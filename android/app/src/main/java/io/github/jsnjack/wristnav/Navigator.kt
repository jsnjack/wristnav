package io.github.jsnjack.wristnav

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import io.github.jsnjack.wristnav.explore.Surroundings
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.history.Estimate
import io.github.jsnjack.wristnav.history.FileJourneyStore
import io.github.jsnjack.wristnav.history.FreeNames
import io.github.jsnjack.wristnav.history.HistoryBook
import io.github.jsnjack.wristnav.history.HistoryRecorder
import io.github.jsnjack.wristnav.history.Journey
import io.github.jsnjack.wristnav.history.OwnSpeeds
import io.github.jsnjack.wristnav.nav.FeelLog
import io.github.jsnjack.wristnav.nav.GpsLog
import io.github.jsnjack.wristnav.nav.ModePlans
import io.github.jsnjack.wristnav.nav.ModeTimes
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.NavigationSession
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.PhoneGps
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.net.UrlConnectionHttp
import io.github.jsnjack.wristnav.route.BRouterRouter
import io.github.jsnjack.wristnav.route.FallbackRouter
import io.github.jsnjack.wristnav.route.OsrmRouter
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.ValhallaRouter
import io.github.jsnjack.wristnav.search.NominatimSearch
import io.github.jsnjack.wristnav.search.PhotonSearch
import io.github.jsnjack.wristnav.search.Favourite
import io.github.jsnjack.wristnav.search.PlaceFinder
import io.github.jsnjack.wristnav.search.SavedPlaces
import io.github.jsnjack.wristnav.search.SavedRoute
import io.github.jsnjack.wristnav.share.LinkResolver
import io.github.jsnjack.wristnav.share.PlaceInput
import io.github.jsnjack.wristnav.share.SharedText
import io.github.jsnjack.wristnav.streets.StreetsException
import io.github.jsnjack.wristnav.streets.TileStreets
import io.github.jsnjack.wristnav.track.Gpx
import io.github.jsnjack.wristnav.track.Track
import io.github.jsnjack.wristnav.track.TrackException
import io.github.jsnjack.wristnav.transit.LineTimes
import io.github.jsnjack.wristnav.transit.LivePlatforms
import io.github.jsnjack.wristnav.transit.OpenOv
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.transit.TransitWhen
import io.github.jsnjack.wristnav.transit.TransitousPlanner
import io.github.jsnjack.wristnav.transit.Trip
import io.github.jsnjack.wristnav.ui.Sketches
import io.github.jsnjack.wristnav.ui.TileSketches
import kotlinx.coroutines.CompletableDeferred
import io.github.jsnjack.wristnav.watch.RideDiagnostics
import io.github.jsnjack.wristnav.watch.WatchMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Locale

/** Problems finding the destination or the start, before a route exists. */
enum class SearchProblem { NOT_FOUND, NO_LOCATION, SEARCH_FAILED, SUGGESTIONS_DOWN, LINK_FAILED, NO_TRACK }

/** Something shared or opened during a walk, held until the walker decides (Navigator.heldShare). */
sealed interface Shared {
    /** A place's text or a link. */
    data class Text(val text: String) : Shared

    /** A track from a GPX file, or the way walked again from History. */
    data class File(val track: Track) : Shared

    /** A place known already: History's Go there, or a saved route with its start ([from], null for here). */
    data class Destination(val place: Place, val from: Place? = null) : Shared
}

/** Send to watch for a route with a start the walker chose ([Navigator.sendToWatch]). */
sealed interface Sending {
    /** The phone's position, or the way from it, is on its way. */
    data object Busy : Sending

    /** The walker is [here], [metres] from the start, and must say where to go first. */
    data class Away(val metres: Double, val here: LatLon) : Sending
}

/**
 * The search box: places that match what is typed, and the work of turning a
 * share or a typed link into a destination ([busy]).
 */
data class SearchState(
    val busy: Boolean = false,
    val suggesting: Boolean = false,
    val suggestions: List<Place> = emptyList(),
    val problem: SearchProblem? = null,
    /** The point being looked up or planned, for the map's pin before the route exists. */
    val pin: LatLon? = null,
)

/**
 * Connects the screens, the watch link and the navigation session; one per
 * process ([WristnavApplication]). Every service it uses is free and needs
 * no key (docs/routing.md, docs/sharing.md).
 */
class Navigator(private val context: Context) {
    val settings = Settings(context)
    private val savedStore = SavedPlaceStore(context)
    val watch = WatchLink(context)
    private val scope = MainScope()
    // The public services ask for a User-Agent that says who calls them.
    private val userAgent = "Wristnav/${BuildConfig.VERSION_NAME} (Android; +https://github.com/jsnjack/wristnav)"
    private val http = UrlConnectionHttp(userAgent, readTimeoutMs = 30_000, log = AppLog::i)

    // Photon took 3 to 5 s a request in December 2026; longer silence means
    // it is down and the next service should answer instead. Suggestions do
    // not wait for it: the phone's geocoder answers them meanwhile.
    private val searchHttp = UrlConnectionHttp(userAgent, connectTimeoutMs = SEARCH_TIMEOUT_MS, readTimeoutMs = SEARCH_TIMEOUT_MS, log = AppLog::i)
    private val location = PhoneLocation(context)
    private val photon = PhotonSearch(searchHttp)
    private val geocoder = PlaceSearch(context)
    private val places = PlaceFinder(photon, NominatimSearch(searchHttp), geocoder::search)
    private val resolver = LinkResolver(http)
    private val brouter = BRouterRouter(http, scope, { settings.brouterProfile }, { settings.brouterProfile = it })
    private val routers = mapOf(
        Provider.BROUTER to brouter,
        Provider.VALHALLA to ValhallaRouter(http),
        Provider.OSRM to OsrmRouter(http),
    )
    private val mutableWhen = MutableStateFlow(TransitWhen())
    /** Diagnostic events stay outside the backed-up History directory. */
    private val gpsLog = GpsLog(
        { context.getExternalFilesDir(null)?.let { File(it, GpsLog.NAME) } }, scope,
        warning = { AppLog.w(it) },
    )

    private val history = HistoryBook(FileJourneyStore(File(context.filesDir, "history")))
    /** The walker's own speeds from History, which time new walks and rides (Estimate.speeds). */
    private val speeds = MutableStateFlow(OwnSpeeds())

    /** When public transport is planned for; back to now when the app starts again. */
    val transitWhen: StateFlow<TransitWhen> = mutableWhen

    private val plans = ModePlans(
        router = FallbackRouter(log = AppLog::i) { settings.values.value.routeOrder.map(routers::getValue) },
        transit = TransitousPlanner(http),
        // The two that answer within 0.2 s, and first the one that does not plan the route.
        quick = FallbackRouter(log = AppLog::i) {
            listOf(Provider.OSRM, Provider.VALHALLA).sortedBy { it == settings.values.value.routeOrder.first() }.map(routers::getValue)
        },
        scope = scope,
        speed = { speeds.value.of(it) },
        clock = SystemClock::elapsedRealtime,
        log = { AppLog.i(it) },
        servers = { settings.values.value.routeOrder },
    )

    private val tiles = TileStreets(http)

    /** What is around a free ride's rider, from the same tiles; also the areas that name free rides in History. */
    private val explorer = Surroundings(tiles)

    private val freeNames = FreeNames(
        places = { savedStore.saved.value },
        area = { p ->
            try {
                explorer.here(p, null, walking = false).area
            } catch (_: StreetsException) {
                null
            }
        },
        words = FreeNames.Words(
            home = context.getString(R.string.fav_home),
            work = context.getString(R.string.fav_work),
            between = context.getString(R.string.history_name_between),
            to = context.getString(R.string.history_name_to),
            from = context.getString(R.string.history_name_from),
            loop = context.getString(R.string.history_name_loop),
            within = context.getString(R.string.history_name_within),
        ),
    )

    /** The map sketches behind the journeys in History's list, from the same tiles. */
    val sketches: Sketches = TileSketches(tiles, File(context.cacheDir, "sketches"))

    private val feelLog = FeelLog(
        { context.getExternalFilesDir(null)?.let { File(it, FeelLog.NAME) } }, scope,
        warning = { AppLog.w(it) },
    )

    /** One write at a time, so the last one stays. */
    private val lineTimesIo = Dispatchers.IO.limitedParallelism(1)
    private val lineTimesFile = File(context.filesDir, "line-times.txt")
    private val lineTimes = LineTimes(runCatching { lineTimesFile.readText() }.getOrDefault("")) { text ->
        scope.launch(lineTimesIo) {
            runCatching { lineTimesFile.writeText(text) }.onFailure { AppLog.w("line times not kept (${it.javaClass.simpleName})") }
        }
    }

    private val session = NavigationSession(
        router = plans,
        streetSource = tiles,
        watch = watch,
        scope = scope,
        nextId = settings::nextId,
        config = { mode -> settings.values.value.session(mode, speeds.value.of(mode)) },
        log = { AppLog.i(it) },
        logPosition = AppLog::position,
        clock = SystemClock::elapsedRealtime,
        transit = plans,
        history = HistoryRecorder(history, scope, freeNames, gpsLog::walk) { AppLog.i(it) },
        explorer = explorer,
        lineTimes = lineTimes,
        platforms = LivePlatforms(OpenOv(http), SystemClock::elapsedRealtime) { AppLog.i(it) },
    )

    /** The app is on the screen ([shown], [hidden]). */
    private var onScreen = false

    /** [NavigationService] runs with Android's location type, so the phone's GPS works with the screen off. */
    var serviceHasLocation = false

    /** The watch as this app's companion device. */
    val companion = WatchCompanion(context)

    /** The linked watch is connected, so Android keeps the app running ([watchNear]). */
    private var watchIsNear = false
    private val mutableTakesOver = MutableStateFlow(false)

    /**
     * The phone's GPS takes over from the watch's without the app being
     * opened: the watch is linked and location is allowed all the time.
     */
    val phoneGpsTakesOver: StateFlow<Boolean> = mutableTakesOver

    /** Local diagnostic detail for a single watch recording. */
    suspend fun rideDiagnostics(start: Instant): String = gpsLog.detail(start)

    private val powerSaving = PowerSaving(context)

    /** The phone's power saving keeps its GPS off while the screen is off, so it cannot help the watch. */
    val powerSavingStopsGps: StateFlow<Boolean> = powerSaving.stopsGps

    private val phoneGps = PhoneGps(
        watch = watch,
        scope = scope,
        allowed = { location.hasExactPermission() && (onScreen || serviceHasLocation || (takesOver() && !serviceRefused)) },
        fixes = location::fixes,
        powerSaving = { powerSaving.stopsGps.value },
        clock = SystemClock::elapsedRealtime,
        log = {
            AppLog.i(it)
            gpsLog.line(it)
        },
    )

    /** The phone's GPS runs for the watch. */
    val phoneGpsRunning: StateFlow<Boolean> = phoneGps.running
    private val mutableSearch = MutableStateFlow(SearchState())
    private val mutableHere = MutableStateFlow<LatLon?>(null)
    private val mutableHeldShare = MutableStateFlow<Shared?>(null)
    private val mutableSending = MutableStateFlow<Sending?>(null)
    /** The last track opened, planned again when the walker switches between walk and cycle. */
    private var lastTrack: Track? = null
    private var job: Job? = null
    private var suggestJob: Job? = null
    private var fixJob: Job? = null
    private var sendJob: Job? = null
    /** Android refused the service that keeps the app running ([keepRunning]). */
    private var serviceRefused = false
    /** When the current search began, for the timing log; 0 when none is under way. */
    private var findStartedMs = 0L

    val state: StateFlow<NavState> = session.state

    /** How long the way to the place on the screen takes by each mode, for the switch. */
    val times: StateFlow<ModeTimes> = plans.times
    val search: StateFlow<SearchState> = mutableSearch

    /** The walker's favourites and recent destinations, which answer a search at once, and the saved routes. */
    val saved: StateFlow<SavedPlaces> = savedStore.saved

    /** The phone's last known position: the map's centre and the distances to places. */
    val here: StateFlow<LatLon?> = mutableHere

    /**
     * A place shared or a track opened during a walk, held until the walker
     * says whether it replaces the walk ([replaceWalk]) or not ([keepWalk]);
     * null otherwise.
     */
    val heldShare: StateFlow<Shared?> = mutableHeldShare

    /** Where Send to watch is for a route with a chosen start; null when nothing waits. */
    val sending: StateFlow<Sending?> = mutableSending

    /** Every walk, ride and trip sent to the watch, newest first (docs/navigation.md, "History"). */
    val journeys: StateFlow<List<Journey>> = history.journeys

    init {
        brouter.uploadRideProfile()
        scope.launch {
            history.load()
            history.journeys.value.flatMap { it.routeIds }.maxOrNull()?.let(settings::continueIdsAfter)
            nameFreeJourneys()
        }
        scope.launch {
            history.journeys.map(Estimate::speeds).flowOn(Dispatchers.Default).distinctUntilChanged().collect {
                speeds.value = it
                AppLog.i(Estimate.line(it))
            }
        }
        watch.diagnostic = { gpsLog.line(it) }
        scope.launch {
            watch.state.map { it.status }.distinctUntilChanged().collect {
                AppLog.i("link: the watch is $it")
                gpsLog.line("link: $it")
            }
        }
        watch.onMessage = { message ->
            if (message is WatchMessage.PhoneGps) {
                powerSaving.refresh()
                watch.reportBackup()
                val reason = RideDiagnostics.cause(message.cause)
                val event = if (message.wanted) "asked, losses ${message.losses ?: "?"}, $reason" else "stop"
                gpsLog.line("backup: $event, recording ${message.recording ?: "?"}, phone ${GpsLog.PHONE_BUILD}, " +
                    "power restriction ${powerSaving.stopsGps.value}, precise ${location.hasExactPermission()}, " +
                    "provider ${location.providerEnabled()}, service $serviceHasLocation, visible $onScreen", message.recording)
                phoneGps.asked(message.wanted)
            } else if (message is WatchMessage.Feel) {
                feelLog.add(message)
            } else if (message is WatchMessage.Log) {
                message.lines.forEach { (at, text) -> AppLog.watch(at, text) }
            } else {
                scope.launch { session.onWatchMessage(message) }
            }
        }
        // A ride started on the watch has no service yet.
        scope.launch {
            phoneGpsRunning.collect {
                if (!it) watch.reportBackup()
                watch.keepConnected = needsService || watchIsNear
                if (it) keepRunning()
            }
        }
        scope.launch { powerSaving.stopsGps.collect { phoneGps.powerSavingChanged() } }
        scope.launch { settings.values.collect { AppLog.i("settings: $it") } }
        scope.launch {
            state.map { Triple(it.phase, it.problem, it.streets) }.distinctUntilChanged().collect { (phase, problem, streets) ->
                AppLog.i("state: $phase, problem ${problem ?: "none"}, streets $streets, ${powerSaving.battery()}")
            }
        }
        refreshTakesOver()
        watch.start()
        scope.launch {
            state.collect { now ->
                // During a walk the link to the watch mends itself (WatchLink.keepConnected).
                watch.keepConnected = needsService || watchIsNear
                // A plan that left the screen has nothing to send.
                if (now.phase != Phase.PREVIEW && mutableSending.value != null) {
                    sendJob?.cancel()
                    mutableSending.value = null
                }
                // A walk that ends while a share waits has nothing left to replace.
                val held = mutableHeldShare.value
                if (held != null && now.phase != Phase.NAVIGATING) {
                    mutableHeldShare.value = null
                    start(held)
                }
            }
        }
    }

    /** What the walker chose on the phone, for the log: never what they typed or where it is. */
    private fun tap(what: String) = AppLog.i("tap: $what")

    fun hasLocationPermission() = location.hasPermission()

    /**
     * Takes the last known position at once; without one, asks for a fix in
     * the background, since search needs it to look near the walker.
     */
    fun refreshHere() {
        val known = location.lastKnown()
        if (known != null) {
            mutableHere.value = known
            return
        }
        if (fixJob?.isActive == true || !location.hasPermission()) return
        fixJob = scope.launch { location.current()?.let { mutableHere.value = it } }
    }

    /**
     * Suggests places for the text typed so far, once typing pauses. Links and
     * coordinates get no suggestions: they are a destination by themselves.
     * For a [start], the places near the destination come first.
     */
    fun suggest(text: String, start: Boolean = false) {
        suggestJob?.cancel()
        val query = text.trim()
        if (query.length < MIN_QUERY || SharedText.parse(query) !is PlaceInput.Query) {
            mutableSearch.update { it.copy(suggesting = false, suggestions = emptyList(), problem = null) }
            return
        }
        // The suggestions for the text before that still match stay on the
        // screen until Photon answers, which can take seconds.
        mutableSearch.update { state ->
            state.copy(suggestions = state.suggestions.filter { PhotonSearch.matches(query, it.name + " " + it.address.orEmpty()) })
        }
        suggestJob = scope.launch {
            delay(TYPING_PAUSE_MS)
            mutableSearch.update { it.copy(suggesting = true) }
            val askedMs = SystemClock.elapsedRealtime()
            val near = if (start) nearDestination() else near()
            // The phone's geocoder usually answers within a second, Photon in two
            // or three: the geocoder's places show until Photon's replace them,
            // and stay when Photon finds nothing, as for a misspelt name. While
            // Photon rests, PlaceFinder asks the geocoder itself.
            var quick = emptyList<Place>()
            var photonAnswered = false
            val resting = places.photonResting
            val race = if (resting) {
                null
            } else {
                launch {
                    val found = try {
                        geocoder.search(query, near)
                    } catch (e: IOException) {
                        return@launch
                    }
                    if (photonAnswered || found.isEmpty()) return@launch
                    quick = found
                    logSearch("from the phone's geocoder", found.size, askedMs)
                    mutableSearch.update { it.copy(suggestions = found, problem = null) }
                }
            }
            try {
                val found = places.suggest(query, near)
                photonAnswered = true
                race?.cancel()
                logSearch(if (resting) "from the phone's geocoder while Photon rests" else "from Photon", found.size, askedMs)
                val shown = found.ifEmpty { quick }
                // With Photon down the phone's geocoder answered, and it knows
                // addresses rather than names: Search asks Nominatim instead.
                val problem = when {
                    shown.isNotEmpty() -> null
                    places.photonResting -> SearchProblem.SUGGESTIONS_DOWN
                    else -> SearchProblem.NOT_FOUND
                }
                mutableSearch.update { it.copy(suggesting = false, suggestions = shown, problem = problem) }
            } catch (e: IOException) {
                photonAnswered = true
                race?.cancel()
                mutableSearch.update {
                    it.copy(suggesting = false, suggestions = quick, problem = if (quick.isEmpty()) SearchProblem.SEARCH_FAILED else null)
                }
            }
        }
    }

    /** Logs how many suggestions came from whom and how fast; never the text typed. */
    private fun logSearch(from: String, count: Int, askedMs: Long) {
        val seconds = (SystemClock.elapsedRealtime() - askedMs) / 1000.0
        AppLog.i("search: %d suggestions %s in %.1f s".format(Locale.ROOT, count, from, seconds))
    }

    /** Saves a favourite; a new Home or Work replaces the old one. */
    fun saveFavourite(favourite: Favourite) = savedStore.update { it.save(favourite) }

    fun removeFavourite(favourite: Favourite) = savedStore.update { it.remove(favourite) }

    /**
     * Finds the destination in typed or shared text: a maps link, coordinates
     * or a name. Shared text goes straight to the best match ([pickFirst]).
     * [origin] is the grid of a walk the new one replaces ([replaceWalk]).
     */
    fun find(text: String, pickFirst: Boolean, origin: Grid? = null) {
        job?.cancel()
        suggestJob?.cancel()
        session.cancel()
        plans.clear()
        findStartedMs = SystemClock.elapsedRealtime()
        AppLog.i(if (pickFirst) "find: shared text" else "find: typed text")
        job = scope.launch {
            mutableSearch.value = SearchState(busy = true)
            val input = SharedText.parse(text)
            // What will be planned at once needs the phone's position too:
            // ask for it now, while the link resolves and the place is found.
            val start = if (pickFirst || input !is PlaceInput.Query) startFix() else null
            try {
                findPlace(input, pickFirst, ::near) { plan(it, origin, start) }
            } finally {
                // Nothing to plan (a failed link, no match): GPS can rest.
                start?.cancel()
            }
        }
    }

    /**
     * Finds the start of the route on the screen in typed text, as [find]
     * does a destination: a name lists places, and a link or coordinates
     * start there at once.
     */
    fun findStart(text: String) {
        val place = state.value.place ?: return
        job?.cancel()
        suggestJob?.cancel()
        job = scope.launch {
            mutableSearch.value = SearchState(busy = true)
            findPlace(SharedText.parse(text), pickFirst = false, ::nearDestination) { plan(place, from = it) }
        }
    }

    /**
     * Resolves a link and finds the place: one goes to [found], several
     * become suggestions. Searches look [near] there first.
     */
    private suspend fun findPlace(parsed: PlaceInput?, pickFirst: Boolean, near: () -> LatLon?, found: suspend (Place) -> Unit) {
        val input = if (parsed is PlaceInput.Link) {
            resolver.resolve(parsed) ?: run {
                mutableSearch.value = SearchState(problem = SearchProblem.LINK_FAILED)
                return
            }
        } else {
            parsed
        }
        when (input) {
            is PlaceInput.Coordinates -> found(Place(input.name ?: describe(input.position), input.position))
            is PlaceInput.Query -> {
                val results = try {
                    searchPlaces(input.text, near(), broaden = pickFirst)
                } catch (e: IOException) {
                    mutableSearch.value = SearchState(problem = SearchProblem.SEARCH_FAILED)
                    return
                }
                when {
                    results.isEmpty() -> mutableSearch.value = SearchState(problem = SearchProblem.NOT_FOUND)
                    pickFirst -> found(results.first().let { if (input.name != null) it.copy(name = input.name) else it })
                    else -> mutableSearch.value = SearchState(suggestions = results)
                }
            }
            null -> mutableSearch.value = SearchState()
            is PlaceInput.Link -> mutableSearch.value = SearchState(problem = SearchProblem.LINK_FAILED)
        }
    }

    /** A share's text ([broaden]) or typed text the walker searched for, by [PlaceFinder]. */
    private suspend fun searchPlaces(text: String, near: LatLon?, broaden: Boolean): List<Place> =
        if (broaden) places.searchShared(text, near) else places.search(text, near)

    /** Where searches look first: the phone's last known position. */
    private fun near(): LatLon? = location.lastKnown() ?: here.value

    /** Where a search for a start looks first: the destination, which may be in another town than the walker. */
    private fun nearDestination(): LatLon? = state.value.place?.position ?: near()

    /**
     * A place shared from another app, or a geo: link. During a walk it waits
     * for the walker to decide ([heldShare]): planning it ends the walk on the
     * watch, and a stray share should not do that by itself.
     */
    fun share(text: String) = open(Shared.Text(text))

    /**
     * A GPX file opened from another app, shared, or picked with Import:
     * read, then planned like a shared place (docs/routing.md, "GPX tracks").
     * A file without a track shows a problem instead.
     */
    fun importTrack(uri: Uri) {
        job?.cancel()
        suggestJob?.cancel()
        job = scope.launch {
            mutableSearch.value = SearchState(busy = true)
            val track = try {
                withContext(Dispatchers.IO) { readTrack(uri) }
            } catch (e: TrackException) {
                null
            } catch (e: IOException) {
                null
            } catch (e: SecurityException) {
                null
            }
            if (track == null) {
                mutableSearch.value = SearchState(problem = SearchProblem.NO_TRACK)
                return@launch
            }
            mutableSearch.value = SearchState()
            open(Shared.File(track))
        }
    }

    /** The track in the file at [uri], named after the file when the GPX has no name. */
    private fun readTrack(uri: Uri): Track {
        val resolver = context.contentResolver
        val track = resolver.openInputStream(uri)?.use(Gpx::parse) ?: throw TrackException("cannot open the file")
        if (track.name != null) return track
        val file = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        return track.copy(name = file?.substringBeforeLast('.')?.takeIf { it.isNotBlank() })
    }

    /** Plans [shared] now, or holds it during a walk for the walker to decide. */
    private fun open(shared: Shared) {
        if (state.value.phase == Phase.NAVIGATING) {
            mutableHeldShare.value = shared
        } else {
            mutableHeldShare.value = null
            start(shared)
        }
    }

    private fun start(shared: Shared, origin: Grid? = null) {
        when (shared) {
            is Shared.Text -> find(shared.text, pickFirst = true, origin = origin)
            is Shared.File -> {
                job?.cancel()
                suggestJob?.cancel()
                plans.clear()
                job = scope.launch { planTrack(shared.track, origin) }
            }
            is Shared.Destination -> {
                job?.cancel()
                suggestJob?.cancel()
                plans.clear()
                job = scope.launch { plan(shared.place, origin, from = shared.from) }
            }
        }
    }

    /**
     * Ends the walk on the watch and plans the way to the held share instead,
     * on the old walk's grid when it fits, so the watch keeps its track.
     */
    fun replaceWalk() {
        tap("replace the walk")
        val held = mutableHeldShare.value ?: return
        mutableHeldShare.value = null
        start(held, origin = session.endForReplacement())
    }

    /** Drops the held share; the walk goes on. */
    fun keepWalk() {
        tap("keep the walk")
        mutableHeldShare.value = null
    }

    /** Plans a walk from here to a place the walker picked. */
    fun choose(place: Place) {
        tap("a place")
        planAgain(place, null)
    }

    /**
     * Plans the way to the place on the screen again, from a start the
     * walker chose, or with null from where the phone is. A new destination
     * goes back to the phone's position by itself ([choose]).
     */
    fun startFrom(from: Place?) {
        tap("another start, here ${from == null}")
        val now = state.value
        val place = now.place ?: return
        if (now.phase !in REPLAN_PHASES || now.isTrack) return
        session.preparing(place, from, settings.values.value.travelMode)
        planAgain(place, from)
    }

    /** Plans the way to [place]; with [sameStart], from where the plan on the screen starts while that is recent. */
    private fun planAgain(place: Place, from: Place?, sameStart: Boolean = false) {
        job?.cancel()
        suggestJob?.cancel()
        val start = if (sameStart) plans.startTo(place.position) else null
        // The same place keeps its times on the screen while the phone's position is asked for again.
        if (!sameStart) plans.clear()
        job = scope.launch { plan(place, early = start?.let(::CompletableDeferred), from = from) }
    }

    /** Starts the route on the screen at a point tapped on the map, named as [pick] names one. */
    fun pickStart(point: LatLon) {
        tap("a start on the map")
        val now = state.value
        val place = now.place ?: return
        if (now.phase !in REPLAN_PHASES || now.isTrack) return
        job?.cancel()
        suggestJob?.cancel()
        plans.clear()
        val unnamed = Place(describe(point), point)
        session.preparing(place, unnamed, settings.values.value.travelMode)
        job = scope.launch { plan(place, from = nameOf(point) ?: unnamed) }
    }

    /**
     * Plans a walk to a point tapped on the map. Photon names it after what
     * is there; without an answer within [NAME_TIMEOUT_MS] the name is the
     * coordinates, so a slow server never holds up the route.
     */
    fun pick(point: LatLon) {
        tap("a point on the map")
        job?.cancel()
        suggestJob?.cancel()
        session.cancel()
        plans.clear()
        job = scope.launch {
            mutableSearch.value = SearchState(busy = true, pin = point)
            val start = startFix()
            plan(nameOf(point) ?: Place(describe(point), point), early = start)
        }
    }

    /**
     * The place at [point] by Photon; null without an answer within
     * [NAME_TIMEOUT_MS], and at once while Photon rests after a failure.
     */
    private suspend fun nameOf(point: LatLon): Place? {
        if (places.photonResting) return null
        return withTimeoutOrNull(NAME_TIMEOUT_MS) {
            try {
                photon.reverse(point)
            } catch (e: IOException) {
                null
            }
        }
    }

    /** Asks for the phone's position in the background of the current search. */
    private fun CoroutineScope.startFix(): Deferred<LatLon?> = async { location.current() }

    /**
     * Plans [from] a start the walker chose, or else from the phone's
     * position: the fix [early] asked for while the place was being found,
     * else a new one.
     */
    private suspend fun plan(place: Place, origin: Grid? = null, early: Deferred<LatLon?>? = null, from: Place? = null) {
        mutableSearch.value = SearchState(busy = true, pin = place.position)
        logFind("place found")
        val mode = settings.values.value.travelMode
        // An early fix that found nothing already waited its 20 s.
        val here = if (from != null) null else if (early != null) early.await() else location.current()
        val start = from?.position ?: here
        logFind(if (from != null) "start chosen" else if (start == null) "no phone position" else "phone position known")
        findStartedMs = 0L
        if (start == null) {
            plans.clear()
            session.noStart(place, mode)
            mutableSearch.value = SearchState(problem = SearchProblem.NO_LOCATION)
            return
        }
        if (here != null) mutableHere.value = here
        mutableSearch.value = SearchState()
        // A tapped point Photon could not name has only its coordinates: not worth a place among the recents.
        if (place.name != describe(place.position)) savedStore.update { it.visited(place) }
        val options = transitOptions()
        val planned = plans.begin(start, place.position, mode, options, exact = from != null)
        if (mode == TravelMode.TRANSIT) {
            session.planTrips(planned, place, options, origin, from)
        } else {
            session.plan(planned, place, mode, origin, from)
        }
    }

    /** The options public transport is planned with: the remembered ones, at [at]. */
    fun transitOptions(values: SettingsValues = settings.values.value, at: TransitWhen = mutableWhen.value) =
        TransitOptions(at.time, at.arriveBy, values.transitKinds, values.transitPreference, values.wheelchair)

    /**
     * New options for public transport: the time for this search, the rest
     * remembered. Trips on the screen are planned again with them.
     */
    fun setTransitOptions(options: TransitOptions) {
        tap("options, ${options.kinds}, ${options.preference}, wheelchair ${options.wheelchair}, for now ${options.time == null}, arrive by ${options.arriveBy}")
        mutableWhen.value = TransitWhen(options.time, options.arriveBy)
        settings.update { it.copy(transitKinds = options.kinds, transitPreference = options.preference, wheelchair = options.wheelchair) }
        val now = state.value
        val place = now.place ?: return
        if (settings.values.value.travelMode == TravelMode.TRANSIT && now.phase in REPLAN_PHASES) planAgain(place, now.from, sameStart = true)
    }

    /** Shows one of the listed trips on the map. */
    fun chooseTrip(trip: Trip) {
        session.chooseTrip(trip)
    }

    fun backToTrips() {
        tap("all trips")
        session.backToTrips()
    }

    /** Lists earlier trips, or later ones with [later]. */
    fun moreTrips(later: Boolean) {
        tap("more trips, later $later")
        scope.launch { session.moreTrips(later) }
    }

    /**
     * Logs a step of finding the place, with the seconds since the search
     * began, to measure the time from a share to guidance. Never a position.
     */
    private fun logFind(step: String) {
        val began = findStartedMs
        val after = if (began == 0L) "" else " after %.1f s".format(Locale.ROOT, (SystemClock.elapsedRealtime() - began) / 1000.0)
        AppLog.i("find: $step$after")
    }

    /** Plans a walk along [track] from the phone's position. */
    private suspend fun planTrack(track: Track, origin: Grid? = null) {
        lastTrack = track
        mutableSearch.value = SearchState(busy = true)
        val start = location.current()
        if (start == null) {
            mutableSearch.value = SearchState(problem = SearchProblem.NO_LOCATION)
            return
        }
        mutableHere.value = start
        mutableSearch.value = SearchState()
        // A track is walked, also when public transport is chosen.
        val mode = settings.values.value.travelMode.takeIf { it != TravelMode.TRANSIT } ?: TravelMode.WALK
        session.planTrack(start, track, mode, origin)
    }

    /**
     * Walk, cycle or public transport from now on. A route or trips on the
     * screen, or a plan that failed, are planned again for the new mode,
     * at once where its way is known already ([times]); a walk in progress
     * keeps its own.
     */
    fun setMode(mode: TravelMode) {
        tap("mode $mode")
        if (settings.values.value.travelMode == mode) return
        settings.update { it.copy(travelMode = mode) }
        val now = state.value
        val place = now.place ?: return
        if (now.phase !in REPLAN_PHASES) return
        val track = lastTrack
        if (now.isTrack && track != null) start(Shared.File(track)) else planAgain(place, now.from, sameStart = true)
    }

    /**
     * Sends the planned route and keeps the app running while the walk
     * lasts. For a start the walker chose, it first asks where the phone is:
     * away from that start the watch would be off route at once, so the
     * walker says whether to go there first ([sending], [sendFromHere]).
     * Without a position the route goes as it is.
     */
    fun sendToWatch() {
        tap("send to watch")
        if (state.value.from == null) {
            sendNow()
            return
        }
        if (mutableSending.value == Sending.Busy) return
        mutableSending.value = Sending.Busy
        sendJob = scope.launch {
            val here = location.current()
            if (here != null) mutableHere.value = here
            val metres = here?.let(session::metresFromStart) ?: 0.0
            if (here != null && metres > 0) {
                mutableSending.value = Sending.Away(metres, here)
            } else {
                mutableSending.value = null
                sendNow()
            }
        }
    }

    /**
     * The walker's answer to [Sending.Away]: to the start first, or from
     * here straight to the destination, which by public transport lists the
     * trips from here.
     */
    fun sendFromHere(viaStart: Boolean) {
        tap("send from here, to the start first $viaStart")
        val away = mutableSending.value as? Sending.Away ?: return
        val now = state.value
        val place = now.place ?: return
        if (!viaStart && now.mode == TravelMode.TRANSIT) {
            mutableSending.value = null
            startFrom(null)
            return
        }
        mutableSending.value = Sending.Busy
        sendJob = scope.launch {
            val sent = session.sendFrom(away.here, viaStart)
            mutableSending.value = null
            if (sent) keepRunning()
        }
    }

    /** The walker neither goes to the start nor sends: the plan stays on the screen. */
    fun cancelSending() {
        tap("do not send")
        sendJob?.cancel()
        mutableSending.value = null
    }

    private fun sendNow() {
        session.send()
        keepRunning()
    }

    /**
     * Starts the service that keeps the app running during a walk. Android
     * refuses it once the app left the screen, as while [sendFromHere] found
     * the way; [resumed] then starts it.
     */
    private fun keepRunning() {
        if (!needsService) return
        try {
            context.startForegroundService(Intent(context, NavigationService::class.java))
            serviceRefused = false
        } catch (e: IllegalStateException) {
            AppLog.w("service: not started, the app is not on the screen")
            serviceRefused()
        }
    }

    /** Android refused the service, or its location, while the app is not on the screen; [resumed] tries again. */
    fun serviceRefused() {
        serviceRefused = true
        if (!onScreen) phoneGps.refused()
    }

    private fun takesOver() = location.hasExactPermission() && location.hasBackgroundPermission() && companion.linked

    /** Reads again what the walker allowed in Settings, which can change outside the app. */
    fun refreshTakesOver() {
        mutableTakesOver.value = takesOver()
    }

    /** The linked watch connected, which may have started the app, or is gone ([WatchCompanionService]). */
    fun watchNear(near: Boolean) {
        watchIsNear = near
        watch.keepConnected = needsService || near
        if (!near) return
        serviceRefused = false
        watch.refresh()
    }

    /** Something runs that the service must keep alive: a walk, or the phone's GPS for the watch. */
    val needsService: Boolean
        get() = state.value.phase == Phase.NAVIGATING || state.value.phase == Phase.FREE || phoneGpsRunning.value

    /** The app is on the screen (again). */
    fun resumed() {
        // A service that began without the location type gets it now.
        if (serviceRefused || (!serviceHasLocation && location.hasExactPermission())) keepRunning()
        powerSaving.refresh()
        phoneGps.appShown()
        refreshTakesOver()
        if (companion.linked) companion.observe()
    }

    fun shown() {
        AppLog.i("app: on the screen")
        onScreen = true
    }

    fun hidden() {
        AppLog.i("app: off the screen")
        onScreen = false
    }

    /** On the way to the start of the planned route: sends that route now. */
    fun skipStart() {
        tap("skip the start")
        session.startNext()
    }

    fun rerouteNow() {
        tap("reroute now")
        session.rerouteNow()
    }

    /**
     * Starts a free ride, or a free walk outside cycle mode, on the watch,
     * and keeps the app running to tell it the street, the area and
     * a walk's landmarks (docs/navigation.md, "Free ride").
     */
    fun startFree() {
        tap("free ride or walk")
        session.startFree(settings.values.value.travelMode)
        keepRunning()
    }

    /** Saves the route on the screen: its start, destination and mode. */
    fun saveRoute(route: SavedRoute) = savedStore.update { it.saveRoute(route) }

    fun removeRoute(route: SavedRoute) = savedStore.update { it.removeRoute(route) }

    fun renameRoute(route: SavedRoute, name: String) = savedStore.update { it.renameRoute(route, name) }

    /** Plans a saved route again, in its mode, which then stays chosen as after the switch. */
    fun openRoute(route: SavedRoute) {
        tap("a saved route, ${route.mode}")
        settings.update { it.copy(travelMode = route.mode) }
        open(Shared.Destination(route.to, route.from))
    }

    fun stop() {
        tap("stop")
        mutableHeldShare.value = null
        session.stop()
    }

    /** Drops the search, the plan or a finished walk, back to the empty map. */
    fun cancel() {
        tap("cancel or done")
        job?.cancel()
        suggestJob?.cancel()
        session.cancel()
        plans.clear()
        mutableSearch.value = SearchState()
    }

    /** Corrects a journey sent as a walk that was a ride, or the other way round. */
    fun changeMode(journey: Journey, mode: TravelMode) {
        scope.launch { history.changeMode(journey.id, mode) }
    }

    /**
     * Names the free rides and walks that have no name yet (FreeNames): those
     * from before 0.38, and any whose area the map could not tell then, as
     * offline. The newest first, a few per start.
     */
    private suspend fun nameFreeJourneys() {
        for (journey in history.journeys.value.filter(freeNames::wanted).take(FREE_NAMES_PER_START)) {
            freeNames.of(journey)?.let { history.nameFree(journey.id, it) }
        }
    }

    /** Calls a walk a run, or a run a walk again ([run] false). */
    fun changeRun(journey: Journey, run: Boolean) {
        scope.launch { history.changeRun(journey.id, run) }
    }

    /** The walk that just ended on the watch was sent as a ride: History and the arrival card count it as a walk. */
    fun changeEndedToWalk() {
        val ended = session.state.value.ended ?: return
        session.endedAsWalk()
        scope.launch { history.changeModeOfRecording(ended.start, TravelMode.WALK) }
    }

    /** Gives a journey its own name in History; blank gives it the destination's back. */
    fun renameJourney(journey: Journey, title: String) {
        scope.launch { history.rename(journey.id, title) }
    }

    fun deleteJourney(journey: Journey) {
        scope.launch { history.delete(journey.id) }
    }

    fun deleteHistory() {
        scope.launch { history.deleteAll() }
    }

    /**
     * Plans the way to a journey's destination from here, like a place picked
     * from the list, by the journey's name. A free ride's name tells the way,
     * "Home → Work", so its end takes the saved place's name there, if any.
     */
    fun goThere(journey: Journey) {
        tap("go there, from History")
        val free = journey.destination.name.isBlank()
        val name = if (free) freeNames.placeAt(journey.destination.position).orEmpty() else journey.name
        open(Shared.Destination(journey.destination.copy(name = name)))
    }

    /** Plans the way walked again, as a track; during a walk it waits like any share. */
    fun sameWay(journey: Journey) {
        tap("the same way, from History")
        val points = journey.walked.flatten()
        if (points.size >= 2) open(Shared.File(Track(journey.name, points)))
    }

    /**
     * The way walked as a GPX file in the cache, for the share sheet: a
     * content: link other apps may read once the walker shares it.
     */
    suspend fun gpx(journey: Journey): Uri? {
        if (journey.walked.isEmpty()) return null
        val file = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "gpx").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val name = journey.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().take(60).ifEmpty { "wristnav" }
            File(dir, "$name.gpx").apply { writeText(Gpx.write(journey.name, journey.walked)) }
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    private fun describe(p: LatLon) = String.format(Locale.ROOT, "%.5f, %.5f", p.lat, p.lon)

    private companion object {
        const val MIN_QUERY = 2
        const val TYPING_PAUSE_MS = 250L
        const val NAME_TIMEOUT_MS = 3_000L
        const val SEARCH_TIMEOUT_MS = 8_000

        /** A route or trips in these phases are planned again when the mode or options change. */
        val REPLAN_PHASES = setOf(Phase.IDLE, Phase.PLANNING, Phase.TRIPS, Phase.PREVIEW)

        /** Free journeys named at a start ([nameFreeJourneys]); each may read a few map tiles. */
        const val FREE_NAMES_PER_START = 20
    }
}
