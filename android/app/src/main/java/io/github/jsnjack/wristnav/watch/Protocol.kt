package io.github.jsnjack.wristnav.watch

import io.github.jsnjack.wristnav.explore.Here
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.geo.Simplify
import io.github.jsnjack.wristnav.route.Ride
import io.github.jsnjack.wristnav.route.StationWay
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.streets.StreetEncoder
import io.github.jsnjack.wristnav.transit.RideLeg
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.Trip
import io.github.jsnjack.wristnav.transit.TripRoute
import io.github.jsnjack.wristnav.transit.WayBack
import java.time.Duration
import java.time.Instant
import java.util.Base64
import kotlin.math.abs
import kotlin.math.roundToInt

/** Guidance settings the watch gets with every route, as "cfg". */
data class WatchConfig(
    val offRouteMetres: Int = 30,
    val offRouteSeconds: Int = 10,
    val alertMetres: Int = 50,
    val autoReroute: Boolean = true,
    /** The fifth value, 0 on foot and 1 by bike; a watch app before 0.5 reads only the first four. */
    val mode: TravelMode = TravelMode.WALK,
    /** The seventh value; a watch app before 0.13 reads only the first six and stays dark. */
    val colours: WatchColours = WatchColours.AUTO,
    /**
     * The eighth value, in centimetres per second: the speed, stops included,
     * that starts the watch's time left, as it timed the route
     * (history.Estimate). A watch app before 0.24 starts at 4.5 or 15 km/h.
     */
    val speed: Double = mode.speed,
    /** The ninth value: stops and floors the watch feels move its pages, on trial (docs/navigation.md, "Inside stations"). */
    val feel: Boolean = false,
) {
    fun toList(): List<Int> = listOf(
        offRouteMetres,
        offRouteSeconds,
        alertMetres,
        if (autoReroute) 1 else 0,
        if (mode == TravelMode.CYCLE) 1 else 0,
        0, // Reserved. Older watches need zero here to keep all satellite systems.
        colours.code,
        (speed * 100).roundToInt(),
        if (feel) 1 else 0,
    )
}

/** The watch's map colours: light by day and dark at night, or always one of them. */
enum class WatchColours(val code: Int) {
    AUTO(0),
    DARK(1),
    LIGHT(2),
    ;

    companion object {
        fun parse(name: String?): WatchColours = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/** One position of the phone's GPS. It is never logged: [toString] leaves it out. */
data class PhoneFix(val position: LatLon, val speed: Double, val course: Int?, val at: Instant) {
    override fun toString() = "PhoneFix"
}

/** Messages from the watch app (docs/protocol.md). */
sealed interface WatchMessage {
    /**
     * The watch app started or the phone reconnected; ids are -1 when it has
     * none. [version] is the watch app's release, null from a watch app
     * before 0.6, which sends none.
     */
    data class Hello(
        val routeId: Int,
        val streetsId: Int,
        val version: String? = null,
        /** The street set the watch is still collecting (since 0.9), or -1. */
        val partialStreetsId: Int = -1,
        /** The chunk numbers ("seq") it already has of [partialStreetsId]. */
        val heldChunks: Set<Int> = emptySet(),
        /** A walk that ended without the phone getting its summary (since 0.19). */
        val summary: WatchSummary? = null,
    ) : WatchMessage

    /** The walker is off route at [position], heading [heading] degrees. */
    data class Reroute(val routeId: Int, val position: LatLon, val heading: Int?) : WatchMessage

    data class Arrived(val routeId: Int) : WatchMessage

    /**
     * The walker comes to ride [ride] of the route, waits for it or is on it:
     * the watch asks for its departures from [from] on, with live times
     * (since 0.26). With [more] the walker scrolled to the end of the list
     * and wants the later ones.
     */
    data class Departures(val routeId: Int, val ride: Int, val from: Instant, val more: Boolean = false) : WatchMessage

    /**
     * "Other ways" on the watch: the walker wants the trips that leave from
     * here now. Without a [position], as underground, they are at the stop of
     * ride [ride]: where it leaves, or with [off] where it ends.
     */
    data class Options(val routeId: Int, val position: LatLon?, val ride: Int, val off: Boolean) : WatchMessage {
        override fun toString() = "Options(ride=$ride)"
    }

    /** The walker chose trip [index] of the last [Options] answer. */
    data class Take(val routeId: Int, val index: Int) : WatchMessage

    /**
     * The vehicle of ride [ride], [key] in the departures, was at stop
     * [stop] of the ride (-1 where the walker got on) at [at], by the watch's
     * GPS or the walker's word.
     */
    data class AtStop(val routeId: Int, val ride: Int, val key: Int, val stop: Int, val at: Long) : WatchMessage

    /** Lines of the watch's own log with the time of each, sent after a trip (since 0.53). Never a position. */
    data class Log(val lines: List<Pair<Instant, String>>) : WatchMessage

    /** Up to a minute of what the watch felt near a station or aboard, for [io.github.jsnjack.wristnav.nav.FeelLog]. */
    data class Feel(val recording: Long, val ride: Int, val at: Long, val pressure: Int, val samples: String, val events: List<List<Long>>) : WatchMessage

    /**
     * Navigation was stopped on the watch: the walk ended there, with its
     * [summary] from a watch app since 0.19.
     */
    data class Stop(val summary: WatchSummary? = null) : WatchMessage

    /**
     * The watch's own GPS has no fix, so it asks for the phone's position
     * while [wanted], again every 20 s; not [wanted] ends that (since 0.40).
     */
    data class PhoneGps(val wanted: Boolean, val recording: Long? = null, val losses: Int? = null, val cause: Int? = null) : WatchMessage

    /**
     * During a free ride the rider is at [position], heading [heading]
     * degrees, on foot when [walking]: the watch asks what is around
     * (since 0.32). Never logged with its position.
     */
    data class Here(
        val position: LatLon,
        val heading: Int?,
        val walking: Boolean,
        val requestId: Int? = null,
        val freeId: Int? = null,
    ) : WatchMessage {
        override fun toString() = "Here(walking=$walking)"
    }
}

/**
 * What the watch recorded of a walk, ride or trip that ended there ("sum",
 * "trk" and "trkt", docs/protocol.md). It holds positions, so it is never logged:
 * [toString] leaves them out.
 */
data class WatchSummary(
    /** The routes the recording followed, oldest first: History finds the walk by them. */
    val routeIds: List<Int>,
    /** The latest route's destination, cut to 32 characters. */
    val destination: String,
    /** When the recording began and when the walk ended. */
    val start: Instant,
    val end: Instant,
    /** The recorded distance; the recording pauses during rides on public transport. */
    val distanceMetres: Double,
    /** The recording's timer, without pauses and rides on public transport. */
    val timerSeconds: Long,
    /** The time aboard public transport. */
    val aboardSeconds: Long,
    val averageHeartRate: Int?,
    val maxHeartRate: Int?,
    val ascentMetres: Int?,
    /** When the walker reached the destination; null when they did not. */
    val arrived: Instant?,
    /** The recording was a bike ride. */
    val ride: Boolean,
    /** Save to Garmin kept the Garmin activity; End walk did not. */
    val keptOnGarmin: Boolean,
    /** The way walked, up to 400 points; empty when the watch had none. */
    val track: List<LatLon>,
    /** When each point of [track] was reached; empty from a watch app before 0.20. */
    val trackAt: List<Instant> = emptyList(),
    /** The rides on public transport, in order; empty from a watch app before 0.26. */
    val rides: List<RideTaken> = emptyList(),
    /** What the watch's GPS did, for [io.github.jsnjack.wristnav.nav.GpsLog]; empty from a watch app before 0.43. Never a position. */
    val gps: String = "",
    /** The phone request that started a free recording, when available. */
    val freeId: Int? = null,
    val diagnostics: RideDiagnostics? = null,
) {
    /** From the start to the end on the watch, stops and pauses included. */
    val totalSeconds: Long get() = Duration.between(start, end).seconds

    override fun toString() = "WatchSummary(routes=$routeIds, ${track.size} track points)"
}

/**
 * A ride on public transport the walker took, as the watch followed it: on
 * [line] towards [headsign], in the line's colour (ARGB, null without one),
 * from [from], at [platform] where known, to [to].
 */
data class RideTaken(
    val kind: TransitKind,
    val line: String,
    val headsign: String,
    val colour: Int?,
    val platform: String?,
    val from: String,
    val to: String,
    val boarded: Instant,
    val left: Instant,
) {
    val seconds: Long get() = Duration.between(boarded, left).seconds
}

/** Why the phone sends the watch no position ("st" of "pos", docs/protocol.md). */
enum class NoPosition(val code: Int) {
    /** It searches. */
    SEARCHING(1),

    /** Android gives this app a position only once it is opened. */
    NEEDS_APP(2),

    /** The phone's power saving keeps its GPS off while the screen is off; rough positions may still come. A watch app before 0.44 reads it as [SEARCHING]. */
    POWER_SAVING(3),
}

/** The route reaches farther from its start than the watch's int16 grid holds (about 32 km). */
class TooFarException : Exception("route leaves the watch grid")

/** A route on the watch grid, simplified, with the turns and rides re-indexed to match, and the ways through its stations. */
data class WatchRoute(
    val points: List<Pair<Int, Int>>,
    val turns: List<Turn>,
    val rides: List<Ride> = emptyList(),
    val ways: List<StationWay?> = emptyList(),
)

object Protocol {
    /** The watch matches the walker against every segment, so fewer points keep it quick. */
    const val MAX_ROUTE_POINTS = 800

    /** Street bytes per message; base64 makes each message about 3.2 KB. */
    const val CHUNK_BYTES = 2400

    /** Street names longer than this are cut; the banner shows about 20 characters. */
    const val MAX_NAME = 32

    /** The watch sends parts of 2,500 characters; anything longer is not its log. */
    private const val MAX_LOG_LINES = 300
    private const val MAX_LOG_LINE = 400
    private const val MAX_SECOND = 4_102_444_800L

    /** A line's or a platform's name longer than this is cut. */
    const val MAX_LINE = 8
    /** The longest "d" and the most events of a "feel" message: a little over a minute. */
    private const val MAX_FEEL = 400
    private const val MAX_EVENTS = 40
    private val BASE64 = (('A'..'Z') + ('a'..'z') + ('0'..'9') + listOf('+', '/', '=')).toSet()

    private const val GRID_LIMIT = 32_000.0
    private val TOLERANCES = listOf(1.5, 3.0, 6.0, 12.0, 25.0)

    fun watchRoute(route: WalkRoute, grid: Grid): WatchRoute {
        val points = route.points.map(grid::toPoint)
        if (!points.all(::fits)) throw TooFarException()
        // Turns, and where public transport stops, keep their points.
        val turnPoints = route.turns.map { it.index }.toSet() +
            route.rides.flatMap { ride -> listOf(ride.board, ride.alight) + ride.stops.map { it.index } }
        var kept = points.indices.toList()
        for (tolerance in TOLERANCES) {
            kept = Simplify.indices(points, tolerance, turnPoints)
            if (kept.size <= MAX_ROUTE_POINTS) break
        }
        val newIndex = kept.withIndex().associate { (position, original) -> original to position }
        return WatchRoute(
            points = kept.map { points[it].x.roundToInt() to points[it].y.roundToInt() },
            turns = route.turns.map { it.copy(index = newIndex.getValue(it.index), name = it.name.take(MAX_NAME)) },
            rides = route.rides.map { it.reindexed(newIndex::getValue) },
            ways = route.ways,
        )
    }

    /** Whether the watch's grid holds [points], or a route through them is too far ([TooFarException]). */
    fun fits(points: List<LatLon>, grid: Grid): Boolean = points.all { fits(grid.toPoint(it)) }

    private fun fits(point: Point) = abs(point.x) <= GRID_LIMIT && abs(point.y) <= GRID_LIMIT

    fun routeMessage(
        id: Int,
        streetsId: Int,
        grid: Grid,
        route: WatchRoute,
        destination: String,
        config: WatchConfig,
    ): Map<String, Any> {
        val bytes = ByteArray(route.points.size * 4)
        route.points.forEachIndexed { i, (x, y) ->
            putInt16(bytes, i * 4, x)
            putInt16(bytes, i * 4 + 2, y)
        }
        return mapOf(
            "t" to "route",
            "id" to id,
            "sid" to streetsId,
            "lat0" to grid.origin.lat,
            "lon0" to grid.origin.lon,
            "pts" to Base64.getEncoder().encodeToString(bytes),
            "turns" to route.turns.map { turn ->
                val ring = turn.roundabout
                if (ring == null) {
                    listOf(turn.index, turn.code.code, turn.name)
                } else {
                    listOf(turn.index, turn.code.code, turn.name, ring.exit, if (ring.clockwise) 1 else 0)
                }
            },
            "dest" to destination.take(MAX_NAME),
            "cfg" to config.toList(),
        ) + if (route.rides.isEmpty()) {
            emptyMap()
        } else {
            mapOf("legs" to route.rides.map(::rideEntry), "ways" to route.ways.map(::wayEntry))
        }
    }

    /** One walk's way through its stations: `[seconds, [[action, name, metres], …]]`, empty when there is none to tell. */
    private fun wayEntry(way: StationWay?): List<Any> =
        if (way == null) emptyList() else listOf(way.seconds, way.steps.map { listOf(it.action.code, it.name.take(MAX_NAME), it.metres) })

    /**
     * One ride for the watch: `[board, alight, line, headsign, colour,
     * platform, departs, arrives, stops, key, board name, kind, part]` with point
     * indices, the line's colour as 0xRRGGBB (−1 for none), the platform (""
     * for none), times in seconds since 1970, the stops as `[index, name,
     * arrives]`, the key that names the vehicle in [departuresMessage], and
     * the part of the train to board (0 for unknown).
     */
    private fun rideEntry(ride: Ride): List<Any> = listOf(
        ride.board,
        ride.alight,
        ride.line.take(MAX_LINE),
        ride.headsign.take(MAX_NAME),
        ride.colour?.let { it and 0xFFFFFF } ?: -1,
        ride.platform.orEmpty().take(MAX_LINE),
        ride.departs.epochSecond.toInt(),
        ride.arrives.epochSecond.toInt(),
        ride.stops.map { listOf(it.index, it.name.take(MAX_NAME), it.arrives.epochSecond.toInt()) },
        key(ride.tripId),
        ride.boardName.take(MAX_NAME),
        ride.kind.code,
        ride.part?.code ?: 0,
    )

    /**
     * A vehicle's number for the watch: the same for the same [tripId] in
     * every message, also after the phone app restarted; −1 without an id,
     * and then the watch asks for no departures.
     */
    fun key(tripId: String?): Int = tripId?.let { it.hashCode() and Int.MAX_VALUE } ?: -1

    /**
     * The [departures] for ride [index] of route [id], which is [ride] of
     * [route]: `[key, kind, line, headsign, colour, platform, departs, live
     * 1/0, pattern, times]` each, with times in seconds since 1970. "stops"
     * holds the patterns, the stops vehicles make up to the walker's as
     * `[name, thousandths of the ride]`, once for all that share one. They
     * replace the watch's own from [since] (else the first) to the last.
     */
    fun departuresMessage(id: Int, index: Int, route: WalkRoute, ride: Ride, departures: List<RideLeg>, since: Instant? = null): Map<String, Any> {
        val patterns = LinkedHashMap<List<String>, Int>()
        val stops = ArrayList<List<List<Any>>>()
        val list = departures.map { leg ->
            val names = leg.stops.map { it.name.take(MAX_NAME) } + leg.to.name.take(MAX_NAME)
            val pattern = patterns.getOrPut(names) {
                stops.add(names.zip(TripRoute.stopParts(leg, route, ride)) { name, part -> listOf(name, part) })
                stops.size - 1
            }
            listOf(
                key(leg.tripId),
                leg.kind.code,
                leg.line.take(MAX_LINE),
                leg.headsign.take(MAX_NAME),
                leg.colour?.let { it and 0xFFFFFF } ?: -1,
                leg.from.platform.orEmpty().take(MAX_LINE),
                leg.start.epochSecond.toInt(),
                if (leg.realTime) 1 else 0,
                pattern,
                leg.stops.map { TripRoute.arrival(it, leg).epochSecond.toInt() } + leg.end.epochSecond.toInt(),
            )
        }
        return mapOf(
            "t" to "deps", "id" to id, "ride" to index, "stops" to stops, "list" to list,
            "from" to (since ?: departures.firstOrNull()?.start ?: Instant.EPOCH).epochSecond.toInt(),
            "to" to (departures.lastOrNull()?.start ?: Instant.EPOCH).epochSecond.toInt(),
        )
    }

    /**
     * [departures] in messages small enough for the watch to read each in one
     * go, the next ones first: on a slow link the others took a minute, and
     * the walker stood at the stop without the tram that was due.
     */
    fun departuresMessages(id: Int, index: Int, route: WalkRoute, ride: Ride, departures: List<RideLeg>): List<Map<String, Any>> =
        parts(departures).map { departuresMessage(id, index, route, ride, it) }

    /** [departures] in parts of a message each; those of one minute stay together, for each part replaces its own times. */
    private fun parts(departures: List<RideLeg>): List<List<RideLeg>> {
        val parts = ArrayList<List<RideLeg>>()
        var left = departures
        while (left.isNotEmpty()) {
            val part = Transitous.wholeMinutes(left, Transitous.DEPARTURES)
            parts.add(part)
            left = left.drop(part.size)
        }
        return parts
    }

    /** How many trips "Other ways" offers. */
    const val MAX_OPTIONS = 5

    /**
     * The [trips] the walker can take instead on route [id], for the watch's
     * menu: `[leaves, arrives, lines, platform]` each, the lines as
     * "IC22 > 26", empty for a walk all the way. Empty when there are none.
     */
    fun optionsMessage(id: Int, trips: List<Trip>): Map<String, Any> = mapOf(
        "t" to "opts",
        "id" to id,
        "list" to trips.map { trip ->
            val first = trip.rides.firstOrNull()
            listOf(
                (first?.start ?: trip.start).epochSecond.toInt(),
                trip.end.epochSecond.toInt(),
                trip.rides.joinToString(" > ") { it.line.take(MAX_LINE) }.take(MAX_NAME),
                first?.from?.platform.orEmpty().take(MAX_LINE),
            )
        },
    )

    /**
     * For a walker who missed their stop on ride [index] of route [id]: the
     * next stop and `[line, headsign, platform, departs]` of each ride back.
     */
    fun wayBackMessage(id: Int, index: Int, way: WayBack): Map<String, Any> = mapOf(
        "t" to "miss",
        "id" to id,
        "ride" to index,
        "stop" to way.next.take(MAX_NAME),
        "list" to way.back.map {
            listOf(it.line.take(MAX_LINE), it.headsign.take(MAX_NAME), it.from.platform.orEmpty().take(MAX_LINE), it.start.epochSecond.toInt())
        },
    )

    /**
     * Splits a street set into messages of whole records, in the set's order,
     * so the watch draws each as it arrives; "n" is the set's point count, the
     * room the watch sets aside.
     */
    fun streetMessages(id: Int, set: StreetEncoder.StreetSet): List<Map<String, Any>> {
        val chunks = streetChunks(set.records)
        return chunks.mapIndexed { seq, chunk ->
            mapOf(
                "t" to "streets",
                "sid" to id,
                "seq" to seq,
                "of" to chunks.size,
                "n" to set.points,
                "data" to Base64.getEncoder().encodeToString(chunk),
            )
        }
    }

    /** Whole records, in order, up to [CHUNK_BYTES] a chunk; an empty set is one empty chunk. */
    fun streetChunks(records: List<StreetEncoder.Record>): List<ByteArray> = StreetEncoder.chunks(records, CHUNK_BYTES)

    /**
     * About how many bytes [value] takes over the watch link, for the
     * link's timing log: text by its UTF-8 length, numbers as 4 or 8 bytes,
     * and a few bytes of framing for each value. Connect IQ's own encoding
     * is not documented, so this is an estimate.
     */
    fun approximateBytes(value: Any?): Int = when (value) {
        null -> 1
        is String -> 3 + value.toByteArray(Charsets.UTF_8).size
        is Long, is Double -> 9
        is Number, is Boolean -> 5
        is Map<*, *> -> 5 + value.entries.sumOf { approximateBytes(it.key) + approximateBytes(it.value) }
        is List<*> -> 5 + value.sumOf { approximateBytes(it) }
        else -> 5
    }

    /** Ends navigation on the watch, whose recording carries on for the route that follows. */
    fun stop(): Map<String, Any> = mapOf("t" to "stop")

    /**
     * Stop on the phone: the watch also pauses its recording and asks
     * whether to end it. With [freeId] only the recording this phone started
     * with that id.
     */
    fun end(freeId: Int? = null): Map<String, Any> = buildMap {
        put("t", "stop")
        put("end", 1)
        freeId?.let { put("fid", it) }
    }

    /** Starts a free ride ([ride]) or walk on the watch, unless it records already (since 0.32). */
    fun free(ride: Boolean, id: Int? = null): Map<String, Any> = buildMap {
        put("t", "free")
        put("ride", if (ride) 1 else 0)
        id?.let { put("fid", it) }
    }

    /**
     * History has the summary of the walk that ended at [end] (its "end"),
     * so the watch can forget it (since 0.33). The watch counts Connect IQ's
     * delivery report for nothing: Garmin Connect reports a message
     * delivered even when this app is not running to take it.
     */
    fun got(end: Instant): Map<String, Any> = mapOf("t" to "got", "end" to end.epochSecond.toInt())

    /**
     * The answer to the watch's "here": "st" the street and "ar" the area
     * when known, "lm" the landmarks as `[name, lat, lon]` (docs/protocol.md).
     */
    fun hereMessage(here: Here, requestId: Int? = null): Map<String, Any> = buildMap {
        put("t", "here")
        requestId?.let { put("qid", it) }
        here.street?.let { put("st", it.take(MAX_NAME)) }
        here.area?.let { put("ar", it.take(MAX_NAME)) }
        put("lm", here.landmarks.map { listOf(it.name.take(MAX_NAME), it.at.lat, it.at.lon) })
    }

    /**
     * The phone's position for a watch without GPS ("pos"): the speed in
     * metres per second, the course in degrees only while moving, and when
     * the fix came, so the watch drops one that waited too long.
     */
    fun position(fix: PhoneFix): Map<String, Any> = buildMap {
        put("t", "pos")
        put("lat", fix.position.lat)
        put("lon", fix.position.lon)
        put("spd", fix.speed)
        fix.course?.let { put("hdg", it) }
        put("at", fix.at.epochSecond.toInt())
    }

    /** No position for the watch, and why. */
    fun noPosition(why: NoPosition): Map<String, Any> = mapOf("t" to "pos", "st" to why.code)

    /** Asks the watch to send a reroute request from where it is now. */
    fun locate(): Map<String, Any> = mapOf("t" to "locate")

    /** Reads one message from the watch; null when it is not one this app knows. */
    fun parse(message: Any?): WatchMessage? {
        val map = message as? Map<*, *> ?: return null
        fun int(key: String) = (map[key] as? Number)?.toInt()
        fun double(key: String) = (map[key] as? Number)?.toDouble()
        return when (map["t"]) {
            "hello" -> WatchMessage.Hello(
                int("id") ?: -1,
                int("sid") ?: -1,
                map["v"] as? String,
                int("psid") ?: -1,
                (map["have"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() }.toSet(),
                summary(map),
            )
            "reroute" -> {
                val position = LatLon(double("lat") ?: return null, double("lon") ?: return null)
                if (!position.isValid) return null
                WatchMessage.Reroute(int("id") ?: -1, position, int("hdg"))
            }
            "arrived" -> WatchMessage.Arrived(int("id") ?: -1)
            "deps" -> {
                val from = (map["from"] as? Number)?.toLong() ?: return null
                WatchMessage.Departures(int("id") ?: -1, int("ride") ?: return null, Instant.ofEpochSecond(from), int("more") == 1)
            }
            "opts" -> WatchMessage.Options(
                int("id") ?: -1,
                double("lat")?.let { lat -> double("lon")?.let { LatLon(lat, it) } }?.takeIf { it.isValid },
                int("ride") ?: return null,
                int("off") == 1,
            )
            "take" -> WatchMessage.Take(int("id") ?: -1, int("n") ?: return null)
            "stop" -> WatchMessage.Stop(summary(map))
            "at" -> WatchMessage.AtStop(
                int("id") ?: -1, int("ride") ?: return null, int("key") ?: return null, int("stop") ?: return null,
                (map["at"] as? Number)?.toLong() ?: return null,
            )
            "feel" -> WatchMessage.Feel(
                (map["rs"] as? Number)?.toLong() ?: 0, int("ride") ?: 0, (map["at"] as? Number)?.toLong() ?: return null, int("p") ?: -1,
                (map["d"] as? String)?.takeIf { text -> text.length <= MAX_FEEL && text.all { it in BASE64 } } ?: return null,
                (map["ev"] as? List<*>).orEmpty().take(MAX_EVENTS).mapNotNull { event ->
                    (event as? List<*>)?.mapNotNull { (it as? Number)?.toLong() }?.takeIf { it.size == 3 }
                },
            )
            "log" -> WatchMessage.Log(
                (map["d"] as? String ?: return null).lineSequence().take(MAX_LOG_LINES).mapNotNull { line ->
                    val at = line.substringBefore(' ').toLongOrNull()?.takeIf { it in 1..MAX_SECOND } ?: return@mapNotNull null
                    Instant.ofEpochSecond(at) to line.substringAfter(' ').take(MAX_LOG_LINE)
                }.toList(),
            )
            "pos" -> WatchMessage.PhoneGps(
                int("on") == 1, (map["rs"] as? Number)?.toLong()?.takeIf { it > 0 },
                int("loss")?.takeIf { it >= 0 }, int("why")?.takeIf { it in 0..4 },
            )
            "here" -> {
                val position = LatLon(double("lat") ?: return null, double("lon") ?: return null)
                if (!position.isValid) return null
                WatchMessage.Here(position, int("hdg"), int("ride") != 1, int("qid"), int("fid"))
            }
            else -> null
        }
    }

    /** The summary in a message's "sum", "trk" and "trkt"; null when there is none or it is unreadable. */
    private fun summary(map: Map<*, *>): WatchSummary? {
        val sum = map["sum"] as? Map<*, *> ?: return null
        fun long(key: String) = (sum[key] as? Number)?.toLong()
        fun int(key: String) = (sum[key] as? Number)?.toInt()
        val start = long("start")?.takeIf { it > 0 } ?: return null
        val end = long("end")?.takeIf { it >= start } ?: return null
        val lat0 = (sum["lat0"] as? Number)?.toDouble()
        val lon0 = (sum["lon0"] as? Number)?.toDouble()
        val origin = if (lat0 != null && lon0 != null) LatLon(lat0, lon0).takeIf { it.isValid } else null
        val track = origin?.let { track(map["trk"] as? String, Grid(it)) }.orEmpty()
        return WatchSummary(
            routeIds = (sum["ids"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() },
            destination = sum["dest"] as? String ?: "",
            start = Instant.ofEpochSecond(start),
            end = Instant.ofEpochSecond(end),
            distanceMetres = (sum["dist"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            timerSeconds = long("timer")?.coerceAtLeast(0) ?: 0,
            aboardSeconds = long("aboard")?.coerceAtLeast(0) ?: 0,
            averageHeartRate = int("hr")?.takeIf { it > 0 },
            maxHeartRate = int("hrmax")?.takeIf { it > 0 },
            ascentMetres = int("asc")?.takeIf { it >= 0 },
            arrived = long("arr")?.takeIf { it > 0 }?.let(Instant::ofEpochSecond),
            ride = int("ride") == 1,
            keptOnGarmin = int("garmin") == 1,
            track = track,
            trackAt = times(map["trkt"] as? String, Instant.ofEpochSecond(start)).takeIf { it.size == track.size }.orEmpty(),
            rides = (sum["rides"] as? List<*>).orEmpty().mapNotNull { rideTaken(it as? List<*>) },
            gps = map["gps"] as? String ?: "",
            freeId = int("fid"),
            diagnostics = RideDiagnostics.parse(sum["diag"], sum["build"]),
        )
    }

    /** One of the summary's "rides": `[kind, line, headsign, colour, platform, from, to, boarded, left]`. */
    private fun rideTaken(entry: List<*>?): RideTaken? {
        if (entry == null || entry.size < 9) return null
        val boarded = (entry[7] as? Number)?.toLong() ?: return null
        val left = (entry[8] as? Number)?.toLong() ?: return null
        return RideTaken(
            kind = TransitKind.entries.firstOrNull { it.code == (entry[0] as? Number)?.toInt() } ?: TransitKind.OTHER,
            line = entry[1] as? String ?: return null,
            headsign = entry[2] as? String ?: "",
            colour = (entry[3] as? Number)?.toInt()?.takeIf { it >= 0 }?.let { it or (0xFF shl 24) },
            platform = (entry[4] as? String)?.ifEmpty { null },
            from = entry[5] as? String ?: "",
            to = entry[6] as? String ?: "",
            boarded = Instant.ofEpochSecond(boarded),
            left = Instant.ofEpochSecond(maxOf(left, boarded)),
        )
    }

    /** The track's times: base64 of uint16 seconds since [start]. */
    private fun times(text: String?, start: Instant): List<Instant> {
        val bytes = try {
            Base64.getDecoder().decode(text ?: return emptyList())
        } catch (e: IllegalArgumentException) {
            return emptyList()
        }
        return (0 until bytes.size / 2).map { i -> start.plusSeconds(int16(bytes, i * 2).toLong() and 0xFFFF) }
    }

    /** The way walked: base64 of int16 pairs on the walk's [grid], as the route's "pts". */
    private fun track(text: String?, grid: Grid): List<LatLon> {
        val bytes = try {
            Base64.getDecoder().decode(text ?: return emptyList())
        } catch (e: IllegalArgumentException) {
            return emptyList()
        }
        return (0 until bytes.size / 4).map { i ->
            grid.toLatLon(Point(int16(bytes, i * 4).toDouble(), int16(bytes, i * 4 + 2).toDouble()))
        }
    }

    private fun int16(bytes: ByteArray, offset: Int): Int = (bytes[offset].toInt() shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun putInt16(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value shr 8).toByte()
        bytes[offset + 1] = value.toByte()
    }
}
