package io.github.jsnjack.wristnav.live

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.BytesResponse
import io.github.jsnjack.wristnav.net.Http
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.net.UrlConnectionHttp
import io.github.jsnjack.wristnav.route.BRouterRouter
import io.github.jsnjack.wristnav.route.RouteException
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.UploadedProfile
import io.github.jsnjack.wristnav.route.WalkRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * The app's BRouter profiles on 9 walks and 9 rides in Amsterdam, against
 * the live brouter.de: `make route-check` (docs/routing.md, "Checking the
 * profiles"). It fails when a route grows more than 10% longer than on
 * 2026-12-10, skips a ferry it took, or leaves footpaths and cycle paths
 * for busy roads. Map data changes every week, so a failure is a reason
 * to look at the route, not proof of a bug.
 *
 * Only `make route-check` runs it: it needs the network and asks the
 * server 19 times, 2 s apart.
 */
class RouteQualityTest {
    private class Trip(val from: String, val to: String, val referenceMetres: Int, val referenceTurns: Int, val ferry: Boolean)

    /** One route as planned, and what its ways are (BRouter's tags). */
    private class Result(val mode: TravelMode, val trip: Trip, val route: WalkRoute, val metres: Int, val shares: Map<String, Double>) {
        fun share(kind: String) = shares[kind] ?: 0.0
    }

    private val places = mapOf(
        "Dam" to LatLon(52.3731, 4.89264),
        "Centraal" to LatLon(52.37886, 4.9003),
        "Rijksmuseum" to LatLon(52.35998, 4.8852),
        "Westerkerk" to LatLon(52.37466, 4.88393),
        "Artis" to LatLon(52.36603, 4.91647),
        "Leidseplein" to LatLon(52.36411, 4.88279),
        "Amstel station" to LatLon(52.3467, 4.91773),
        "Zuid station" to LatLon(52.33894, 4.87299),
        "Amsterdamse Bos" to LatLon(52.317, 4.84),
        "Buikslotermeerplein" to LatLon(52.4004, 4.9327),
        "Durgerdam" to LatLon(52.379, 4.9885),
        "Sloterdijk station" to LatLon(52.38895, 4.83784),
        "Muiderpoort station" to LatLon(52.3606, 4.9311),
        "Westergasfabriek" to LatLon(52.3863, 4.8738),
        "Vondelpark" to LatLon(52.358, 4.8686),
        "Amstelveen Stadshart" to LatLon(52.3027, 4.8623),
        "A'DAM Toren" to LatLon(52.3843, 4.902),
        "NDSM" to LatLon(52.401, 4.892),
        "Noorderpark" to LatLon(52.3905, 4.9225),
    )

    // Lengths and turns on 2026-12-10 with hiking-mountain and the ride profile.
    private val walks = listOf(
        Trip("Dam", "Centraal", 866, 5, ferry = false),
        Trip("Dam", "Rijksmuseum", 1828, 7, ferry = false),
        Trip("Westerkerk", "Artis", 2673, 17, ferry = false),
        Trip("Leidseplein", "Amstel station", 3853, 23, ferry = false),
        Trip("Zuid station", "Amsterdamse Bos", 4651, 25, ferry = false),
        Trip("Buikslotermeerplein", "Durgerdam", 5635, 30, ferry = false),
        Trip("A'DAM Toren", "Dam", 1710, 9, ferry = true),
        Trip("Buikslotermeerplein", "Centraal", 3910, 20, ferry = true),
        Trip("NDSM", "Centraal", 3734, 14, ferry = true),
    )
    private val rides = listOf(
        Trip("Dam", "Sloterdijk station", 5641, 17, ferry = false),
        Trip("Dam", "Rijksmuseum", 1837, 3, ferry = false),
        Trip("Centraal", "Zuid station", 5566, 18, ferry = false),
        Trip("Muiderpoort station", "Westergasfabriek", 5541, 20, ferry = false),
        Trip("Buikslotermeerplein", "Vondelpark", 7362, 27, ferry = true),
        Trip("Leidseplein", "Amstelveen Stadshart", 8928, 24, ferry = false),
        Trip("NDSM", "Dam", 4681, 13, ferry = true),
        Trip("Buikslotermeerplein", "Centraal", 3777, 13, ferry = true),
        Trip("Centraal", "Noorderpark", 2508, 9, ferry = true),
    )

    /** Passes requests on, asks BRouter for every way tag, and keeps the last answer. */
    private class Tagging(private val http: Http) : Http {
        var last: String = ""

        override suspend fun get(url: String, headers: Map<String, String>, followRedirects: Boolean, cache: Boolean): HttpResponse {
            val tagged = if (url.startsWith("https://brouter.de/brouter?")) "$url&profile:processUnusedTags=1" else url
            return http.get(tagged, headers, followRedirects, cache).also { last = it.body }
        }

        override suspend fun post(url: String, body: String, contentType: String, headers: Map<String, String>) =
            http.post(url, body, contentType, headers)

        override suspend fun getBytes(url: String, cache: Boolean): BytesResponse = http.getBytes(url, cache)
    }

    @Test
    fun theAppsProfilesStillGiveGoodRoutes() = runBlocking {
        val report = File(requireNotNull(System.getProperty("wristnav.liveRoutes")) { "run by make route-check" })
        report.parentFile?.mkdirs()
        // The upload replaces the same file on brouter.de each run.
        val idFile = File(report.parentFile, "brouter-profile-id")
        val http = Tagging(UrlConnectionHttp("Wristnav-route-check (+https://github.com/jsnjack/wristnav)", readTimeoutMs = 60_000))
        // Another version each run, so the profile is uploaded.
        var profile = idFile.takeIf(File::exists)?.let { UploadedProfile(it.readText().trim(), "") }
        val router = BRouterRouter(http, this, { profile }, { profile = it; idFile.writeText(it.id) })
        router.uploadRideProfile()?.join()

        val results = ArrayList<Result>()
        for ((mode, trips) in listOf(TravelMode.WALK to walks, TravelMode.CYCLE to rides)) {
            for (trip in trips) {
                if (results.isNotEmpty()) delay(PAUSE_MS)
                val route = plan(router, trip, mode)
                results.add(measure(mode, trip, route, http.last))
            }
        }
        val failures = check(results)
        report.writeText(table(results, failures))
        if (failures.isNotEmpty()) fail(failures.joinToString("\n", "${failures.size} problems (report: $report):\n"))
    }

    /** brouter.de turns away bursts with 403 or 400 now and then; one more try after a pause. */
    private suspend fun plan(router: BRouterRouter, trip: Trip, mode: TravelMode): WalkRoute {
        val from = places.getValue(trip.from)
        val to = places.getValue(trip.to)
        return try {
            router.route(from, to, null, mode)
        } catch (e: RouteException) {
            delay(RETRY_MS)
            router.route(from, to, null, mode)
        }
    }

    private fun measure(mode: TravelMode, trip: Trip, route: WalkRoute, body: String): Result {
        val properties = Json.parseToJsonElement(body).jsonObject["features"]!!.jsonArray[0].jsonObject["properties"]!!.jsonObject
        val rows = properties["messages"]!!.jsonArray.map { row -> row.jsonArray.map { it.jsonPrimitive.contentOrNull.orEmpty() } }
        val distance = rows[0].indexOf("Distance")
        val wayTags = rows[0].indexOf("WayTags")
        val metres = HashMap<String, Double>()
        var total = 0.0
        for (row in rows.drop(1)) {
            val d = row[distance].toDouble()
            val tags = row[wayTags].split(" ").filter { "=" in it }.associate { it.substringBefore("=") to it.substringAfter("=") }
            total += d
            for (kind in kinds(tags)) metres[kind] = (metres[kind] ?: 0.0) + d
        }
        val length = properties["track-length"]!!.jsonPrimitive.contentOrNull!!.toInt()
        return Result(mode, trip, route, length, metres.mapValues { it.value / maxOf(total, 1.0) })
    }

    /** The kinds of way a stretch counts as, from its OpenStreetMap tags. */
    private fun kinds(tags: Map<String, String>): List<String> {
        val highway = tags["highway"].orEmpty()
        val kinds = ArrayList<String>()
        if (tags["route"] == "ferry") kinds.add(FERRY)
        if (highway in setOf("footway", "pedestrian", "path", "steps", "living_street", "bridleway", "track")) kinds.add(FOOTPATH)
        val bikesAllowed = tags["bicycle"] in setOf("designated", "yes", "permissive")
        if (highway == "cycleway" || (highway in setOf("path", "footway", "pedestrian", "track") && bikesAllowed)) kinds.add(CYCLE_PATH)
        if (highway in setOf("footway", "pedestrian", "steps") && !bikesAllowed) kinds.add(WALK_THE_BIKE)
        if (highway.removeSuffix("_link") in setOf("primary", "secondary", "tertiary", "trunk") || highway == "busway") kinds.add(BUSY_ROAD)
        if ((tags["estimated_traffic_class"]?.toIntOrNull() ?: 0) >= 5) kinds.add(BUSY_TRAFFIC)
        return kinds
    }

    private fun check(results: List<Result>): List<String> {
        val failures = ArrayList<String>()
        for (r in results) {
            val name = "${r.mode.name.lowercase()} ${r.trip.from} → ${r.trip.to}"
            if (r.metres > r.trip.referenceMetres * MAX_GROWTH) {
                failures.add("$name: ${r.metres} m, more than 10% over ${r.trip.referenceMetres} m")
            }
            if (r.trip.ferry && r.share(FERRY) == 0.0) failures.add("$name: no longer takes the ferry")
        }
        for (mode in TravelMode.entries) {
            val own = results.filter { it.mode == mode }
            if (own.isEmpty()) continue
            val turns = own.sumOf { it.route.turnCount }
            val reference = own.sumOf { it.trip.referenceTurns }
            if (turns > reference * MAX_GROWTH) failures.add("${mode.name.lowercase()}s: $turns turns, more than 10% over $reference")
        }
        val walks = results.filter { it.mode == TravelMode.WALK }
        val rides = results.filter { it.mode == TravelMode.CYCLE }
        fun share(list: List<Result>, kind: String) = list.sumOf { it.share(kind) * it.metres } / list.sumOf { it.metres }
        if (share(walks, FOOTPATH) < MIN_FOOTPATH) failures.add("walks: ${percent(share(walks, FOOTPATH))} on footpaths, under ${percent(MIN_FOOTPATH)}")
        if (share(walks, BUSY_ROAD) > MAX_BUSY) failures.add("walks: ${percent(share(walks, BUSY_ROAD))} along busy roads, over ${percent(MAX_BUSY)}")
        if (share(rides, CYCLE_PATH) < MIN_CYCLE_PATH) failures.add("rides: ${percent(share(rides, CYCLE_PATH))} on cycle paths, under ${percent(MIN_CYCLE_PATH)}")
        if (share(rides, BUSY_TRAFFIC) > MAX_BUSY) failures.add("rides: ${percent(share(rides, BUSY_TRAFFIC))} in busy traffic, over ${percent(MAX_BUSY)}")
        if (share(rides, WALK_THE_BIKE) > MAX_BUSY) failures.add("rides: ${percent(share(rides, WALK_THE_BIKE))} walking the bike, over ${percent(MAX_BUSY)}")
        return failures
    }

    private fun table(results: List<Result>, failures: List<String>): String = buildString {
        appendLine("# BRouter route check, ${java.time.LocalDate.now()}")
        appendLine()
        appendLine("| Mode | Trip | Length (on 2026-12-10) | Turns (then) | Ferry | Footpath | Cycle path | Busy road | Busy traffic |")
        appendLine("|---|---|---|---|---|---|---|---|---|")
        for (r in results) {
            val ferry = if (r.share(FERRY) > 0) "yes" else if (r.trip.ferry) "**no**" else ""
            appendLine(
                "| ${r.mode.name.lowercase()} | ${r.trip.from} → ${r.trip.to} | ${km(r.metres)} (${km(r.trip.referenceMetres)}) " +
                    "| ${r.route.turnCount} (${r.trip.referenceTurns}) | $ferry | ${percent(r.share(FOOTPATH))} | ${percent(r.share(CYCLE_PATH))} " +
                    "| ${percent(r.share(BUSY_ROAD))} | ${percent(r.share(BUSY_TRAFFIC))} |",
            )
        }
        appendLine()
        if (failures.isEmpty()) appendLine("All checks passed.") else failures.forEach { appendLine("- $it") }
    }

    private fun km(metres: Int) = String.format(Locale.ROOT, "%.2f km", metres / 1000.0)

    private fun percent(share: Double) = String.format(Locale.ROOT, "%.0f%%", share * 100)

    private companion object {
        const val PAUSE_MS = 2_000L
        const val RETRY_MS = 15_000L
        const val MAX_GROWTH = 1.10
        const val MIN_FOOTPATH = 0.50
        const val MIN_CYCLE_PATH = 0.60
        const val MAX_BUSY = 0.04
        const val FERRY = "ferry"
        const val FOOTPATH = "footpath"
        const val CYCLE_PATH = "cycle path"
        const val WALK_THE_BIKE = "walk the bike"
        const val BUSY_ROAD = "busy road"
        const val BUSY_TRAFFIC = "busy traffic"
    }
}
