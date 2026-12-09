package io.github.jsnjack.wristnav

import android.content.Context
import android.content.Intent
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.NavigationSession
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.net.UrlConnectionHttp
import io.github.jsnjack.wristnav.route.BRouterRouter
import io.github.jsnjack.wristnav.route.FallbackRouter
import io.github.jsnjack.wristnav.route.OsrmRouter
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.ValhallaRouter
import io.github.jsnjack.wristnav.search.PhotonSearch
import io.github.jsnjack.wristnav.share.LinkResolver
import io.github.jsnjack.wristnav.share.PlaceInput
import io.github.jsnjack.wristnav.share.SharedText
import io.github.jsnjack.wristnav.streets.TileStreets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale

/** Problems finding the destination or the start, before a route exists. */
enum class SearchProblem { NOT_FOUND, NO_LOCATION, SEARCH_FAILED, LINK_FAILED }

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
    val watch = WatchLink(context)
    private val scope = MainScope()
    // The public services ask for a User-Agent that says who calls them.
    private val http = UrlConnectionHttp(
        "Wristnav/${BuildConfig.VERSION_NAME} (Android; +https://github.com/jsnjack/wristnav)",
        readTimeoutMs = 30_000,
    )
    private val location = PhoneLocation(context)
    private val photon = PhotonSearch(http)
    private val geocoder = PlaceSearch(context)
    private val resolver = LinkResolver(http)
    private val routers = mapOf(
        Provider.BROUTER to BRouterRouter(http),
        Provider.VALHALLA to ValhallaRouter(http),
        Provider.OSRM to OsrmRouter(http),
    )
    private val session = NavigationSession(
        router = FallbackRouter { settings.values.value.routeOrder.map(routers::getValue) },
        streetSource = TileStreets(http),
        watch = watch,
        scope = scope,
        nextId = settings::nextId,
        config = { mode -> settings.values.value.session(mode) },
    )
    private val mutableSearch = MutableStateFlow(SearchState())
    private val mutableHere = MutableStateFlow<LatLon?>(null)
    private val mutableHeldShare = MutableStateFlow<String?>(null)
    private var job: Job? = null
    private var suggestJob: Job? = null
    private var fixJob: Job? = null

    /** Recent search answers, newest last; a few dozen are plenty for one session. */
    private val searchCache = object : LinkedHashMap<String, List<Place>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Place>>?) = size > 40
    }

    val state: StateFlow<NavState> = session.state
    val search: StateFlow<SearchState> = mutableSearch

    /** The phone's last known position: the map's centre and the distances to places. */
    val here: StateFlow<LatLon?> = mutableHere

    /**
     * A place shared during a walk, held until the walker says whether it
     * replaces the walk ([replaceWalk]) or not ([keepWalk]); null otherwise.
     */
    val heldShare: StateFlow<String?> = mutableHeldShare

    init {
        watch.onMessage = { message -> scope.launch { session.onWatchMessage(message) } }
        watch.start()
        scope.launch {
            state.collect { now ->
                // During a walk the link to the watch mends itself (WatchLink.keepConnected).
                watch.keepConnected = now.phase == Phase.NAVIGATING
                // A walk that ends while a share waits has nothing left to replace.
                val held = mutableHeldShare.value
                if (held != null && now.phase != Phase.NAVIGATING) {
                    mutableHeldShare.value = null
                    find(held, pickFirst = true)
                }
            }
        }
    }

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
     */
    fun suggest(text: String) {
        suggestJob?.cancel()
        val query = text.trim()
        if (query.length < MIN_QUERY || SharedText.parse(query) !is PlaceInput.Query) {
            mutableSearch.update { it.copy(suggesting = false, suggestions = emptyList(), problem = null) }
            return
        }
        suggestJob = scope.launch {
            delay(TYPING_PAUSE_MS)
            mutableSearch.update { it.copy(suggesting = true) }
            try {
                val places = searchNearFirst(query)
                mutableSearch.update {
                    it.copy(suggesting = false, suggestions = places, problem = if (places.isEmpty()) SearchProblem.NOT_FOUND else null)
                }
            } catch (e: IOException) {
                mutableSearch.update { it.copy(suggesting = false, problem = SearchProblem.SEARCH_FAILED) }
            }
        }
    }

    /**
     * Finds the destination in typed or shared text: a maps link, coordinates
     * or a name. Shared text goes straight to the best match ([pickFirst]).
     * [origin] is the grid of a walk the new one replaces ([replaceWalk]).
     */
    fun find(text: String, pickFirst: Boolean, origin: Grid? = null) {
        job?.cancel()
        suggestJob?.cancel()
        session.cancel()
        job = scope.launch {
            mutableSearch.value = SearchState(busy = true)
            val input = SharedText.parse(text)
            // What will be planned at once needs the phone's position too:
            // ask for it now, while the link resolves and the place is found.
            val start = if (pickFirst || input !is PlaceInput.Query) startFix() else null
            try {
                findAndPlan(input, pickFirst, origin, start)
            } finally {
                // Nothing to plan (a failed link, no match): GPS can rest.
                start?.cancel()
            }
        }
    }

    /** Resolves a link, finds the place and plans the way to it ([find]). */
    private suspend fun findAndPlan(parsed: PlaceInput?, pickFirst: Boolean, origin: Grid?, start: Deferred<LatLon?>?) {
        val input = if (parsed is PlaceInput.Link) {
            resolver.resolve(parsed) ?: run {
                mutableSearch.value = SearchState(problem = SearchProblem.LINK_FAILED)
                return
            }
        } else {
            parsed
        }
        when (input) {
            is PlaceInput.Coordinates -> plan(Place(input.name ?: describe(input.position), input.position), origin, start)
            is PlaceInput.Query -> {
                val results = try {
                    searchPlaces(input.text, broaden = pickFirst)
                } catch (e: IOException) {
                    mutableSearch.value = SearchState(problem = SearchProblem.SEARCH_FAILED)
                    return
                }
                when {
                    results.isEmpty() -> mutableSearch.value = SearchState(problem = SearchProblem.NOT_FOUND)
                    pickFirst -> plan(results.first().let { if (input.name != null) it.copy(name = input.name) else it }, origin, start)
                    else -> mutableSearch.value = SearchState(suggestions = results)
                }
            }
            null -> mutableSearch.value = SearchState()
            is PlaceInput.Link -> mutableSearch.value = SearchState(problem = SearchProblem.LINK_FAILED)
        }
    }

    /**
     * Photon first, Android's geocoder when Photon cannot be reached. A Google
     * share's first line is the place name, which OpenStreetMap may spell
     * differently, so a share also tries the address without it, then the name.
     */
    private suspend fun searchPlaces(text: String, broaden: Boolean): List<Place> {
        if (!broaden) return searchNearFirst(text)
        val parts = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val variants = if (parts.size > 1) listOf(text, parts.drop(1).joinToString(", "), parts.first()) else listOf(text)
        val near = location.lastKnown() ?: here.value
        return try {
            // A share names the town, so Photon's preference for nearby places is enough.
            variants.firstNotNullOfOrNull { photon.search(it, near).ifEmpty { null } }.orEmpty()
        } catch (e: IOException) {
            geocoder.search(text, near)
        }
    }

    /**
     * Typed text: places around the walker first, wider only when nothing
     * there matches (docs/sharing.md). Photon refuses bursts of requests, so
     * answers are kept for the session and Android's geocoder stands in when
     * Photon fails. Throws [IOException] when both fail.
     */
    private suspend fun searchNearFirst(text: String): List<Place> {
        val near = location.lastKnown() ?: here.value
        val key = text.lowercase() + "|" + near?.let { "%.2f,%.2f".format(java.util.Locale.ROOT, it.lat, it.lon) }
        searchCache[key]?.let { return it }
        // Photon answers 503 to a burst of requests; the phone's geocoder stands in,
        // and its answer is not kept so the next search asks Photon again.
        val places = try {
            photon.searchNearFirst(text, near)
        } catch (e: IOException) {
            return geocoder.search(text, near)
        }
        searchCache[key] = places
        return places
    }

    /**
     * A place shared from another app, or a geo: link. During a walk it waits
     * for the walker to decide ([heldShare]): planning it ends the walk on the
     * watch, and a stray share should not do that by itself.
     */
    fun share(text: String) {
        if (state.value.phase == Phase.NAVIGATING) {
            mutableHeldShare.value = text
        } else {
            mutableHeldShare.value = null
            find(text, pickFirst = true)
        }
    }

    /**
     * Ends the walk on the watch and plans the way to the held share instead,
     * on the old walk's grid when it fits, so the watch keeps its track.
     */
    fun replaceWalk() {
        val text = mutableHeldShare.value ?: return
        mutableHeldShare.value = null
        find(text, pickFirst = true, origin = session.endForReplacement())
    }

    /** Drops the held share; the walk goes on. */
    fun keepWalk() {
        mutableHeldShare.value = null
    }

    /** Plans a walk from here to a place the walker picked. */
    fun choose(place: Place) {
        job?.cancel()
        suggestJob?.cancel()
        job = scope.launch { plan(place) }
    }

    /**
     * Plans a walk to a point tapped on the map. Photon names it after what
     * is there; without an answer within [NAME_TIMEOUT_MS] the name is the
     * coordinates, so a slow server never holds up the route.
     */
    fun pick(point: LatLon) {
        job?.cancel()
        suggestJob?.cancel()
        session.cancel()
        job = scope.launch {
            mutableSearch.value = SearchState(busy = true, pin = point)
            val start = startFix()
            val named = withTimeoutOrNull(NAME_TIMEOUT_MS) {
                try {
                    photon.reverse(point)
                } catch (e: IOException) {
                    null
                }
            }
            plan(named ?: Place(describe(point), point), early = start)
        }
    }

    /** Asks for the phone's position in the background of the current search. */
    private fun CoroutineScope.startFix(): Deferred<LatLon?> = async { location.current() }

    /**
     * Plans from the phone's position: the fix [early] asked for while the
     * place was being found, else a new one.
     */
    private suspend fun plan(place: Place, origin: Grid? = null, early: Deferred<LatLon?>? = null) {
        mutableSearch.value = SearchState(busy = true, pin = place.position)
        // An early fix that found nothing already waited its 20 s.
        val start = if (early != null) early.await() else location.current()
        if (start == null) {
            mutableSearch.value = SearchState(problem = SearchProblem.NO_LOCATION)
            return
        }
        mutableHere.value = start
        mutableSearch.value = SearchState()
        session.plan(start, place, settings.values.value.travelMode, origin)
    }

    /**
     * Walk or cycle from now on. A route on the screen, or one that failed,
     * is planned again for the new mode; a walk in progress keeps its own.
     */
    fun setMode(mode: TravelMode) {
        if (settings.values.value.travelMode == mode) return
        settings.update { it.copy(travelMode = mode) }
        val now = state.value
        val place = now.place ?: return
        if (now.phase == Phase.IDLE || now.phase == Phase.PLANNING || now.phase == Phase.PREVIEW) choose(place)
    }

    /** Sends the planned route and keeps the app running while the walk lasts. */
    fun sendToWatch() {
        session.send()
        context.startForegroundService(Intent(context, NavigationService::class.java))
    }

    fun rerouteNow() = session.rerouteNow()

    fun stop() {
        mutableHeldShare.value = null
        session.stop()
    }

    /** Drops the search, the plan or a finished walk, back to the empty map. */
    fun cancel() {
        job?.cancel()
        suggestJob?.cancel()
        session.cancel()
        mutableSearch.value = SearchState()
    }

    private fun describe(p: LatLon) = String.format(Locale.ROOT, "%.5f, %.5f", p.lat, p.lon)

    private companion object {
        const val MIN_QUERY = 2
        const val TYPING_PAUSE_MS = 250L
        const val NAME_TIMEOUT_MS = 3_000L
    }
}
