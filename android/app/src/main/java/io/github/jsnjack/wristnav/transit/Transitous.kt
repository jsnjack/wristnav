package io.github.jsnjack.wristnav.transit

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Polyline
import io.github.jsnjack.wristnav.net.Http
import io.github.jsnjack.wristnav.route.RouteException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Locale

/** Plans public transport; tests use fakes. */
interface TransitPlanner {
    /**
     * The trips from [from] to [to] with [options]; [cursor], from an earlier
     * [TripPage], asks for earlier or later ones with the same options.
     * Throws [RouteException] when there are none or the planner fails.
     */
    suspend fun plan(from: LatLon, to: LatLon, options: TransitOptions, cursor: String? = null): TripPage

    /**
     * Every vehicle that goes from the stop of [ride] to where the walker gets
     * off without a change, leaving at [after] or later, in order and with
     * live times where there are any: other lines and platforms too, as the
     * [options] allow. Empty when nothing goes; throws as [plan] does.
     */
    suspend fun departures(ride: RideLeg, options: TransitOptions, after: Instant, count: Int = Transitous.DEPARTURES): List<RideLeg>

    /** The way back to the walker's stop for one who misses it on [ride]; null when it is the vehicle's last stop. */
    suspend fun wayBack(ride: RideLeg, options: TransitOptions): WayBack? = null
}

/**
 * Public transport from Transitous (transitous.org), a community-run server
 * of the MOTIS 2 planner: free, without a key, for most of Europe, with
 * live times where the operators publish them (docs/routing.md, "Public
 * transport"). Its terms ask open-source apps for light use, a User-Agent
 * that names the app and a link to its sources, which the app shows.
 */
class TransitousPlanner(private val http: Http) : TransitPlanner {
    override suspend fun plan(from: LatLon, to: LatLon, options: TransitOptions, cursor: String?): TripPage {
        val page = Transitous.parse(get(Transitous.url(from, to, options, cursor)))
        if (page.trips.isEmpty()) throw RouteException(RouteException.Reason.NO_ROUTE, "Transitous found no trip")
        return Transitous.sorted(page, options)
    }

    override suspend fun departures(ride: RideLeg, options: TransitOptions, after: Instant, count: Int): List<RideLeg> =
        Transitous.departures(get(Transitous.departuresUrl(ride, options, after, count)), ride)

    override suspend fun wayBack(ride: RideLeg, options: TransitOptions): WayBack? {
        val trip = ride.tripId ?: return null
        val next = Transitous.stopAfter(get(Transitous.tripUrl(trip)), ride.to) ?: return null
        val back = ride.copy(from = next, to = ride.to, stops = emptyList(), start = ride.end, tripId = null)
        return WayBack(next.name, departures(back, options, ride.end, Transitous.DEPARTURES)).takeIf { it.back.isNotEmpty() }
    }

    /** The body of a good answer; the rest are [RouteException]s. */
    private suspend fun get(url: String): String {
        val response = try {
            http.get(url)
        } catch (e: IOException) {
            throw RouteException(RouteException.Reason.NETWORK, "Transitous unreachable", e)
        }
        when {
            response.code == 429 -> throw RouteException(RouteException.Reason.LIMIT_REACHED, "Transitous rate limit")
            response.code in 400..499 -> throw RouteException(RouteException.Reason.NO_ROUTE, "Transitous: ${response.body.take(200)}")
            response.code !in 200..299 -> throw RouteException(RouteException.Reason.SERVICE_DOWN, "Transitous failed (${response.code})")
        }
        return response.body
    }
}

object Transitous {
    private const val BASE = "https://api.transitous.org/api/v6/plan"
    private const val TRIP = "https://api.transitous.org/api/v6/trip"

    /** The trips asked for at a time; Google Maps shows about as many. */
    const val TRIPS = 5

    /** The departures asked for each minute, for their live times; also what one message to the watch holds. */
    const val DEPARTURES = 8

    /** The departures asked for at first, and again when the walker scrolls to the end: two hours of a metro line. */
    const val MORE_DEPARTURES = 20

    /** A change is worth this much longer a trip to avoid: 10 minutes. */
    private const val CHANGE_SECONDS = 600L

    /** Walking to the first stop and from the last, with "Less walking": 10 minutes rather than 15. */
    private const val LESS_WALKING_SECONDS = 600

    /** Where the planner's sources are listed, which its terms ask the app to link to. */
    const val SOURCES_URL = "https://transitous.org/sources"

    private val json = Json { ignoreUnknownKeys = true }

    fun url(from: LatLon, to: LatLon, options: TransitOptions, cursor: String? = null): String {
        val query = StringBuilder()
        // Its logs keep request URLs for two days: both ends go rounded to
        // about 10 m, as precise as a walk to a stop needs.
        query.append(String.format(Locale.ROOT, "fromPlace=%.4f,%.4f&toPlace=%.4f,%.4f", from.lat, from.lon, to.lat, to.lon))
        query.append("&numItineraries=$TRIPS&maxItineraries=$TRIPS&detailedLegs=true")
        // Changes timed by the way through the station. By default the planner
        // takes the feed's fixed time: 2 minutes for the 600 m from the tram
        // to a train at Amsterdam Centraal.
        query.append("&useRoutedTransfers=true")
        options.time?.let { query.append("&time=").append(it) }
        if (options.arriveBy) query.append("&arriveBy=true")
        query.append(limits(options))
        if (options.preference == TransitPreference.LESS_WALKING) {
            query.append("&maxPreTransitTime=$LESS_WALKING_SECONDS&maxPostTransitTime=$LESS_WALKING_SECONDS")
        }
        cursor?.let { query.append("&pageCursor=").append(URLEncoder.encode(it, Charsets.UTF_8)) }
        return "$BASE?$query"
    }

    /**
     * The request for a ride's [departures]: from stop to stop by the
     * planner's own ids, which stand for every platform of the station, so it
     * carries no position of the walker.
     */
    fun departuresUrl(ride: RideLeg, options: TransitOptions, after: Instant, count: Int = DEPARTURES): String =
        "$BASE?fromPlace=${place(ride.from)}&toPlace=${place(ride.to)}&time=$after&maxTransfers=0" +
            "&numItineraries=$count&maxItineraries=$count&detailedLegs=false" + limits(options)

    /** The request for every stop of the vehicle's run [tripId]. */
    fun tripUrl(tripId: String): String = "$TRIP?tripId=${URLEncoder.encode(tripId, Charsets.UTF_8)}&detailedLegs=false"

    /** The stop after [stop] in an answer to [tripUrl]; null when the run ends there or does not call there. */
    fun stopAfter(body: String, stop: Stop): Stop? {
        val run = parseLegs(body).firstNotNullOfOrNull { it as? RideLeg } ?: return null
        val stops = listOf(run.from) + run.stops + run.to
        var at = stops.indexOfFirst { it.id != null && it.id == stop.id }
        if (at < 0) at = stops.indexOfFirst { it.name == stop.name }
        return if (at < 0) null else stops.getOrNull(at + 1)
    }

    private fun parseLegs(body: String): List<Leg> = try {
        json.parseToJsonElement(body).jsonObject.array("legs").mapNotNull { leg(it.jsonObject) }
    } catch (e: RuntimeException) {
        throw RouteException(RouteException.Reason.SERVICE_DOWN, "unexpected Transitous response", e)
    }

    /**
     * [known] departures with the newer answer [found] to a request from
     * [from] on: it replaces those of its own time span, so a cancelled one
     * goes, and leaves the earlier and the later ones.
     */
    fun merged(known: List<RideLeg>, found: List<RideLeg>, from: Instant): List<RideLeg> {
        if (found.isEmpty()) return known
        val until = found.last().start
        val ids = found.mapNotNull { it.tripId }.toSet()
        val kept = known.filter { it.tripId !in ids && (it.start < from || it.start > until) }
        return (kept.filter { old -> found.none { sameVehicle(it, old) } } + found).sortedBy { it.start }
    }

    private fun place(stop: Stop): String = stop.id?.let { URLEncoder.encode(it, Charsets.UTF_8) }
        ?: String.format(Locale.ROOT, "%.4f,%.4f", stop.position.lat, stop.position.lon)

    /** What the walker can ride: the kinds they chose, and only step-free ones with a wheelchair. */
    private fun limits(options: TransitOptions): String {
        val query = StringBuilder()
        if (options.kinds != TransitOptions.CHOOSABLE) {
            val modes = options.kinds.flatMap(::modesFor).ifEmpty { modesFor(TransitKind.BUS) }
            query.append("&transitModes=").append(modes.joinToString(","))
        }
        if (options.wheelchair) query.append("&pedestrianProfile=WHEELCHAIR")
        return query.toString()
    }

    /** MOTIS's transit modes for a kind the walker chooses. */
    private fun modesFor(kind: TransitKind): List<String> = when (kind) {
        TransitKind.BUS -> listOf("BUS", "COACH")
        TransitKind.METRO -> listOf("SUBWAY")
        TransitKind.TRAM -> listOf("TRAM")
        TransitKind.TRAIN -> listOf("HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL", "REGIONAL_RAIL", "SUBURBAN")
        TransitKind.FERRY -> listOf("FERRY")
        TransitKind.OTHER -> listOf("FUNICULAR", "AERIAL_LIFT", "OTHER")
    }

    /** The kind of a MOTIS leg mode. */
    fun kindOf(mode: String): TransitKind = when (mode) {
        "BUS", "COACH" -> TransitKind.BUS
        "SUBWAY", "METRO" -> TransitKind.METRO
        "TRAM" -> TransitKind.TRAM
        "RAIL", "HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL", "REGIONAL_RAIL", "REGIONAL_FAST_RAIL", "SUBURBAN" -> TransitKind.TRAIN
        "FERRY" -> TransitKind.FERRY
        else -> TransitKind.OTHER
    }

    /**
     * The trips in a plan answer: the transit itineraries, and first the
     * quickest walk-only one when the planner offers it ("direct").
     */
    fun parse(body: String): TripPage {
        try {
            val root = json.parseToJsonElement(body).jsonObject
            val direct = root.array("direct").mapNotNull { trip(it.jsonObject) }.minByOrNull { it.seconds }
            val trips = root.array("itineraries").mapNotNull { trip(it.jsonObject) }
            return TripPage(
                trips = listOfNotNull(direct) + trips,
                earlier = root.text("previousPageCursor"),
                later = root.text("nextPageCursor"),
            )
        } catch (e: RuntimeException) {
            throw RouteException(RouteException.Reason.SERVICE_DOWN, "unexpected Transitous response", e)
        }
    }

    /**
     * The trips in the order the [options] prefer: fewer transfers or less
     * walking first, and otherwise as the planner found them (by time). A
     * walk-only trip stays first either way. One of them is recommended.
     */
    fun sorted(page: TripPage, options: TransitOptions): TripPage {
        val (walks, rides) = page.trips.partition { it.walkOnly }
        val ordered = when (options.preference) {
            TransitPreference.BEST -> rides
            TransitPreference.FEWER_TRANSFERS -> rides.sortedWith(compareBy({ it.transfers }, { it.end }))
            TransitPreference.LESS_WALKING -> rides.sortedWith(compareBy({ it.walkSeconds }, { it.end }))
        }
        return page.copy(trips = walks + ordered, recommended = recommended(page.trips, options))
    }

    /**
     * The trip to take: a short one with few changes that leaves soon, or
     * for an arrival time arrives close to it ([cost]). A walk all the way
     * only when no vehicle gets there sooner. Null with nothing to choose from.
     */
    fun recommended(trips: List<Trip>, options: TransitOptions): Trip? {
        if (trips.size < 2) return null
        val (walks, rides) = trips.partition { it.walkOnly }
        val best = rides.filter { trip -> trip.rides.none { it.cancelled } }.minByOrNull { cost(it, options) }
        val walk = walks.firstOrNull { walk ->
            options.preference != TransitPreference.LESS_WALKING &&
                rides.all { if (options.arriveBy) walk.start >= it.start else walk.end <= it.end }
        }
        return walk ?: best
    }

    /**
     * What a trip costs the walker, in seconds that only compare within one
     * answer: its length, each change as [CHANGE_SECONDS] more (three times
     * that with "Fewer transfers"), and half the wait before it leaves, or
     * after it arrives when the arrival time is set. With "Less walking" a
     * minute on foot counts as three.
     */
    private fun cost(trip: Trip, options: TransitOptions): Long {
        val wait = if (options.arriveBy) -trip.end.epochSecond else trip.start.epochSecond
        val change = CHANGE_SECONDS * if (options.preference == TransitPreference.FEWER_TRANSFERS) 3 else 1
        val walking = if (options.preference == TransitPreference.LESS_WALKING) 2 * trip.walkSeconds else 0
        return trip.seconds + wait / 2 + change * trip.transfers + walking
    }

    /**
     * The rides in an answer to [departuresUrl], by time, without cancelled
     * ones. Two feeds can list the same train: of those, the [planned] one or
     * else the first stays.
     */
    fun departures(body: String, planned: RideLeg): List<RideLeg> {
        val rides = parse(body).trips.mapNotNull { trip ->
            // A trip that starts with a walk leaves from another stop.
            trip.rides.singleOrNull()?.takeIf { !it.cancelled && trip.walkSeconds < 60 }
        }
        val kept = ArrayList<RideLeg>()
        for (ride in rides.sortedWith(compareBy({ it.start }, { it.tripId != planned.tripId }))) {
            if (kept.none { sameVehicle(it, ride) }) kept.add(ride)
        }
        return kept
    }

    /** One vehicle listed twice: the same times, and the same line or platform. */
    private fun sameVehicle(a: RideLeg, b: RideLeg): Boolean =
        a.start == b.start && a.end == b.end && a.kind == b.kind &&
            (a.line == b.line || (a.from.platform != null && a.from.platform == b.from.platform))

    private fun trip(itinerary: JsonObject): Trip? {
        val legs = itinerary.array("legs").mapNotNull { leg(it.jsonObject) }
        if (legs.isEmpty()) return null
        return Trip(
            legs = legs,
            start = itinerary.time("startTime") ?: legs.first().start,
            end = itinerary.time("endTime") ?: legs.last().end,
            transfers = itinerary["transfers"]?.jsonPrimitive?.intOrNull ?: maxOf(0, legs.count { it is RideLeg } - 1),
        )
    }

    private fun leg(leg: JsonObject): Leg? {
        val mode = leg.text("mode") ?: return null
        val from = stop(leg["from"]?.jsonObject ?: return null)
        val to = stop(leg["to"]?.jsonObject ?: return null)
        val start = leg.time("startTime") ?: return null
        val end = leg.time("endTime") ?: return null
        val geometry = leg["legGeometry"]?.jsonObject
        val decoded = geometry?.text("points")?.let { Polyline.decode(it, geometry["precision"]?.jsonPrimitive?.intOrNull ?: 6) }.orEmpty()
        val points = decoded.zipWithNext().filter { (a, b) -> a != b }.map { it.first } + listOfNotNull(decoded.lastOrNull())
        if (mode == "WALK") {
            val line = points.ifEmpty { listOf(from.position, to.position) }
            return WalkLeg(from, to, line, start, end, leg.number("distance") ?: 0.0, leg.array("steps").mapNotNull { step(it.jsonObject) })
        }
        val stops = leg.array("intermediateStops").map { stop(it.jsonObject) }
        return RideLeg(
            from = from,
            to = to,
            points = points.ifEmpty { listOf(from.position) + stops.map { it.position } + to.position },
            start = start,
            end = end,
            kind = kindOf(mode),
            line = leg.text("routeShortName")?.ifEmpty { null } ?: leg.text("displayName").orEmpty(),
            headsign = leg.text("headsign").orEmpty(),
            agency = leg.text("agencyName").orEmpty(),
            colour = leg.text("routeColor")?.let(::colour),
            stops = stops,
            realTime = leg["realTime"]?.jsonPrimitive?.booleanOrNull ?: false,
            tripId = leg.text("tripId"),
            cancelled = leg["cancelled"]?.jsonPrimitive?.booleanOrNull ?: false,
        )
    }

    /** One step of a walk; null without a line to place it by. */
    private fun step(step: JsonObject): WalkStep? {
        val line = step["polyline"] as? JsonObject ?: return null
        val points = Polyline.decode(line.text("points") ?: return null, line["precision"]?.jsonPrimitive?.intOrNull ?: 6)
        if (points.isEmpty()) return null
        val direction = step.text("relativeDirection")
        return WalkStep(
            metres = step.number("distance") ?: 0.0,
            levelA = step.number("fromLevel") ?: 0.0,
            levelB = step.number("toLevel") ?: 0.0,
            name = step.text("streetName").orEmpty(),
            from = points.first(),
            to = points.last(),
            stairs = direction == "STAIRS",
            lift = direction == "ELEVATOR",
        )
    }

    private fun stop(place: JsonObject): Stop {
        val name = place.text("name").orEmpty()
        return Stop(
            name = if (name == "START" || name == "END") "" else shortName(name),
            position = LatLon(place.number("lat") ?: 0.0, place.number("lon") ?: 0.0),
            arrival = place.time("arrival"),
            departure = place.time("departure"),
            platform = place.text("track")?.ifEmpty { null },
            level = place.number("level"),
            id = place.text("stopId"),
        )
    }

    /** "Vijzelgracht" for "Amsterdam, Vijzelgracht": the Dutch feed puts the town first. */
    fun shortName(name: String): String {
        val comma = name.indexOf(", ")
        return if (comma in 1 until name.length - 2) name.substring(comma + 2) else name
    }

    /** "00adef" as opaque ARGB; null for anything else. */
    private fun colour(hex: String): Int? =
        hex.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() }

    private fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()

    private fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.number(key: String): Double? = this[key]?.jsonPrimitive?.doubleOrNull

    private fun JsonObject.time(key: String): Instant? = text(key)?.let {
        try {
            Instant.parse(it)
        } catch (e: DateTimeParseException) {
            null
        }
    }
}
