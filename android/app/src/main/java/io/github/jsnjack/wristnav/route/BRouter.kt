package io.github.jsnjack.wristnav.route

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.Http
import io.github.jsnjack.wristnav.net.HttpResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale

/** A ride profile on brouter.de: its [id] there, and the [version] of the text it was uploaded with. */
data class UploadedProfile(val id: String, val version: String)

/**
 * Walking and cycling routes from the public BRouter server (brouter.de),
 * run by BRouter's author and used by wahoo-share (docs/routing.md). Free
 * and without a key.
 *
 * A ride uses Wristnav's own profile ([BRouter.RIDE_PROFILE_FILE]), which is
 * uploaded once and again only when the app brings another version or
 * brouter.de has lost it. [loadProfile] and [saveProfile] keep its id there,
 * so each upload replaces the last instead of adding a file. An upload takes
 * over 2 s, so no ride waits for it: it runs in [scope], where it also
 * outlives a route that another server answered first, and the ride takes
 * [BRouter.FALLBACK_RIDE_PROFILE] meanwhile.
 */
class BRouterRouter(
    private val http: Http,
    private val scope: CoroutineScope? = null,
    private val loadProfile: () -> UploadedProfile? = { null },
    private val saveProfile: (UploadedProfile) -> Unit = {},
) : Router {
    private var uploading: Job? = null

    /** brouter.de answered 500 for the profile [loadProfile] names. */
    private var lost = false

    override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode): WalkRoute {
        // BRouter has no limit of its own and takes seconds for a long route.
        if (Geometry.metres(from, to) > BRouter.MAX_METRES) {
            throw RouteException(RouteException.Reason.TOO_FAR, "BRouter: more than 100 km away")
        }
        if (mode != TravelMode.CYCLE) return request(BRouter.url(from, to, bearing, BRouter.PROFILE))
        rideProfile()?.let { profile ->
            val response = get(BRouter.url(from, to, bearing, profile))
            if (response.code != 500) return parse(response)
            lost = true
        }
        uploadRideProfile()
        return request(BRouter.url(from, to, bearing, BRouter.FALLBACK_RIDE_PROFILE))
    }

    /** The id of this version's ride profile on brouter.de, or null when it needs an upload. */
    private fun rideProfile(): String? =
        loadProfile()?.takeIf { !lost && it.version == BRouter.rideProfileVersion && BRouter.isProfileId(it.id) }?.id

    /**
     * Uploads the ride profile in the background unless brouter.de has it or
     * an upload is under way, which it returns. The app calls it when it
     * starts, so the first ride finds the profile there.
     */
    fun uploadRideProfile(): Job? {
        if (rideProfile() != null) return null
        uploading?.takeIf { it.isActive }?.let { return it }
        uploading = scope?.launch {
            val target = loadProfile()?.id?.takeIf(BRouter::isProfileId)
            val response = try {
                http.post(BRouter.uploadUrl(target), BRouter.rideProfileText, "text/plain; charset=UTF-8")
            } catch (e: IOException) {
                return@launch
            }
            val id = BRouter.uploadedId(response) ?: return@launch
            saveProfile(UploadedProfile(id, BRouter.rideProfileVersion))
            lost = false
        }
        return uploading
    }

    private suspend fun request(url: String): WalkRoute = parse(get(url))

    private suspend fun get(url: String): HttpResponse = try {
        http.get(url)
    } catch (e: IOException) {
        throw RouteException(RouteException.Reason.NETWORK, "BRouter unreachable", e)
    }

    private fun parse(response: HttpResponse): WalkRoute {
        if (response.code in 400..499 && response.code != 429) throw BRouter.failure(response.body)
        failureFor(response.code, "BRouter")?.let { throw it }
        return BRouter.parse(response.body)
    }
}

object BRouter {
    private const val BASE = "https://brouter.de/brouter"

    /**
     * BRouter's walking profile, which suits a town walk too: its bonus for
     * marked walking routes keeps walks on footpaths and away from noise.
     * "hiking-beta" gives no turn instructions.
     */
    const val PROFILE = "hiking-mountain"

    /**
     * Wristnav's ride profile, a resource: BRouter's "trekking" without the
     * detours to marked cycle routes, away from heavy traffic, and taking
     * ferries such as Amsterdam's across the IJ, which "trekking" avoids.
     */
    const val RIDE_PROFILE_FILE = "/brouter/wristnav-ride.brf"

    /** For a ride while brouter.de does not have the profile: the standard profile that takes ferries and avoids traffic. */
    const val FALLBACK_RIDE_PROFILE = "fastbike-lowtraffic"

    /** The text of [RIDE_PROFILE_FILE]. */
    val rideProfileText: String by lazy {
        requireNotNull(BRouter::class.java.getResource(RIDE_PROFILE_FILE)) { "missing $RIDE_PROFILE_FILE" }.readText()
    }

    /** Changes with [rideProfileText], so an update of the app uploads its new profile. */
    val rideProfileVersion: String by lazy { Integer.toHexString(rideProfileText.hashCode()) }

    /** brouter.de's name for an uploaded profile. */
    private val PROFILE_ID = Regex("custom_[0-9]{1,19}")

    /** The same limit as Valhalla's: farther places fail without a request. */
    const val MAX_METRES = 100_000.0

    /** Turns closer together than this become one, or none when they cancel out (a jog across a square). */
    const val MERGE_METRES = 10.0

    /** Its answers to a place with no path near it, or no path between the two. */
    private val NO_ROUTE = listOf("not mapped", "no track found", "island", "datafile")

    fun url(from: LatLon, to: LatLon, bearing: Int?, profile: String = PROFILE): String {
        // %7C is "|", which BRouter puts between positions.
        val positions = String.format(Locale.ROOT, "%.6f,%.6f%%7C%.6f,%.6f", from.lon, from.lat, to.lon, to.lat)
        // "direction" is a preference for the start; "heading" would force it.
        val direction = if (bearing != null) "&direction=${Math.floorMod(bearing, 360)}" else ""
        return "$BASE?lonlats=$positions&profile=$profile&alternativeidx=0&format=geojson&timode=2$direction"
    }

    /** Where a profile is uploaded: a new file, or over the one named [id]. */
    fun uploadUrl(id: String?): String = if (id == null) "$BASE/profile" else "$BASE/profile/$id"

    fun isProfileId(id: String): Boolean = PROFILE_ID.matches(id)

    /**
     * The id in an upload's answer, `{"profileid": "custom_…"}`; null when
     * the answer is not 200 or names an error, as for a profile that does
     * not parse.
     */
    fun uploadedId(response: HttpResponse): String? {
        if (response.code != 200) return null
        val answer = try {
            Json.parseToJsonElement(response.body) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        } ?: return null
        if (answer["error"] != null) return null
        return answer["profileid"]?.jsonPrimitive?.contentOrNull?.takeIf(::isProfileId)
    }

    /** The failure a 4xx answer describes in its plain-text message. */
    fun failure(body: String): RouteException {
        val text = body.trim().take(120)
        return if (NO_ROUTE.any { text.contains(it, ignoreCase = true) }) {
            RouteException(RouteException.Reason.NO_ROUTE, "BRouter found no way: $text")
        } else {
            RouteException(RouteException.Reason.SERVICE_DOWN, "BRouter refused the request: $text")
        }
    }

    /**
     * Parses a GeoJSON route. Each voice hint names the index of its route
     * point, so every turn falls exactly on a route point. BRouter has no
     * street names.
     */
    fun parse(body: String): WalkRoute {
        val feature = try {
            Json.parseToJsonElement(body).jsonObject["features"]?.jsonArray?.firstOrNull()?.jsonObject
        } catch (e: IllegalArgumentException) {
            throw RouteException(RouteException.Reason.SERVICE_DOWN, "BRouter sent no JSON", e)
        } ?: throw RouteException(RouteException.Reason.SERVICE_DOWN, "BRouter sent no route")
        val coordinates = (feature["geometry"] as? JsonObject)?.get("coordinates") as? JsonArray
            ?: throw RouteException(RouteException.Reason.SERVICE_DOWN, "BRouter sent no line")
        val properties = feature["properties"] as? JsonObject ?: JsonObject(emptyMap())

        // Repeated points are dropped; [index] maps BRouter's point numbers to ours.
        val points = ArrayList<LatLon>()
        val index = IntArray(coordinates.size)
        coordinates.forEachIndexed { i, element ->
            val pair = element as? JsonArray
            val lon = pair?.getOrNull(0)?.jsonPrimitive?.doubleOrNull
            val lat = pair?.getOrNull(1)?.jsonPrimitive?.doubleOrNull
            if (lon != null && lat != null && LatLon(lat, lon) != points.lastOrNull()) points.add(LatLon(lat, lon))
            index[i] = maxOf(0, points.size - 1)
        }
        if (points.size < 2) throw RouteException(RouteException.Reason.NO_ROUTE, "BRouter route has no line")

        val along = DoubleArray(points.size)
        for (i in 1 until points.size) along[i] = along[i - 1] + Geometry.metres(points[i - 1], points[i])

        val kept = ArrayList<Hint>()
        for (raw in (properties["voicehints"] as? JsonArray).orEmpty()) {
            val hint = raw as? JsonArray ?: continue
            val at = hint.getOrNull(0)?.jsonPrimitive?.intOrNull?.takeIf { it in index.indices } ?: continue
            val command = hint.getOrNull(1)?.jsonPrimitive?.intOrNull ?: continue
            val angle = hint.getOrNull(4)?.jsonPrimitive?.doubleOrNull ?: 0.0
            val code = turnFor(command, angle) ?: continue
            val exit = hint.getOrNull(2)?.jsonPrimitive?.intOrNull ?: 0
            val ring = when (command) {
                ROUNDABOUT -> Roundabout(exit)
                ROUNDABOUT_LEFT -> Roundabout(exit, clockwise = true)
                else -> null
            }
            val next = Hint(index[at], code, angle, ring)
            val last = kept.lastOrNull()
            if (last != null && along[next.index] - along[last.index] < MERGE_METRES) {
                kept.removeAt(kept.size - 1)
                val sum = last.angle + next.angle
                // A jog next to a roundabout is still the roundabout.
                val ring = last.ring ?: next.ring
                val merged = if (ring != null) TurnCode.atRoundabout(sum) else TurnCode.fromAngle(sum)
                merged?.let { kept.add(Hint(last.index, it, sum, ring)) }
            } else {
                kept.add(next)
            }
        }
        val turns = kept.filter { it.index in 1 until points.size - 1 }.map { hint ->
            Turn(hint.index, hint.code, hint.ring?.let { Turn.roundaboutName(it.exit, "") }.orEmpty(), hint.ring)
        }
        return WalkRoute(
            points = points,
            turns = WalkRoute.withArrival(points, Turns.tidy(points, turns)),
            distanceMetres = number(properties["track-length"]) ?: along.last(),
            durationSeconds = number(properties["total-time"]) ?: (along.last() / WALKING_SPEED),
            provider = Provider.BROUTER,
        )
    }

    /** BRouter's command numbers (btools.router.VoiceHint) as watch turns; null for no turn. */
    fun turnFor(command: Int, angle: Double): TurnCode? = when (command) {
        2 -> TurnCode.LEFT
        3 -> TurnCode.SLIGHT_LEFT
        4 -> TurnCode.SHARP_LEFT
        5 -> TurnCode.RIGHT
        6 -> TurnCode.SLIGHT_RIGHT
        7 -> TurnCode.SHARP_RIGHT
        // Keep left or right at a fork, and exits.
        8, 17 -> TurnCode.SLIGHT_LEFT
        9, 18 -> TurnCode.SLIGHT_RIGHT
        10, 11, 15 -> TurnCode.U_TURN
        // Roundabouts: the angle from the way in to the way out.
        ROUNDABOUT, ROUNDABOUT_LEFT -> TurnCode.atRoundabout(angle)
        // Continue, off route, beeline.
        else -> null
    }

    /** BRouter writes its totals as strings. */
    private fun number(element: kotlinx.serialization.json.JsonElement?): Double? =
        element?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()

    /** [ring] is set for a roundabout turn, null for any other. */
    private class Hint(val index: Int, val code: TurnCode, val angle: Double, val ring: Roundabout?)

    /** BRouter's roundabout commands: RNDB, and RNLB where traffic keeps left. */
    private const val ROUNDABOUT = 13
    private const val ROUNDABOUT_LEFT = 14

    /** 5 km/h, for an answer without a total time. */
    private const val WALKING_SPEED = 5.0 / 3.6
}
