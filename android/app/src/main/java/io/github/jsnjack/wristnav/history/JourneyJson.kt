package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Polyline
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.watch.RideTaken
import io.github.jsnjack.wristnav.watch.RideTotals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.time.Instant

/**
 * A journey as JSON, one file each (FileJourneyStore): times in
 * milliseconds since 1970, routes and the way walked as encoded polylines
 * with six decimals, about 5 KB a journey. The times the way walked was
 * reached go in "walkedAt", part by part: the first in seconds since 1970,
 * then the seconds from each point to the next, about 1.5 KB more.
 */
object JourneyJson {
    private const val PRECISION = 6

    fun encode(j: Journey): String = buildJsonObject {
        put("id", JsonPrimitive(j.id))
        put("sent", JsonPrimitive(j.sent.toEpochMilli()))
        put("mode", JsonPrimitive(j.mode.name))
        put("destination", place(j.destination))
        put("planned", JsonPrimitive(Polyline.encode(j.planned, PRECISION)))
        put("plannedMetres", JsonPrimitive(j.plannedMetres))
        if (j.plannedSeconds > 0) put("plannedSeconds", JsonPrimitive(j.plannedSeconds))
        j.title?.let { put("title", JsonPrimitive(it)) }
        if (j.run) put("run", JsonPrimitive(true))
        put(
            "rides",
            buildJsonArray {
                j.rides.forEach { ride ->
                    add(
                        buildJsonObject {
                            put("board", JsonPrimitive(ride.board))
                            put("alight", JsonPrimitive(ride.alight))
                            put("line", JsonPrimitive(ride.line))
                            ride.colour?.let { put("colour", JsonPrimitive(it)) }
                            ride.kind?.let { put("kind", JsonPrimitive(it.name)) }
                        },
                    )
                }
            },
        )
        j.provider?.let { put("provider", JsonPrimitive(it.name)) }
        if (j.isTrack) put("track", JsonPrimitive(true))
        put("routes", buildJsonArray { j.routeIds.forEach { add(JsonPrimitive(it)) } })
        put("events", buildJsonArray { j.events.forEach { add(event(it)) } })
        j.recorded?.let { put("recorded", recorded(it)) }
        put("walked", buildJsonArray { j.walked.forEach { add(JsonPrimitive(Polyline.encode(it, PRECISION))) } })
        val times = j.walkedTimes
        if (times.any { it.isNotEmpty() }) put("walkedAt", buildJsonArray { times.forEach { add(seconds(it)) } })
    }.toString()

    /** What [encode] wrote; null when it is not a journey. */
    fun decode(text: String): Journey? {
        val o = try {
            Json.parseToJsonElement(text).jsonObject
        } catch (e: IllegalArgumentException) {
            return null
        }
        val destination = place(o["destination"] as? JsonObject) ?: return null
        val walked = o.array("walked").map { (it as? JsonPrimitive)?.contentOrNull?.let(::points).orEmpty() }
        val walkedAt = o.array("walkedAt").map { times(it as? JsonArray) }
        val kept = walked.indices.filter { walked[it].size >= 2 }
        return Journey(
            id = o.long("id") ?: return null,
            sent = Instant.ofEpochMilli(o.long("sent") ?: return null),
            mode = TravelMode.entries.firstOrNull { it.name == o.string("mode") } ?: TravelMode.WALK,
            destination = destination,
            planned = o.string("planned")?.let(::points).orEmpty(),
            plannedMetres = o.double("plannedMetres") ?: 0.0,
            plannedSeconds = o.double("plannedSeconds") ?: 0.0,
            rides = o.array("rides").mapNotNull { element ->
                val ride = element as? JsonObject ?: return@mapNotNull null
                JourneyRide(ride.int("board") ?: return@mapNotNull null, ride.int("alight") ?: return@mapNotNull null, ride.string("line").orEmpty(), ride.int("colour"), ride.kind())
            },
            provider = Provider.entries.firstOrNull { it.name == o.string("provider") },
            isTrack = (o["track"] as? JsonPrimitive)?.booleanOrNull == true,
            routeIds = o.array("routes").mapNotNull { (it as? JsonPrimitive)?.intOrNull },
            events = o.array("events").mapNotNull { event(it as? JsonObject) },
            recorded = recorded(o["recorded"] as? JsonObject),
            walked = kept.map { walked[it] },
            walkedAt = kept.map { walkedAt.getOrNull(it).orEmpty() },
            title = o.string("title"),
            run = (o["run"] as? JsonPrimitive)?.booleanOrNull == true,
        )
    }

    private fun place(p: Place) = buildJsonObject {
        put("name", JsonPrimitive(p.name))
        put("lat", JsonPrimitive(p.position.lat))
        put("lon", JsonPrimitive(p.position.lon))
        p.address?.let { put("address", JsonPrimitive(it)) }
    }

    private fun place(o: JsonObject?): Place? {
        o ?: return null
        return Place(o.string("name") ?: return null, LatLon(o.double("lat") ?: return null, o.double("lon") ?: return null), o.string("address"))
    }

    private fun event(e: JourneyEvent) = buildJsonObject {
        put("at", JsonPrimitive(e.at.toEpochMilli()))
        put("kind", JsonPrimitive(e.kind.name))
        e.metres?.let { put("metres", JsonPrimitive(it)) }
        e.position?.let {
            put("lat", JsonPrimitive(it.lat))
            put("lon", JsonPrimitive(it.lon))
        }
        e.name?.let { put("name", JsonPrimitive(it)) }
        e.provider?.let { put("provider", JsonPrimitive(it.name)) }
    }

    private fun event(o: JsonObject?): JourneyEvent? {
        o ?: return null
        val lat = o.double("lat")
        val lon = o.double("lon")
        return JourneyEvent(
            at = Instant.ofEpochMilli(o.long("at") ?: return null),
            kind = JourneyEvent.Kind.entries.firstOrNull { it.name == o.string("kind") } ?: return null,
            metres = o.double("metres"),
            position = if (lat != null && lon != null) LatLon(lat, lon) else null,
            name = o.string("name"),
            provider = Provider.entries.firstOrNull { it.name == o.string("provider") },
        )
    }

    private fun recorded(r: Recorded) = buildJsonObject {
        put("start", JsonPrimitive(r.start.toEpochMilli()))
        put("end", JsonPrimitive(r.end.toEpochMilli()))
        put("metres", JsonPrimitive(r.distanceMetres))
        put("timer", JsonPrimitive(r.timerSeconds))
        put("aboard", JsonPrimitive(r.aboardSeconds))
        r.averageHeartRate?.let { put("heartRate", JsonPrimitive(it)) }
        r.maxHeartRate?.let { put("maxHeartRate", JsonPrimitive(it)) }
        r.ascentMetres?.let { put("ascent", JsonPrimitive(it)) }
        r.arrived?.let { put("arrived", JsonPrimitive(it.toEpochMilli())) }
        put("ride", JsonPrimitive(r.ride))
        put("garmin", JsonPrimitive(r.keptOnGarmin))
        put("recordings", buildJsonArray { r.recordings.forEach { add(JsonPrimitive(it.toEpochMilli())) } })
        if (r.diagnostics.isNotEmpty()) put("diagnostics", buildJsonObject {
            r.diagnostics.forEach { (start, totals) -> put(start.toEpochMilli().toString(), JsonPrimitive(totals.encode())) }
        })
        if (r.rides.isNotEmpty()) put("rides", buildJsonArray { r.rides.forEach { add(taken(it)) } })
    }

    private fun taken(r: RideTaken) = buildJsonObject {
        put("kind", JsonPrimitive(r.kind.name))
        put("line", JsonPrimitive(r.line))
        put("headsign", JsonPrimitive(r.headsign))
        r.colour?.let { put("colour", JsonPrimitive(it)) }
        r.platform?.let { put("platform", JsonPrimitive(it)) }
        put("from", JsonPrimitive(r.from))
        put("to", JsonPrimitive(r.to))
        put("boarded", JsonPrimitive(r.boarded.epochSecond))
        put("left", JsonPrimitive(r.left.epochSecond))
    }

    private fun taken(o: JsonObject?): RideTaken? {
        o ?: return null
        return RideTaken(
            kind = o.kind() ?: TransitKind.OTHER,
            line = o.string("line") ?: return null,
            headsign = o.string("headsign").orEmpty(),
            colour = o.int("colour"),
            platform = o.string("platform"),
            from = o.string("from").orEmpty(),
            to = o.string("to").orEmpty(),
            boarded = Instant.ofEpochSecond(o.long("boarded") ?: return null),
            left = Instant.ofEpochSecond(o.long("left") ?: return null),
        )
    }

    private fun recorded(o: JsonObject?): Recorded? {
        o ?: return null
        val start = Instant.ofEpochMilli(o.long("start") ?: return null)
        return Recorded(
            start = start,
            end = Instant.ofEpochMilli(o.long("end") ?: return null),
            distanceMetres = o.double("metres") ?: 0.0,
            timerSeconds = o.long("timer") ?: 0,
            aboardSeconds = o.long("aboard") ?: 0,
            averageHeartRate = o.int("heartRate"),
            maxHeartRate = o.int("maxHeartRate"),
            ascentMetres = o.int("ascent"),
            arrived = o.long("arrived")?.let(Instant::ofEpochMilli),
            ride = (o["ride"] as? JsonPrimitive)?.booleanOrNull == true,
            keptOnGarmin = (o["garmin"] as? JsonPrimitive)?.booleanOrNull == true,
            diagnostics = (o["diagnostics"] as? JsonObject).orEmpty().mapNotNull { (key, value) ->
                val at = key.toLongOrNull() ?: return@mapNotNull null
                val totals = RideTotals.parse((value as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null) ?: return@mapNotNull null
                Instant.ofEpochMilli(at) to totals
            }.toMap(),
            recordings = o.array("recordings").mapNotNull { (it as? JsonPrimitive)?.longOrNull?.let(Instant::ofEpochMilli) }.ifEmpty { listOf(start) },
            rides = o.array("rides").mapNotNull { taken(it as? JsonObject) },
        )
    }

    /** A part's times: the first in seconds since 1970, then the seconds since the one before. */
    private fun seconds(times: List<Instant>) = buildJsonArray {
        times.forEachIndexed { i, at -> add(JsonPrimitive(if (i == 0) at.epochSecond else at.epochSecond - times[i - 1].epochSecond)) }
    }

    /** What [seconds] wrote; empty when any of it is not a number. */
    private fun times(array: JsonArray?): List<Instant> {
        val numbers = array.orEmpty().map { (it as? JsonPrimitive)?.longOrNull ?: return emptyList() }
        var second = 0L
        return numbers.mapIndexed { i, n ->
            second = if (i == 0) n else second + n
            Instant.ofEpochSecond(second)
        }
    }

    private fun points(encoded: String): List<LatLon> = try {
        Polyline.decode(encoded, PRECISION)
    } catch (e: RuntimeException) {
        emptyList()
    }

    private fun JsonObject.primitive(key: String): JsonPrimitive? = this[key] as? JsonPrimitive

    private fun JsonObject.string(key: String): String? = primitive(key)?.contentOrNull

    private fun JsonObject.kind(): TransitKind? = TransitKind.entries.firstOrNull { it.name == string("kind") }

    private fun JsonObject.long(key: String): Long? = primitive(key)?.longOrNull

    private fun JsonObject.int(key: String): Int? = primitive(key)?.intOrNull

    private fun JsonObject.double(key: String): Double? = primitive(key)?.doubleOrNull

    private fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
}
