package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Simplify
import io.github.jsnjack.wristnav.nav.HistoryLog
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.watch.WatchSummary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

/** Where History keeps its journeys. */
interface JourneyStore {
    fun load(): List<Journey>

    fun save(journey: Journey)

    fun delete(id: Long)
}

/**
 * One JSON file per journey in [dir], the app's private storage. A file
 * that cannot be read is left out rather than failing the rest.
 */
class FileJourneyStore(private val dir: File) : JourneyStore {
    override fun load(): List<Journey> =
        dir.listFiles { file -> file.name.endsWith(SUFFIX) }.orEmpty().mapNotNull { file ->
            try {
                JourneyJson.decode(file.readText())
            } catch (e: IOException) {
                null
            }
        }

    /** Writes a new file and then renames it, so a write cut short leaves the old one. */
    override fun save(journey: Journey) {
        dir.mkdirs()
        val file = File(dir, "${journey.id}$SUFFIX")
        val temporary = File(dir, "${journey.id}.tmp")
        temporary.writeText(JourneyJson.encode(journey))
        if (!temporary.renameTo(file)) {
            file.delete()
            temporary.renameTo(file)
        }
    }

    override fun delete(id: Long) {
        File(dir, "$id$SUFFIX").delete()
    }

    private companion object {
        const val SUFFIX = ".json"
    }
}

/**
 * History: every walk, ride and trip sent to the watch, newest first, and
 * what the watch recorded once it ended there (docs/navigation.md,
 * "History"). The phone starts a journey at Send to watch, adds what happens
 * on the way, and completes it with the watch's summary, which names the
 * routes it followed. Kept only on the phone: never logged, never sent.
 *
 * Changes run one at a time, after the store is read once.
 */
class HistoryBook(
    private val store: JourneyStore,
    private val clock: () -> Instant = Instant::now,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()
    private var loaded = false
    private val mutableJourneys = MutableStateFlow<List<Journey>>(emptyList())

    /** Every journey, newest first; empty until the store is read ([load]). */
    val journeys: StateFlow<List<Journey>> = mutableJourneys

    /** Reads the store, once. */
    suspend fun load() = edit { }

    /** A walk went to the watch as route [routeId]: a new journey. */
    suspend fun sent(routeId: Int, place: Place, mode: TravelMode, route: WalkRoute, isTrack: Boolean) = edit { list ->
        val now = clock()
        var id = now.toEpochMilli()
        while (list.any { it.id == id }) id++
        val (planned, rides) = planned(route)
        list.add(
            Journey(
                id = id,
                sent = now,
                mode = mode,
                destination = place,
                planned = planned,
                plannedMetres = route.distanceMetres,
                plannedSeconds = route.durationSeconds,
                rides = rides,
                provider = route.provider,
                isTrack = isTrack,
                routeIds = listOf(routeId),
                events = listOf(JourneyEvent(now, JourneyEvent.Kind.SENT, provider = route.provider)),
            ),
        )
    }

    /**
     * Route [newId] replaced [routeId]: after a reroute when the walker left
     * the route at [position], or with a track's turns refined (no position).
     */
    suspend fun rerouted(routeId: Int, newId: Int, route: WalkRoute, position: LatLon?) = edit { list ->
        update(list, routeId) { journey ->
            val event = position?.let { JourneyEvent(clock(), JourneyEvent.Kind.REROUTE, metres = route.distanceMetres, position = it) }
            journey.copy(routeIds = journey.routeIds + newId, events = journey.events + listOfNotNull(event))
        }
    }

    suspend fun arrived(routeId: Int) = event(routeId, JourneyEvent.Kind.ARRIVED)

    suspend fun stopped(routeId: Int) = event(routeId, JourneyEvent.Kind.STOPPED)

    /**
     * The walk ended on the watch. The journeys whose routes the recording
     * followed become one, as when a place shared during a walk replaced it:
     * the latest keeps its destination, from the first one's start. Then the
     * watch's numbers and the way walked go in, once: a summary sent twice
     * counts once, also for a free ride, which names no route. A recording
     * of no known journey, as after the phone's data was cleared, makes one
     * of its own. Returns the journey.
     */
    suspend fun ended(summary: WatchSummary): Journey? = edit { list ->
        // The watch sends a summary again until its "got" arrives.
        list.firstOrNull { summary.start in it.recorded?.recordings.orEmpty() }?.let { return@edit it }
        // Ids repeat after a restore or when the counter wraps: a journey of
        // this recording was sent while it ran, or shortly before.
        val from = summary.start.minus(RECORDING_REACH)
        val to = summary.end.plus(CLOCK_SLACK)
        val parts = list.filter { journey ->
            journey.routeIds.any { it in summary.routeIds } && !journey.sent.isBefore(from) && !journey.sent.isAfter(to)
        }.sortedBy { it.sent }
        // The watch reports its last arrival, which may be at the start of the planned route, where the way
        // to it ended and the route to the destination was sent (NavigationSession.startNext).
        val last = parts.lastOrNull()?.takeIf { parts.size > 1 }
        val early = last != null && summary.arrived?.isBefore(last.sent.plus(ARRIVAL_SLACK)) == true
        val numbers = if (early) summary.copy(arrived = null) else summary
        val joined = if (parts.isEmpty()) ownJourney(summary, list) else parts.reduce(::joined)
        joined ?: return@edit null
        list.removeAll(parts)
        val recorded = joined.recorded?.plus(numbers) ?: Recorded.of(numbers)
        val done = if (recorded === joined.recorded) {
            joined
        } else {
            joined.copy(recorded = recorded).walkedOn(summary.track, summary.trackAt)
        }
        list.add(done)
        done
    }

    /**
     * Journey [id] was a walk after all, or a bike ride ([mode]), whatever
     * was sent and recorded: its totals, numbers and filter follow. A public
     * transport trip stays one.
     */
    suspend fun changeMode(id: Long, mode: TravelMode) = edit { list -> changeMode(list, mode) { it.id == id } }

    /** [changeMode] for the journey whose recording began at [start], as the watch's summary names it. */
    suspend fun changeModeOfRecording(start: Instant, mode: TravelMode) = edit { list ->
        changeMode(list, mode) { start in it.recorded?.recordings.orEmpty() }
    }

    /** Gives free journey [id] the [name] of where it went, unless it has a name by now (FreeNames). */
    suspend fun nameFree(id: Long, name: String) = edit { list ->
        val index = list.indexOfFirst { it.id == id }
        val journey = list.getOrNull(index)
        if (journey != null && journey.title == null && journey.destination.name.isBlank()) list[index] = journey.copy(title = name)
    }

    /** Calls walk [id] a run, or ([run] false) a walk again; a ride or a public transport trip stays what it is. */
    suspend fun changeRun(id: Long, run: Boolean) = edit { list ->
        val index = list.indexOfFirst { it.id == id }
        val journey = list.getOrNull(index)
        if (journey != null && journey.mode == TravelMode.WALK && !journey.riddenByBike) list[index] = journey.copy(run = run)
    }

    /** Gives a journey its own [title]; blank gives it the destination's name back. */
    suspend fun rename(id: Long, title: String) = edit { list ->
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) list[index] = list[index].copy(title = title.trim().takeIf { it.isNotEmpty() && it != list[index].destination.name })
    }

    suspend fun delete(id: Long) = edit { list -> list.removeAll { it.id == id } }

    suspend fun deleteAll() = edit { list -> list.clear() }

    private suspend fun event(routeId: Int, kind: JourneyEvent.Kind) = edit { list ->
        update(list, routeId) { journey ->
            if (journey.events.any { it.kind == kind }) journey else journey.copy(events = journey.events + JourneyEvent(clock(), kind))
        }
    }

    /** Sets the first journey [which] picks to [mode], with the watch's ride flag. */
    private fun changeMode(list: MutableList<Journey>, mode: TravelMode, which: (Journey) -> Boolean) {
        val index = list.indexOfFirst(which)
        val journey = list.getOrNull(index) ?: return
        if (journey.mode == TravelMode.TRANSIT || mode == TravelMode.TRANSIT || journey.mode == mode) return
        list[index] = journey.copy(mode = mode, recorded = journey.recorded?.copy(ride = mode == TravelMode.CYCLE), run = false)
    }

    /** Replaces the newest journey that sent [routeId] with [change] of it. */
    private fun update(list: MutableList<Journey>, routeId: Int, change: (Journey) -> Journey) {
        val index = list.indices.filter { routeId in list[it].routeIds }.maxByOrNull { list[it].sent } ?: return
        list[index] = change(list[index])
    }

    /**
     * Runs [change] on the journeys, then stores those it changed and
     * deletes those it removed. The store is read on the first change.
     */
    private suspend fun <T> edit(change: (MutableList<Journey>) -> T): T = mutex.withLock {
        val first = !loaded
        if (first) {
            mutableJourneys.value = withContext(io) { store.load() }.sortedByDescending { it.sent }
            loaded = true
        }
        val before = mutableJourneys.value
        val list = before.toMutableList()
        if (first) dropCopies(list)
        val result = change(list)
        val after = list.sortedByDescending { it.sent }
        val old = before.associateBy { it.id }
        val kept = after.map { it.id }.toSet()
        withContext(io) {
            after.filter { old[it.id] !== it }.forEach(store::save)
            before.filter { it.id !in kept }.forEach { store.delete(it.id) }
        }
        mutableJourneys.value = after
        result
    }

    companion object {
        /** How long before a recording began its journey may have been sent: a recording that started again, after the watch app restarted. */
        val RECORDING_REACH: Duration = Duration.ofDays(7)

        /** The phone's and the watch's clocks may differ a little. */
        val CLOCK_SLACK: Duration = Duration.ofMinutes(10)

        /** An arrival up to this long after a route was sent was at the end of the one before, by the watch's clock. */
        val ARRIVAL_SLACK: Duration = Duration.ofSeconds(30)

        /** A planned route is kept to this many metres, which is plenty for its map. */
        const val PLANNED_TOLERANCE_METRES = 3.0

        /** The route as kept: simplified, with its rides re-indexed to match. */
        fun planned(route: WalkRoute): Pair<List<LatLon>, List<JourneyRide>> {
            if (route.points.size < 3) {
                return route.points to route.rides.map { JourneyRide(it.board, it.alight, it.line, it.colour, it.kind) }
            }
            val grid = Grid(route.points.first())
            val keep = route.rides.flatMap { listOf(it.board, it.alight) }.toSet()
            val kept = Simplify.indices(route.points.map(grid::toPoint), PLANNED_TOLERANCE_METRES, keep)
            val newIndex = kept.withIndex().associate { (position, original) -> original to position }
            return kept.map { route.points[it] } to
                route.rides.map { JourneyRide(newIndex.getValue(it.board), newIndex.getValue(it.alight), it.line, it.colour, it.kind) }
        }

        /**
         * One journey from two of the same recording, [earlier] then [later]:
         * the later one's destination and plan, from the earlier one's start.
         */
        fun joined(earlier: Journey, later: Journey): Journey = later.copy(
            id = earlier.id,
            sent = earlier.sent,
            routeIds = earlier.routeIds + later.routeIds,
            events = earlier.events + later.events.map { event ->
                if (event.kind == JourneyEvent.Kind.SENT) event.copy(kind = JourneyEvent.Kind.NEW_DESTINATION, name = later.destination.name) else event
            },
            recorded = earlier.recorded ?: later.recorded,
            walked = earlier.walked + later.walked,
            walkedAt = earlier.walkedTimes + later.walkedTimes,
            title = later.title ?: earlier.title,
        )

        /** A journey for a recording the phone has no journey of; null without a position to name it by. */
        /**
         * Removes each journey whose recordings an older one already holds:
         * up to 0.38.1 a free ride's summary sent again made another copy.
         */
        private fun dropCopies(list: MutableList<Journey>) {
            val held = HashSet<Instant>()
            val copies = HashSet<Long>()
            for (journey in list.sortedBy { it.id }) {
                val recordings = journey.recorded?.recordings.orEmpty()
                if (recordings.isNotEmpty() && held.containsAll(recordings)) copies.add(journey.id)
                held.addAll(recordings)
            }
            list.removeAll { it.id in copies }
        }

        private fun ownJourney(summary: WatchSummary, list: List<Journey>): Journey? {
            val end = summary.track.lastOrNull() ?: return null
            var id = summary.start.toEpochMilli()
            while (list.any { it.id == id }) id++
            val mode = when {
                summary.ride -> TravelMode.CYCLE
                summary.aboardSeconds > 0 -> TravelMode.TRANSIT
                else -> TravelMode.WALK
            }
            return Journey(id, summary.start, mode, Place(summary.destination, end), routeIds = summary.routeIds)
        }
    }
}

/**
 * The session's History calls for [book], each run in [scope] in the order
 * made; the book's own lock keeps them one at a time. A walk that ends
 * writes the phone's time against its own to [log] ([Estimate]).
 */
class HistoryRecorder(
    private val book: HistoryBook,
    private val scope: CoroutineScope,
    private val names: FreeNames? = null,
    private val diagnostics: suspend (WatchSummary) -> Unit = {},
    private val log: (String) -> Unit = {},
) : HistoryLog {
    override fun sent(routeId: Int, place: Place, mode: TravelMode, route: WalkRoute, isTrack: Boolean) {
        scope.launch { book.sent(routeId, place, mode, route, isTrack) }
    }

    override fun rerouted(routeId: Int, newId: Int, route: WalkRoute, position: LatLon?) {
        scope.launch { book.rerouted(routeId, newId, route, position) }
    }

    override fun arrived(routeId: Int) {
        scope.launch { book.arrived(routeId) }
    }

    override fun stopped(routeId: Int) {
        scope.launch { book.stopped(routeId) }
    }

    override fun ended(summary: WatchSummary, saved: () -> Unit) {
        scope.launch {
            val journey = book.ended(summary)
            // Give the log its chance before got releases the watch's only copy.
            diagnostics(summary)
            // A recording History does not keep, one without a track, is answered too.
            saved()
            journey?.let(Estimate::line)?.let(log)
            // After the answer: the area may take the map tiles from the network.
            if (journey != null && names != null && names.wanted(journey)) names.of(journey)?.let { book.nameFree(journey.id, it) }
        }
    }
}
