package io.github.jsnjack.wristnav

import android.content.Context
import android.content.Intent
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.NavigationSession
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.net.UrlConnectionHttp
import io.github.jsnjack.wristnav.route.FallbackRouter
import io.github.jsnjack.wristnav.route.MapboxRouter
import io.github.jsnjack.wristnav.route.OpenRouteServiceRouter
import io.github.jsnjack.wristnav.share.LinkResolver
import io.github.jsnjack.wristnav.share.PlaceInput
import io.github.jsnjack.wristnav.share.SharedText
import io.github.jsnjack.wristnav.streets.OverpassStreets
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale

/** Problems finding the destination or the start, before a route exists. */
enum class SearchProblem { NOT_FOUND, NO_LOCATION, NO_GEOCODER, LINK_FAILED }

data class SearchState(
    val busy: Boolean = false,
    val results: List<Place> = emptyList(),
    val problem: SearchProblem? = null,
)

/**
 * Connects the screens, the watch link and the navigation session; one per
 * process ([WristnavApplication]).
 */
class Navigator(private val context: Context) {
    val settings = Settings(context)
    val watch = WatchLink(context)
    private val scope = MainScope()
    // Overpass often takes 30 s or more to answer (docs/streets.md).
    private val http = UrlConnectionHttp("Wristnav/${BuildConfig.VERSION_NAME} (Android)", readTimeoutMs = 60_000)
    private val location = PhoneLocation(context)
    private val places = PlaceSearch(context)
    private val resolver = LinkResolver(http)
    private val router = FallbackRouter(
        MapboxRouter(http, { settings.values.value.mapboxToken }, settings::countMapboxRequest),
        OpenRouteServiceRouter(http) { settings.values.value.orsKey },
    )
    private val session = NavigationSession(
        router = router,
        streetSource = OverpassStreets(http),
        watch = watch,
        scope = scope,
        nextId = settings::nextId,
        config = { settings.values.value.session() },
    )
    private val mutableSearch = MutableStateFlow(SearchState())
    private var job: Job? = null

    val state: StateFlow<NavState> = session.state
    val search: StateFlow<SearchState> = mutableSearch

    init {
        watch.onMessage = { message -> scope.launch { session.onWatchMessage(message) } }
        watch.start()
    }

    fun hasLocationPermission() = location.hasPermission()

    /**
     * Finds the destination in typed or shared text: a maps link, coordinates
     * or a name. Shared text goes straight to the first match ([pickFirst]).
     */
    fun find(text: String, pickFirst: Boolean) {
        job?.cancel()
        session.cancel()
        job = scope.launch {
            mutableSearch.value = SearchState(busy = true)
            var input = SharedText.parse(text)
            if (input is PlaceInput.Link) {
                input = resolver.resolve(input)
                if (input == null) {
                    mutableSearch.value = SearchState(problem = SearchProblem.LINK_FAILED)
                    return@launch
                }
            }
            when (input) {
                is PlaceInput.Coordinates -> plan(Place(input.name ?: describe(input.position), input.position))
                is PlaceInput.Query -> {
                    val results = try {
                        places.search(input.text, location.current())
                    } catch (e: IOException) {
                        mutableSearch.value = SearchState(problem = SearchProblem.NO_GEOCODER)
                        return@launch
                    }
                    when {
                        results.isEmpty() -> mutableSearch.value = SearchState(problem = SearchProblem.NOT_FOUND)
                        pickFirst -> plan(results.first().let { if (input.name != null) it.copy(name = input.name) else it })
                        else -> mutableSearch.value = SearchState(results = results)
                    }
                }
                else -> mutableSearch.value = SearchState()
            }
        }
    }

    /** Plans a walk from here to a search result. */
    fun choose(place: Place) {
        job?.cancel()
        job = scope.launch { plan(place) }
    }

    private suspend fun plan(place: Place) {
        mutableSearch.value = SearchState(busy = true)
        val start = location.current()
        if (start == null) {
            mutableSearch.value = SearchState(problem = SearchProblem.NO_LOCATION)
            return
        }
        mutableSearch.value = SearchState()
        session.plan(start, place)
    }

    /** Sends the planned route and keeps the app running while the walk lasts. */
    fun sendToWatch() {
        session.send()
        context.startForegroundService(Intent(context, NavigationService::class.java))
    }

    fun rerouteNow() = session.rerouteNow()

    fun stop() = session.stop()

    /** Drops the search, the plan or a finished walk, back to the search screen. */
    fun cancel() {
        job?.cancel()
        session.cancel()
        mutableSearch.value = SearchState()
    }

    private fun describe(p: LatLon) = String.format(Locale.ROOT, "%.5f, %.5f", p.lat, p.lon)
}
