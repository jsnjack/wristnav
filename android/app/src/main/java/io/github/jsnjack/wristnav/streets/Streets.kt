package io.github.jsnjack.wristnav.streets

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale

/** Street kinds shared with the watch (watch/source/Streets.mc). */
enum class StreetKind(val code: Int) { MAIN(0), MINOR(1), PATH(2) }

/** One OpenStreetMap way: a street or path. */
data class Way(val kind: StreetKind, val points: List<LatLon>)

class StreetsException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Downloads the streets near a route. */
fun interface StreetSource {
    suspend fun fetch(line: List<LatLon>, radiusMetres: Int): List<Way>
}

/**
 * Streets from OpenStreetMap through the public Overpass API (docs/streets.md).
 * Tries each server in turn; the public servers are often slow or busy.
 */
class OverpassStreets(private val http: Http, private val servers: List<String> = Overpass.SERVERS) : StreetSource {
    override suspend fun fetch(line: List<LatLon>, radiusMetres: Int): List<Way> {
        val body = "data=" + URLEncoder.encode(Overpass.query(line, radiusMetres), "UTF-8")
        var last: Exception? = null
        for (server in servers) {
            try {
                val response = http.post(server, body, "application/x-www-form-urlencoded")
                if (response.code != 200) throw StreetsException("$server answered ${response.code}")
                return Overpass.parse(response.body)
            } catch (e: IOException) {
                last = e
            } catch (e: StreetsException) {
                last = e
            }
        }
        throw StreetsException("no Overpass server answered", last)
    }
}

object Overpass {
    /** overpass.private.coffee and overpass.kumi.systems failed on 2026-12-06 (docs/streets.md). */
    val SERVERS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
    )

    /** At most this many route points go into a query; more only lengthen it. */
    const val MAX_QUERY_POINTS = 120

    private const val HIGHWAYS = "trunk|trunk_link|primary|primary_link|secondary|secondary_link|" +
        "tertiary|tertiary_link|unclassified|residential|living_street|pedestrian|service|road|" +
        "footway|path|steps|cycleway|track|bridleway"

    /**
     * Ways within [radius] metres of the line. Pavements and crossings mapped
     * as separate lines, driveways and car-park lanes are left out: they would
     * draw every street two or three times on the watch.
     */
    fun query(line: List<LatLon>, radius: Int): String {
        val step = maxOf(1, (line.size + MAX_QUERY_POINTS - 1) / MAX_QUERY_POINTS)
        val sampled = line.filterIndexed { i, _ -> i % step == 0 || i == line.size - 1 }
        val around = sampled.joinToString(",") { "%.5f,%.5f".format(Locale.ROOT, it.lat, it.lon) }
        return "[out:json][timeout:45];" +
            "way[\"highway\"~\"^($HIGHWAYS)$\"]" +
            "[\"footway\"!~\"^(sidewalk|crossing)$\"][\"path\"!~\"^(sidewalk|crossing)$\"]" +
            "[\"cycleway\"!~\"^(sidewalk|crossing)$\"]" +
            "[\"service\"!~\"^(driveway|parking_aisle|drive-through)$\"]" +
            "[\"area\"!=\"yes\"][\"access\"!~\"^(private|no)$\"]" +
            "(around:$radius,$around);out geom qt;"
    }

    fun kindOf(highway: String?): StreetKind? = when (highway?.removeSuffix("_link")) {
        "trunk", "primary", "secondary", "tertiary" -> StreetKind.MAIN
        "unclassified", "residential", "living_street", "pedestrian", "service", "road" -> StreetKind.MINOR
        "footway", "path", "steps", "cycleway", "track", "bridleway" -> StreetKind.PATH
        else -> null
    }

    /** Parses an `out geom` answer. Busy servers answer with an HTML page or a remark. */
    fun parse(body: String): List<Way> {
        val root = try {
            Json.parseToJsonElement(body).jsonObject
        } catch (e: IllegalArgumentException) {
            throw StreetsException("Overpass sent no JSON", e)
        }
        val remark = root["remark"]?.jsonPrimitive?.contentOrNull
        if (remark != null && remark.contains("error", ignoreCase = true)) {
            throw StreetsException("Overpass: $remark")
        }
        val elements = root["elements"]?.jsonArray ?: throw StreetsException("Overpass answer has no elements")
        return elements.mapNotNull { element ->
            val way = element as? JsonObject ?: return@mapNotNull null
            val tags = way["tags"] as? JsonObject
            val kind = kindOf(tags?.get("highway")?.jsonPrimitive?.contentOrNull) ?: return@mapNotNull null
            val points = (way["geometry"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { node ->
                val o = node as? JsonObject ?: return@mapNotNull null
                val lat = o["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val lon = o["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                LatLon(lat, lon)
            }.orEmpty()
            if (points.size >= 2) Way(kind, points) else null
        }
    }
}
