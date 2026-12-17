package io.github.jsnjack.wristnav.nav

import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.route.RouteException
import io.github.jsnjack.wristnav.route.Router
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.transit.TransitPlanner
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.TripPage
import io.github.jsnjack.wristnav.watch.Protocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

/** How long the way takes by one mode, for the mode switch. */
sealed interface ModeTime {
    data object Asking : ModeTime

    data class Takes(val seconds: Double) : ModeTime

    /** No way by this mode, or no answer; choosing the mode asks again and says why. */
    data object Unknown : ModeTime
}

/** The times to the place at [to], by mode; empty when nothing is planned. */
data class ModeTimes(val to: LatLon? = null, val times: Map<TravelMode, ModeTime> = emptyMap())

/**
 * The way to one place by every mode (docs/routing.md, "The time by each
 * mode"). It stands between the session and the services: [begin] asks for
 * every mode, and the session's own request joins the one for its mode. The
 * mode on the screen and public transport are asked for as they will be
 * shown, so a switch back to one takes the answer that is there; the other
 * one gets an estimate from [quick] until the walker chooses it. Every other
 * request, such as a reroute, passes through.
 *
 * Call everything from one thread, the one [scope] runs on.
 */
class ModePlans(
    private val router: Router,
    private val transit: TransitPlanner,
    /** The servers that answer fastest, for a time alone. */
    private val quick: Router,
    private val scope: CoroutineScope,
    /** The speed that times a route, as the session's (history.Estimate). */
    private val speed: (TravelMode) -> Double = { it.speed },
    /** A monotonic clock in milliseconds. */
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    /** Writes how long each answer took to the timing log (docs/navigation.md, "Measuring a walk"); never a position. */
    private val log: (String) -> Unit = {},
) : Router, TransitPlanner by transit {
    /** The ends [begin] was given, which the answers kept are for. */
    private data class Plan(val from: LatLon, val to: LatLon, val began: Long)

    private val mutableTimes = MutableStateFlow(ModeTimes())
    val times: StateFlow<ModeTimes> = mutableTimes

    private var plan: Plan? = null
    private val routes = HashMap<TravelMode, Deferred<Result<WalkRoute>>>()
    private var trips: Deferred<Result<TripPage>>? = null
    private var tripOptions = TransitOptions()
    private val estimates = HashMap<TravelMode, Job>()

    /**
     * Asks for the way by the [chosen] mode and by public transport, and
     * for the time alone by the rest, all at once. What is known for the same
     * ends stays.
     */
    fun begin(from: LatLon, to: LatLon, chosen: TravelMode, options: TransitOptions) {
        val known = fresh()?.takeIf { it.from == from && it.to == to }
        if (known == null) clear()
        plan = known ?: Plan(from, to, clock())
        mutableTimes.update { it.copy(to = to) }
        askTrips(options)
        for (mode in ROUTED) if (mode == chosen) askRoute(mode) else estimate(mode)
    }

    /** Forgets the plan and drops what is still being asked. */
    fun clear() {
        estimates.values.forEach { it.cancel() }
        estimates.clear()
        routes.values.forEach { it.cancel() }
        routes.clear()
        trips?.cancel()
        trips = null
        plan = null
        mutableTimes.value = ModeTimes()
    }

    /**
     * Where the plan to [to] starts, while its answers count: a switch of
     * mode keeps it instead of asking for the phone's position again.
     */
    fun startTo(to: LatLon): LatLon? = fresh()?.takeIf { it.to == to }?.from

    override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode): WalkRoute {
        if (bearing != null || !isPlanned(from, to)) return router.route(from, to, bearing, mode)
        return askRoute(mode).await().getOrThrow()
    }

    override suspend fun plan(from: LatLon, to: LatLon, options: TransitOptions, cursor: String?): TripPage {
        if (cursor != null || !isPlanned(from, to)) return transit.plan(from, to, options, cursor)
        return askTrips(options).await().getOrThrow()
    }

    private fun fresh(): Plan? = plan?.takeIf { clock() - it.began <= FRESH_MS }

    private fun isPlanned(from: LatLon, to: LatLon) = fresh()?.let { it.from == from && it.to == to } ?: false

    /** The request for [mode], under way or answered; a new one after a failure. */
    private fun askRoute(mode: TravelMode): Deferred<Result<WalkRoute>> = routes.getOrPut(mode) {
        val (from, to) = checkNotNull(plan)
        // An estimate stays on the screen until the route's own time.
        if (times.value.times[mode] !is ModeTime.Takes) show(mode, ModeTime.Asking)
        ask(mode, { routes.remove(mode) }, { seconds(it, mode) }) { router.route(from, to, null, mode) }
    }

    /** The time by [mode] from a quick server, unless it is known or on its way. */
    private fun estimate(mode: TravelMode) {
        if (mode in routes || estimates[mode]?.isActive == true || times.value.times[mode] is ModeTime.Takes) return
        val (from, to) = checkNotNull(plan)
        if (!fits(listOf(from, to))) {
            // The servers would work on a long route that the watch cannot hold.
            show(mode, ModeTime.Unknown)
            return
        }
        show(mode, ModeTime.Asking)
        val began = clock()
        estimates[mode] = scope.launch {
            val time = try {
                seconds(quick.route(from, to, null, mode), mode)
            } catch (e: RouteException) {
                null
            }
            ensureActive()
            logAnswer(mode, began, "estimate")
            // The walker may have chosen the mode meanwhile: its route knows better.
            if (times.value.times[mode] !is ModeTime.Takes && (time != null || mode !in routes)) show(mode, timeOf(time))
        }
    }

    /** The route's time as its card shows it; null when the watch cannot hold the route. */
    private fun seconds(route: WalkRoute, mode: TravelMode): Double? =
        route.takeIf { fits(it.points) }?.timedFor(mode, speed(mode))?.durationSeconds

    private fun askTrips(options: TransitOptions): Deferred<Result<TripPage>> {
        trips?.let { if (tripOptions == options) return it else it.cancel() }
        val (from, to) = checkNotNull(plan)
        tripOptions = options
        show(TravelMode.TRANSIT, ModeTime.Asking)
        return ask(TravelMode.TRANSIT, { trips = null }, { seconds(it, options) }) {
            transit.plan(from, to, options)
        }.also { trips = it }
    }

    /**
     * Runs [request] and shows what [time] makes of its answer; [forget]
     * drops one that failed, so the next to ask tries again.
     */
    private fun <T> ask(mode: TravelMode, forget: () -> Unit, time: (T) -> Double?, request: suspend () -> T): Deferred<Result<T>> {
        val began = clock()
        return scope.async {
            try {
                val answer = request()
                ensureActive()
                logAnswer(mode, began, "answered")
                show(mode, timeOf(time(answer)))
                Result.success(answer)
            } catch (e: RouteException) {
                // One dropped for a new plan says nothing about that one.
                ensureActive()
                forget()
                logAnswer(mode, began, "${e.reason}")
                show(mode, ModeTime.Unknown)
                Result.failure(e)
            }
        }
    }

    private fun timeOf(seconds: Double?) = seconds?.let(ModeTime::Takes) ?: ModeTime.Unknown

    private fun logAnswer(mode: TravelMode, began: Long, what: String) =
        log("times: ${mode.name.lowercase(Locale.ROOT)} $what after ${"%.1f".format(Locale.ROOT, (clock() - began) / 1000.0)} s")

    private fun show(mode: TravelMode, time: ModeTime) = mutableTimes.update { it.copy(times = it.times + (mode to time)) }

    companion object {
        /** How long the answers and the start count: after this the walker may be elsewhere, and other trips leave. */
        const val FRESH_MS = 60_000L

        /** The modes the routers plan. */
        private val ROUTED = listOf(TravelMode.WALK, TravelMode.CYCLE)

        private fun fits(points: List<LatLon>) = Protocol.fits(points, Grid(points.first()))

        /** The length of the trip to take, the recommended one that rides; null when nothing goes. */
        fun seconds(page: TripPage, options: TransitOptions): Double? {
            val rides = page.trips.filter { trip -> !trip.walkOnly && trip.rides.none { it.cancelled } }
            return (Transitous.recommended(rides, options) ?: rides.firstOrNull())?.seconds?.toDouble()
        }
    }
}
