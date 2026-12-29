package io.github.jsnjack.wristnav.screenshots

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.jsnjack.wristnav.SearchState
import io.github.jsnjack.wristnav.Sending
import io.github.jsnjack.wristnav.SettingsValues
import io.github.jsnjack.wristnav.WatchLink
import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.history.HistoryBook
import io.github.jsnjack.wristnav.history.Journey
import io.github.jsnjack.wristnav.history.JourneyEvent
import io.github.jsnjack.wristnav.history.Recorded
import io.github.jsnjack.wristnav.history.SketchFrame
import io.github.jsnjack.wristnav.nav.Delivery
import io.github.jsnjack.wristnav.nav.ModePlans
import io.github.jsnjack.wristnav.nav.ModeTime
import io.github.jsnjack.wristnav.nav.ModeTimes
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.NextRoute
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.nav.Problem
import io.github.jsnjack.wristnav.nav.StreetsStatus
import io.github.jsnjack.wristnav.net.BytesResponse
import io.github.jsnjack.wristnav.net.Http
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.Valhalla
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.search.Favourite
import io.github.jsnjack.wristnav.search.FavouriteKind
import io.github.jsnjack.wristnav.search.SavedPlaces
import io.github.jsnjack.wristnav.search.SavedRoute
import io.github.jsnjack.wristnav.streets.TileStreets
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.ui.CyclingColor
import io.github.jsnjack.wristnav.ui.HereColor
import io.github.jsnjack.wristnav.ui.HistoryActions
import io.github.jsnjack.wristnav.ui.HistoryScreen
import io.github.jsnjack.wristnav.ui.JourneyScreen
import io.github.jsnjack.wristnav.ui.MainActions
import io.github.jsnjack.wristnav.ui.MainScreen
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.TripRoute
import io.github.jsnjack.wristnav.ui.MainUi
import io.github.jsnjack.wristnav.ui.MapModel
import io.github.jsnjack.wristnav.ui.RerouteColor
import io.github.jsnjack.wristnav.ui.Sketches
import io.github.jsnjack.wristnav.ui.StopColor
import io.github.jsnjack.wristnav.ui.RouteColor
import io.github.jsnjack.wristnav.ui.SavedRoutesActions
import io.github.jsnjack.wristnav.ui.SavedRoutesScreen
import io.github.jsnjack.wristnav.ui.TileSketches
import io.github.jsnjack.wristnav.ui.routeColor
import io.github.jsnjack.wristnav.ui.WalkedColor
import io.github.jsnjack.wristnav.watch.RideTaken
import io.github.jsnjack.wristnav.watch.RideTotals
import io.github.jsnjack.wristnav.watch.WatchSummary
import io.github.jsnjack.wristnav.ui.PhoneGpsDialog
import io.github.jsnjack.wristnav.ui.SettingsScreen
import io.github.jsnjack.wristnav.ui.WristnavTheme
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val LIGHT = "w411dp-h891dp-port-notnight-420dpi"
private const val DARK = "w411dp-h891dp-port-night-420dpi"

/**
 * Renders the phone screens with made-up state, as a Galaxy A56 shows them,
 * into the directory `make phone-screenshots` names. They are for looking at:
 * nothing compares them. MapLibre's native renderer does not run on the JVM,
 * so the map is a picture: OpenFreeMap rendered by `make phone-maps`
 * (scripts/phone-maps.mjs) for exactly what the screen shows, or a drawn
 * stand-in until it has been.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = LIGHT)
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun start() = capture("1-start") { Main(MainUi(watch = connected, here = dam)) }

    @Test
    fun startFavourites() = capture("1-start-favourites") {
        // History's row names the last walk, with its mode.
        Main(MainUi(watch = connected, here = dam, saved = saved, lastJourney = journeys().first()))
    }

    @Test
    fun savedPlaces() {
        // The search bar tapped with nothing typed: favourites, then recent destinations.
        compose.setContent { Screen { Main(MainUi(watch = connected, here = dam, saved = saved)) } }
        compose.onNodeWithText("Search a place or address").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("2-saved-places"))
    }

    @Test
    fun suggestions() {
        val search = SearchState(suggestions = suggestions)
        compose.setContent { Screen { Main(MainUi(search = search, watch = connected, here = dam)) } }
        compose.onNodeWithText("Search a place or address").performClick()
        compose.onNodeWithText("Search a place or address").performTextInput("albert heijn")
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("2-suggestions"))
    }

    @Test
    fun startSavedRoutes() = capture("1-start-saved-routes") {
        Main(MainUi(watch = connected, here = dam, saved = withRoutes, lastJourney = journeys().first()))
    }

    @Test
    fun preview() = capture("3-preview") { Main(previewUi()) }

    @Test
    fun previewFrom() = capture("3-preview-from") { Main(fromUi()) }

    @Test
    @Config(qualifiers = DARK)
    fun previewFromSavedDark() = capture("3-preview-from-saved-dark") {
        Main(fromUi().let { it.copy(saved = it.saved.saveRoute(SavedRoute(damSquare, centraal, TravelMode.WALK))) })
    }

    @Test
    fun chooseStart() {
        // "From" tapped: where the phone is, a point on the map, then the saved places.
        compose.setContent { Screen { Main(previewUi().copy(saved = saved)) } }
        compose.onNodeWithText("From: My location").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("3-choose-start"))
        compose.onNodeWithText("Choose on the map").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("3-choose-start-on-map"))
    }

    @Test
    fun awayFromStart() = capture("3-away-from-start") { Main(fromUi().copy(sending = Sending.Away(1240.0, oosterpark))) }

    @Test
    fun sendingFrom() = capture("3-sending-from") { Main(fromUi().copy(sending = Sending.Busy)) }

    @Test
    fun navigatingToStart() = capture("4-navigating-to-start") {
        val route = previewUi().nav.route!!
        val way = route(listOf(oosterpark, LatLon(52.3660, 4.9060), LatLon(52.3690, 4.8960), route.points.first())).copy(distanceMetres = 1840.0, durationSeconds = 1470.0)
        Main(
            MainUi(
                NavState(
                    Phase.NAVIGATING, damSquare, way, StreetsStatus.READY, delivery = Delivery(true, 11, 11),
                    next = NextRoute(centraal, route, TravelMode.WALK),
                ),
                watch = connected,
                here = oosterpark,
            ),
        )
    }

    @Test
    fun savedRoutes() = capture("1-saved-routes") { SavedRoutesScreen(withRoutes.routes, object : SavedRoutesActions {}) }

    @Test
    fun tripsFrom() = capture("8-trips-from") {
        Main(tripsUi().let { it.copy(nav = it.nav.copy(from = Place("Rijksmuseum", LatLon(52.3600, 4.8852))), here = oosterpark) })
    }

    @Test
    fun previewRide() = capture("3-preview-ride") {
        Main(
            previewUi().let { ui ->
                val ride = ui.nav.route!!.timedFor(TravelMode.CYCLE)
                ui.copy(nav = ui.nav.copy(route = ride, mode = TravelMode.CYCLE), mode = TravelMode.CYCLE)
            },
        )
    }

    @Test
    @Config(qualifiers = DARK)
    fun previewDark() = capture("3-preview-dark") { Main(previewUi()) }

    @Test
    fun navigating() = capture("4-navigating") {
        Main(previewUi().let { it.copy(nav = it.nav.copy(phase = Phase.NAVIGATING, reroutes = 1, delivery = Delivery(true, 7, 11))) })
    }

    /** Power saving keeps the phone from helping a watch without GPS. */
    @Test
    fun navigatingPowerSaving() = capture("4-navigating-power-saving") {
        Main(previewUi().let { it.copy(nav = it.nav.copy(phase = Phase.NAVIGATING, delivery = Delivery(true, 11, 11)), powerSaving = true) })
    }

    @Test
    fun shareDuringWalk() = capture("4-share-during-walk") {
        Main(previewUi().let { it.copy(nav = it.nav.copy(phase = Phase.NAVIGATING), shareDuringWalk = true) })
    }

    @Test
    fun arrived() = capture("5-arrived") { Main(previewUi().let { it.copy(nav = it.nav.copy(phase = Phase.ARRIVED)) }) }

    @Test
    fun arrivedEnded() = capture("5-arrived-ended") {
        // The walker ended the walk on the watch: its numbers, and a way into History.
        val ended = WatchSummary(
            listOf(1), "Amsterdam Centraal", Instant.parse("2026-12-10T16:32:00Z"), Instant.parse("2026-12-10T17:03:30Z"),
            2310.0, 1864, 0, 112, 141, 3, Instant.parse("2026-12-10T17:03:00Z"), ride = false, keptOnGarmin = false, track = emptyList(),
        )
        Main(previewUi().let { it.copy(nav = it.nav.copy(phase = Phase.ARRIVED, ended = ended)) })
    }

    @Test
    fun arrivedAfterReroute() = capture("5-arrived-after-reroute") {
        // The route is only the last part, from the reroute; the map shows the whole way walked.
        val ui = previewUi()
        val route = ui.nav.route!!
        // Even walking, but for 5 minutes standing halfway.
        val start = Instant.parse("2026-12-10T16:32:00Z")
        val metres = route.points.zipWithNext(Geometry::metres).runningFold(0.0, Double::plus)
        val times = metres.mapIndexed { i, m -> start.plusSeconds((m / metres.last() * 1580).toLong() + if (i > metres.size / 2) 300 else 0) }
        val ended = WatchSummary(
            listOf(1, 2), "Amsterdam Centraal", start, Instant.parse("2026-12-10T17:03:30Z"),
            2310.0, 1864, 0, 112, 141, 3, Instant.parse("2026-12-10T17:03:00Z"), ride = false, keptOnGarmin = false, track = route.points, trackAt = times,
        )
        val rest = route.copy(points = route.points.takeLast(route.points.size / 3), turns = emptyList())
        Main(ui.copy(nav = ui.nav.copy(phase = Phase.ARRIVED, route = rest, ended = ended)))
    }

    @Test
    fun arrivedSlowRide() = capture("5-arrived-slow-ride") {
        // A walk sent as a ride: 2.3 km in 31 minutes is a walking speed.
        val ended = WatchSummary(
            listOf(1), "Amsterdam Centraal", Instant.parse("2026-12-10T16:32:00Z"), Instant.parse("2026-12-10T17:03:30Z"),
            2310.0, 1864, 0, 112, 141, 3, Instant.parse("2026-12-10T17:03:00Z"), ride = true, keptOnGarmin = false, track = emptyList(),
        )
        Main(previewUi().let { it.copy(nav = it.nav.copy(phase = Phase.ARRIVED, ended = ended, mode = TravelMode.CYCLE)) })
    }

    @Test
    fun history() = capture("9-history") { History(journeys()) }

    @Test
    @Config(qualifiers = DARK)
    fun historyDark() = capture("9-history-dark") { History(journeys()) }

    @Test
    fun historyEmpty() = capture("9-history-empty") { History(emptyList()) }

    @Test
    fun historyMonth() = historyPeriod("9-history-month", "Month")

    @Test
    fun historyYear() = historyPeriod("9-history-year", "Year")

    @Test
    fun historyAll() = historyPeriod("9-history-all", "All")

    private fun historyPeriod(name: String, period: String) {
        compose.setContent { Screen { History(journeys()) } }
        compose.onNodeWithText(period).performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file(name))
    }

    @Test
    fun historyEarlierWeeks() {
        // The week before has one ride; the one before that nothing, and offers the last activity.
        compose.setContent { Screen { History(journeys()) } }
        compose.onNodeWithContentDescription("Later").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Earlier").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("9-history-week-before"))
        compose.onNodeWithContentDescription("Later").performClick()
        compose.onNodeWithText("This week").assertIsDisplayed()
    }

    @Test
    fun historyWeekWithoutActivities() {
        // On a Monday the week has nothing yet: one tap shows the last activity.
        compose.setContent { Screen { HistoryScreen(journeys(), LocalDate.parse("2026-12-28"), amsterdam, object : HistoryActions {}, sketches) { model, padding -> TestMap(model, padding) } } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("9-history-week-empty"))
        compose.onNodeWithText("Show the last one", substring = true).performClick()
        compose.onNodeWithText("Amsterdam Centraal").assertExists()
    }

    @Test
    fun historyMap() {
        // A tap on the heatmap shows it full screen.
        compose.setContent { Screen { History(journeys()) } }
        compose.onNodeWithContentDescription("Full screen").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("9-history-map"))
    }

    @Test
    fun historyList() = historyList("9-history-list")

    @Test
    @Config(qualifiers = DARK)
    fun historyListDark() = historyList("9-history-list-dark")

    private fun historyList(name: String) {
        // Each activity's time moving; the trip's total time. The walk to Centraal has
        // its map sketch; the tiles of the others are missing, as offline.
        compose.setContent { Screen { History(journeys()) } }
        compose.onNodeWithText("All").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Station Sloterdijk"))
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file(name))
    }

    @Composable
    private fun History(journeys: List<Journey>) =
        HistoryScreen(journeys, today, amsterdam, object : HistoryActions {}, sketches) { model, padding -> TestMap(model, padding) }

    /**
     * History's map sketches from the fixture tiles under the walk from Dam
     * to Centraal (SketchTest); every other tile fails, as offline. Drawn
     * at once, so the screenshot has them.
     */
    private val sketches by lazy {
        val real = TileSketches(TileStreets(FixtureTiles()), folder.newFolder("sketches"))
        object : Sketches {
            override fun cached(frame: SketchFrame, dark: Boolean) = runBlocking { real.draw(frame, dark) }

            // Not real.draw: suspended with a drawing slot, it would wait for the main thread that cached() blocks.
            override suspend fun draw(frame: SketchFrame, dark: Boolean) = cached(frame, dark)
        }
    }

    private class FixtureTiles : Http {
        override suspend fun get(url: String, headers: Map<String, String>, followRedirects: Boolean, cache: Boolean) =
            HttpResponse(200, """{"tiles":["https://t.example/{z}/{x}/{y}.pbf"]}""")

        override suspend fun post(url: String, body: String, contentType: String, headers: Map<String, String>) =
            throw IOException("not here")

        override suspend fun getBytes(url: String, cache: Boolean): BytesResponse {
            val (z, x, y) = Regex("/(\\d+)/(\\d+)/(\\d+)\\.pbf$").find(url)!!.destructured
            val bytes = javaClass.getResource("/tiles/openfreemap-sketch-$z-$x-$y.pbf")?.readBytes() ?: throw IOException("offline")
            return BytesResponse(200, bytes)
        }
    }

    @Test
    fun journey() = capture("9-journey") {
        JourneyScreen(journeys().first(), amsterdam, object : HistoryActions {}) { model, padding -> TestMap(model, padding) }
    }

    @Test
    fun journeyDiagnostics() {
        val ride = journeys()[3]
        val recorded = ride.recorded!!
        val totals = RideTotals.parse("1,2100000,940,920,0,0,2,170000,120000,1,150000,12000,0,0,0")!!
        val measured = ride.copy(recorded = recorded.copy(diagnostics = mapOf(recorded.start to totals)))
        val actions = object : HistoryActions {
            override suspend fun diagnostics(start: Instant) = "Watch losses 2 · 170000 ms total, longest 120000 ms · 1 restart"
        }
        compose.setContent {
            Screen { JourneyScreen(measured, amsterdam, actions) { model, padding -> TestMap(model, padding) } }
        }
        compose.onNodeWithText("Show recording diagnostics").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Watch losses 2", substring = true).performScrollTo()
        compose.onRoot().captureRoboImage(file("9-journey-diagnostics"))
    }

    @Test
    fun journeyMap() {
        // A tap on the journey's map shows it full screen.
        compose.setContent {
            Screen { JourneyScreen(journeys().first(), amsterdam, object : HistoryActions {}) { model, padding -> TestMap(model, padding) } }
        }
        compose.onNodeWithContentDescription("Full screen").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("9-journey-map"))
    }

    @Test
    fun journeyMenu() {
        // ⋮ on a walk: Change to ride, for a walk sent as a ride or the other way round, and Delete.
        compose.setContent {
            Screen { JourneyScreen(journeys().first(), amsterdam, object : HistoryActions {}) { model, padding -> TestMap(model, padding) } }
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("9-journey-menu"))
    }

    @Test
    fun journeySpeed() {
        // A touch on the speed chart marks a moment and shows its time and speed.
        compose.setContent {
            Screen { JourneyScreen(journeys().first(), amsterdam, object : HistoryActions {}) { model, padding -> TestMap(model, padding) } }
        }
        compose.onNodeWithTag("speed").performTouchInput { click(Offset(width * 0.3f, height / 2f)) }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("9-journey-speed"))
    }

    @Test
    fun journeyRename() {
        // ⋮ › Rename: the journey's own name, which History shows instead of the destination's.
        compose.setContent {
            Screen { JourneyScreen(journeys().first(), amsterdam, object : HistoryActions {}) { model, padding -> TestMap(model, padding) } }
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        // The focused field's cursor blinks for ever, so Compose never idles on
        // its own: the clock stops, and the click and the frames run by hand.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Rename").performClick()
        repeat(10) {
            ShadowLooper.idleMainLooper()
            compose.mainClock.advanceTimeByFrame()
        }
        compose.onRoot().captureRoboImage(file("9-journey-rename"))
    }

    @Test
    fun journeySlowRide() = capture("9-journey-slow-ride") {
        // Today's walk, sent as a ride.
        val walk = journeys().first()
        val ride = walk.copy(mode = TravelMode.CYCLE, recorded = walk.recorded!!.copy(ride = true))
        JourneyScreen(ride, amsterdam, object : HistoryActions {}) { model, padding -> TestMap(model, padding) }
    }

    @Test
    fun journeyRun() = capture("9-journey-run") {
        // Today's walk at a running pace: 2.6 km in the same time.
        val walk = journeys().first()
        val run = walk.copy(recorded = walk.recorded!!.copy(distanceMetres = 2600.0))
        JourneyScreen(run, amsterdam, object : HistoryActions {}) { model, padding -> TestMap(model, padding) }
    }

    @Test
    fun journeyTransit() = capture("9-journey-transit") {
        JourneyScreen(journeys()[1], amsterdam, object : HistoryActions {}) { model, padding -> TestMap(model, padding) }
    }

    /**
     * A week of History, as the watch would have reported it: today's walk
     * to Centraal with one reroute, yesterday's trip to Noorderpark, bike
     * rides, and a walk in November.
     */
    private fun journeys(): List<Journey> {
        val walk = Valhalla.parse(javaClass.getResource("/routes/valhalla-dam-centraal.json")!!.readText())
        // The walker went one street east for a while, and the watch asked for a new route.
        val detour = walk.points.mapIndexed { i, p -> if (i in 14..24) LatLon(p.lat, p.lon + 0.0006) else p }
        val page = Transitous.parse(javaClass.getResource("/routes/transitous-rijks-noorderpark.json")!!.readText())
        val trip = TripRoute.of(page.trips.first())
        val ride = trip.rides.first()
        val tripWalks = listOf(trip.points.subList(0, ride.board + 1), trip.points.subList(trip.rides.last().alight, trip.points.size))
        val vondel = loop(LatLon(52.3580, 4.8686), 600.0)
        val oost = loop(LatLon(52.3600, 4.9350), 900.0)
        return listOf(
            made("2026-12-10T16:32:00Z", TravelMode.WALK, centraal, walk, listOf(detour), 14, 1050.0, reroutes = listOf(walk.points[14]), stopAt = 30),
            made("2026-12-09T08:05:00Z", TravelMode.TRANSIT, Place("Noorderpark", LatLon(52.3893, 4.9255)), trip, tripWalks, 14, 1020.0, aboard = 1260)
                .let { it.copy(recorded = it.recorded!!.copy(rides = taken(it.recorded!!.start))) },
            made("2026-12-07T10:15:00Z", TravelMode.CYCLE, Place("Vondelpark", LatLon(52.3580, 4.8686)), route(vondel), listOf(vondel), 22, 5400.0),
            made("2026-12-05T18:40:00Z", TravelMode.CYCLE, Place("Sportfondsenbad Oost", LatLon(52.3580, 4.9300)), route(oost), listOf(oost), 35, 8900.0),
            made("2026-11-28T14:00:00Z", TravelMode.WALK, Place("Station Sloterdijk", LatLon(52.3889, 4.8380)), route(vondel), listOf(vondel), 48, 3700.0, isTrack = true),
        )
    }

    /** A tram and a metro, as the watch reports them; white on the tram's yellow would be too faint. */
    private fun taken(start: Instant) = listOf(
        RideTaken(
            TransitKind.TRAM, "2", "Centraal Station", 0xFFFFCC00.toInt(), null, "Rijksmuseum", "Dam",
            start.plusSeconds(240), start.plusSeconds(840),
        ),
        RideTaken(
            TransitKind.METRO, "52", "Noord", 0xFF00ADEF.toInt(), "2", "Rokin", "Noorderpark",
            start.plusSeconds(1080), start.plusSeconds(1500),
        ),
    )

    @Test
    @Config(qualifiers = DARK)
    fun journeyTransitDark() = capture("9-journey-transit-dark") {
        JourneyScreen(journeys()[1], amsterdam, object : HistoryActions {}) { model, padding -> TestMap(model, padding) }
    }

    @Test
    fun journeyRides() {
        // The end of a trip's page: the lines ridden, between sent and arrived.
        compose.setContent {
            Screen { JourneyScreen(journeys()[1], amsterdam, object : HistoryActions {}) { model, padding -> TestMap(model, padding) } }
        }
        compose.onNodeWithText("Arrived", substring = true).performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("9-journey-rides"))
    }

    private fun made(
        at: String,
        mode: TravelMode,
        place: Place,
        route: WalkRoute,
        walked: List<List<LatLon>>,
        minutes: Long,
        metres: Double,
        aboard: Long = 0,
        reroutes: List<LatLon> = emptyList(),
        isTrack: Boolean = false,
        stopAt: Int? = null,
    ): Journey {
        val start = Instant.parse(at)
        val sent = start.minusSeconds(40)
        val end = start.plusSeconds(minutes * 60 + aboard)
        val (planned, rides) = HistoryBook.planned(route)
        val events = listOf(JourneyEvent(sent, JourneyEvent.Kind.SENT, provider = route.provider)) +
            reroutes.mapIndexed { i, p -> JourneyEvent(start.plusSeconds(420L * (i + 1)), JourneyEvent.Kind.REROUTE, metres = route.distanceMetres * 0.6, position = p) } +
            JourneyEvent(end.minusSeconds(30), JourneyEvent.Kind.ARRIVED)
        val recorded = Recorded(
            start, end, metres, minutes * 60, aboard, 104 + minutes.toInt() % 9, 138, 3, end.minusSeconds(30),
            mode == TravelMode.CYCLE, keptOnGarmin = minutes > 40, listOf(start),
        )
        // The watch's times at an even speed over the timer, with 4 minutes standing at point [stopAt] of the first part
        // and the time [aboard] between parts.
        val standing = if (stopAt != null) 240L else 0L
        val length = walked.sumOf { points -> points.zipWithNext { a, b -> Geometry.metres(a, b) }.sum() }
        val speed = length / (minutes * 60 - standing)
        var clock = start
        val times = walked.mapIndexed { part, points ->
            points.mapIndexed { i, p ->
                if (i > 0) clock = clock.plusSeconds((Geometry.metres(points[i - 1], p) / speed).toLong().coerceAtLeast(1))
                if (part > 0 && i == 0) clock = clock.plusSeconds(aboard)
                if (part == 0 && i - 1 == stopAt) clock = clock.plusSeconds(240)
                clock
            }
        }
        return Journey(
            sent.toEpochMilli(), sent, mode, place, planned, route.distanceMetres, route.timedFor(mode).durationSeconds, rides, route.provider, isTrack,
            listOf(1), events, recorded, walked, times,
        )
    }

    /** A round ride of [radius] metres about [centre]. */
    private fun loop(centre: LatLon, radius: Double): List<LatLon> = (0..36).map { i ->
        val a = i * Math.PI / 18
        val wobble = 1 + 0.15 * sin(3 * a)
        LatLon(centre.lat + radius * wobble * sin(a) / 111_195.0, centre.lon + radius * wobble * cos(a) / (111_195.0 * cos(Math.toRadians(centre.lat))))
    }

    private fun route(points: List<LatLon>) = WalkRoute(points, emptyList(), 0.0, 0.0, null)

    @Test
    fun noRoute() = capture("6-no-route") {
        Main(
            MainUi(
                nav = NavState(Phase.IDLE, centraal, problem = Problem.NO_ROUTE),
                watch = disconnected,
                here = dam,
                times = times(centraal, null, null, 4500.0),
            ),
        )
    }

    /** The chosen mode's time comes first; the others follow. */
    @Test
    fun planning() = capture("2-planning") {
        val times = ModeTimes(centraal.position, TravelMode.entries.associateWith { ModeTime.Asking } + (TravelMode.TRANSIT to ModeTime.Takes(540.0)))
        Main(MainUi(NavState(Phase.PLANNING, centraal), watch = connected, here = dam, times = times))
    }

    /** Hours in every segment of a narrow phone with large text. */
    @Test
    @Config(qualifiers = "w360dp-h780dp-port-xhdpi", fontScale = 1.3f)
    fun previewLongTimesLargeText() = capture("3-preview-long-times-large-text") {
        Main(previewUi().copy(times = times(centraal, 22_500.0, 7_500.0, 4_620.0)))
    }

    @Test
    fun trips() = capture("8-trips") { Main(tripsUi()) }

    /** The recommended trip shows even when it is the last of the list. */
    @Test
    fun tripsRecommendedLast() {
        capture("8-trips-recommended-last") {
            Main(tripsUi().let { ui -> ui.copy(nav = ui.nav.copy(trips = ui.nav.trips!!.let { it.copy(recommended = it.trips.last()) })) })
        }
        compose.onNodeWithText("Recommended").assertIsDisplayed()
    }

    @Test
    fun trip() = capture("8-trip") { Trip(0) }

    @Test
    fun tripTwoRides() = capture("8-trip-two-rides") { Trip(1) }

    /** Three rides take more room than there is: the steps scroll, and Send stays. */
    @Test
    @Config(qualifiers = DARK)
    fun tripThreeRidesDark() = capture("8-trip-three-rides-dark") { Trip(3) }

    @Composable
    private fun Trip(index: Int) = Main(
        tripsUi().let { ui ->
            val trip = ui.nav.trips!!.trips[index]
            ui.copy(nav = ui.nav.copy(phase = Phase.PREVIEW, trip = trip, route = TripRoute.of(trip), streets = StreetsStatus.READY))
        },
    )

    @Test
    @Config(qualifiers = DARK)
    fun tripsDark() = capture("8-trips-dark") { Main(tripsUi()) }

    /** Public transport from the Rijksmuseum to Noorderpark, Transitous's real answer (TransitousTest). */
    private fun tripsUi(): MainUi {
        val found = Transitous.parse(javaClass.getResource("/routes/transitous-rijks-noorderpark.json")!!.readText())
        val page = Transitous.sorted(found, TransitOptions())
        val noorderpark = Place("Noorderpark", LatLon(52.3893, 4.9255), "Amsterdam-Noord")
        return MainUi(
            NavState(Phase.TRIPS, noorderpark, mode = TravelMode.TRANSIT, trips = page),
            watch = connected,
            here = LatLon(52.3600, 4.8852),
            mode = TravelMode.TRANSIT,
            times = times(noorderpark, 5040.0, 1500.0, ModePlans.seconds(page, TransitOptions())),
        )
    }

    @Test
    fun watchAppMismatch() = capture("6-watch-app-mismatch") {
        Main(MainUi(watch = connected.copy(app = WatchLink.WatchApp("0.4.0")), here = dam))
    }

    @Test
    fun settings() = capture("7-settings") {
        SettingsScreen(SettingsValues(), "0.2.0", WatchLink.WatchApp("0.2.0"), onChange = {}, onBack = {})
    }

    @Test
    fun settingsPhoneGps() = capture("7-settings-phone-gps") {
        SettingsScreen(SettingsValues(), "0.2.0", WatchLink.WatchApp("0.2.0"), phoneGpsReady = true, onChange = {}, onBack = {})
    }

    @Test
    fun settingsPhoneGpsSetUp() {
        compose.setContent { Screen { PhoneGpsDialog("Allow all the time", onDismiss = {}, onSetUp = {}) } }
        compose.waitForIdle()
        captureScreenRoboImage(file("7-settings-phone-gps-set-up"))
    }

    @Test
    fun settingsVersions() {
        // A watch app from another release: its version shows in red.
        compose.setContent {
            Screen { SettingsScreen(SettingsValues(), "0.6.1", WatchLink.WatchApp("0.5.6"), onChange = {}, onBack = {}) }
        }
        compose.onNodeWithText("Watch app 0.5.6").performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file("7-settings-versions"))
    }

    @Test
    @Config(qualifiers = DARK)
    fun settingsDark() = capture("7-settings-dark") {
        SettingsScreen(SettingsValues(), "0.2.0", WatchLink.WatchApp("0.1.0"), onChange = {}, onBack = {})
    }

    private fun previewUi(): MainUi {
        val route = Valhalla.parse(javaClass.getResource("/routes/valhalla-dam-centraal.json")!!.readText())
        return MainUi(
            NavState(Phase.PREVIEW, centraal, route, StreetsStatus.READY),
            watch = connected,
            here = dam,
            times = times(centraal, route.durationSeconds, route.timedFor(TravelMode.CYCLE).durationSeconds, 540.0),
        )
    }

    /** The seconds to [place] on foot, by bike and by public transport; null where there is no way. */
    private fun times(place: Place, vararg seconds: Double?) = ModeTimes(
        place.position,
        TravelMode.entries.zip(seconds.map { if (it == null) ModeTime.Unknown else ModeTime.Takes(it) }).toMap(),
    )

    /** The preview from a start the walker chose, while they are elsewhere. */
    private fun fromUi() = previewUi().let { it.copy(nav = it.nav.copy(from = damSquare), here = oosterpark) }

    @Composable
    private fun Main(ui: MainUi) = MainScreen(ui, object : MainActions {}) { model, padding, _ -> TestMap(model, padding) }

    private fun capture(name: String, content: @Composable () -> Unit) {
        compose.setContent { Screen(content) }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(file(name))
    }

    @Composable
    private fun Screen(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalInspectionMode provides true) { WristnavTheme(content = content) }
    }

    private fun file(name: String): String {
        val dir = System.getProperty("wristnav.screenshots") ?: error("run through make phone-screenshots")
        MapViews.save()
        return File(dir, "$name.png").path
    }

    private companion object {
        val dam = LatLon(52.3731, 4.8926)
        val centraal = Place("Amsterdam Centraal", LatLon(52.3791, 4.9003), "Stationsplein, Amsterdam")
        val damSquare = Place("Dam", dam, "Amsterdam")
        val oosterpark = LatLon(52.3610, 4.9190)
        val today: LocalDate = LocalDate.parse("2026-12-10")
        val amsterdam: ZoneId = ZoneId.of("Europe/Amsterdam")
        val connected = WatchLink.State(WatchLink.Status.CONNECTED, "Forerunner 255")
        val disconnected = WatchLink.State(WatchLink.Status.DISCONNECTED, "Forerunner 255")
        val saved = SavedPlaces()
            .save(Favourite(FavouriteKind.HOME, Place("Kees Broekmanstraat 12", LatLon(52.3712, 4.9590), "Amsterdam")))
            .save(Favourite(FavouriteKind.OTHER, Place("Sportfondsenbad Oost", LatLon(52.3580, 4.9300)), "Pool"))
            .visited(Place("Station Sloterdijk", LatLon(52.3889, 4.8380), "Amsterdam"))
            .visited(Place("Vondelpark", LatLon(52.3580, 4.8686), "Amsterdam"))
        val withRoutes = saved
            .saveRoute(SavedRoute(null, Place("Station Sloterdijk", LatLon(52.3889, 4.8380)), TravelMode.TRANSIT))
            .saveRoute(SavedRoute(damSquare, centraal, TravelMode.WALK))
            .saveRoute(SavedRoute(Place("Kees Broekmanstraat 12", LatLon(52.3712, 4.9590)), Place("WTC Amsterdam", LatLon(52.3418, 4.8737)), TravelMode.CYCLE, "To work"))
        val suggestions = listOf(
            Place("Albert Heijn", LatLon(52.3727, 4.8997), "Nieuwmarkt 18, Amsterdam"),
            Place("Albert Heijn", LatLon(52.3688, 4.9037), "Jodenbreestraat 21, Amsterdam"),
            Place("Albert Heijn", LatLon(52.3654, 4.8979), "Utrechtsestraat 17, Amsterdam"),
            Place("Albert Heijn", LatLon(52.3755, 4.8736), "Frederik Hendrikstraat 81, Amsterdam"),
            Place("Albert Heijn", LatLon(52.3573, 4.8971), "Stadhouderskade 101, Amsterdam"),
        )
    }
}

/**
 * The map. MapLibre's renderer does not run on the JVM, so with
 * `make phone-maps` (system property `wristnav.maps`) it is the picture that
 * scripts/phone-maps.mjs drew of exactly this view, `<view>.png`, where
 * `<view>` is a hash of what the map shows ([MapViews]). Without one, it is
 * the drawn stand-in.
 */
@Composable
private fun TestMap(model: MapModel, padding: PaddingValues) {
    val dir = MapViews.dir ?: return StandInMap(model, padding)
    val view = mapView(model, padding, isSystemInDarkTheme())
    val token = remember { Any() }
    SideEffect { MapViews.shown[token] = view }
    DisposableEffect(token) { onDispose { MapViews.shown.remove(token) } }
    val image = remember(view) {
        File(dir, "${MapViews.name(view)}.png").takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
    }
    if (image == null) StandInMap(model, padding) else Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

/**
 * The map views on screen. Each screenshot saves them to `<view>.json` in the
 * maps directory, for scripts/phone-maps.mjs to draw as `<view>.png`.
 */
private object MapViews {
    val dir: File? = System.getProperty("wristnav.maps")?.takeIf { it.isNotBlank() }?.let(::File)
    val shown = mutableMapOf<Any, String>()

    fun name(view: String): String =
        MessageDigest.getInstance("SHA-256").digest(view.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    fun save() {
        val dir = dir ?: return
        dir.mkdirs()
        shown.values.forEach { File(dir, "${name(it)}.json").writeText(it) }
    }
}

/**
 * What RouteMap would show, as JSON for scripts/phone-maps.mjs: the model,
 * the colours RouteMap draws it in, the padding in dp and light or dark.
 * Points are [lon, lat].
 */
private fun mapView(model: MapModel, padding: PaddingValues, dark: Boolean): String {
    fun point(p: LatLon) = JsonArray(listOf(JsonPrimitive(p.lon), JsonPrimitive(p.lat)))
    fun line(points: List<LatLon>) = JsonArray(points.map(::point))
    fun hex(argb: Int) = "#%06x".format(argb and 0xFFFFFF)
    return buildJsonObject {
        put("dark", dark)
        putJsonObject("colours") {
            put("route", hex(RouteColor.toArgb()))
            put("cycling", hex(CyclingColor.toArgb()))
            put("here", hex(HereColor.toArgb()))
            put("walked", hex(WalkedColor.toArgb()))
            put("stop", hex(StopColor.toArgb()))
            put("reroute", hex(RerouteColor.toArgb()))
        }
        putJsonObject("padding") {
            put("left", padding.calculateLeftPadding(LayoutDirection.Ltr).value)
            put("top", padding.calculateTopPadding().value)
            put("right", padding.calculateRightPadding(LayoutDirection.Ltr).value)
            put("bottom", padding.calculateBottomPadding().value)
        }
        put("ride", model.ride)
        model.route?.let { put("route", line(it)) }
        model.planned?.let { put("planned", line(it)) }
        put("walked", JsonArray(model.walked.map(::line)))
        put("marks", JsonArray(model.marks.map(::point)))
        put("stops", JsonArray(model.stops.map(::point)))
        putJsonArray("rides") {
            // RouteMap draws a ride without a colour of its own in grey.
            model.rides.forEach { ride ->
                addJsonObject {
                    put("points", line(ride.points))
                    put("colour", hex(ride.colour ?: 0x607D8B))
                }
            }
        }
        putJsonArray("heat") {
            model.heat.forEach { heat ->
                addJsonObject {
                    put("points", line(heat.points))
                    put("colour", hex(heat.colour))
                }
            }
        }
        put("heatFocus", line(model.heatFocus))
        model.destination?.let { put("destination", point(it)) }
        model.here?.let { put("here", point(it)) }
        model.start?.let { put("start", point(it)) }
    }.toString()
}

/** A drawn street map in OpenFreeMap's colours, with the route, the pin and the walker on it. */
@Composable
private fun StandInMap(model: MapModel, padding: PaddingValues) {
    val dark = isSystemInDarkTheme()
    val land = if (dark) Color(0xFF1E2326) else Color(0xFFF2EFE9)
    val street = if (dark) Color(0xFF3A4247) else Color(0xFFFFFFFF)
    val casing = if (dark) Color(0xFF2B3236) else Color(0xFFDDD8CF)
    val park = if (dark) Color(0xFF223326) else Color(0xFFD8E8C8)
    val water = if (dark) Color(0xFF17283A) else Color(0xFFA9CCE8)
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        drawRect(land)
        // Room above for the pin, as RouteMap leaves it.
        val top = padding.calculateTopPadding().toPx() + 90f
        val bottom = size.height - padding.calculateBottomPadding().toPx()
        // Projection: the route (or the walker) fitted into the uncovered part of the screen.
        val focus = model.lines + listOfNotNull(model.destination, model.start, model.here.takeIf { model.start == null })
        val minLat = focus.minOfOrNull { it.lat } ?: 52.37
        val maxLat = focus.maxOfOrNull { it.lat } ?: 52.38
        val minLon = focus.minOfOrNull { it.lon } ?: 4.88
        val maxLon = focus.maxOfOrNull { it.lon } ?: 4.90
        val kx = cos(Math.toRadians(minLat))
        val spanX = max((maxLon - minLon) * kx, 0.004)
        val spanY = max(maxLat - minLat, 0.004)
        val margin = 72f
        val scale = min((size.width - 2 * margin) / spanX, (bottom - top - 2 * margin) / spanY)
        val cx = (minLon + maxLon) / 2
        val cy = (minLat + maxLat) / 2
        fun at(p: LatLon) = Offset(
            (size.width / 2 + (p.lon - cx) * kx * scale).toFloat(),
            ((top + bottom) / 2 - (p.lat - cy) * scale).toFloat(),
        )
        drawCircle(water, radius = size.width * 0.55f, center = Offset(size.width * 1.05f, top - 40f))
        drawCircle(park, radius = 150f, center = Offset(size.width * 0.12f, size.height * 0.62f))
        drawCircle(park, radius = 90f, center = Offset(size.width * 0.85f, size.height * 0.42f))
        streets(casing, street)
        model.route?.takeIf { it.size >= 2 }?.let { route ->
            val path = Path().apply {
                moveTo(at(route.first()).x, at(route.first()).y)
                route.drop(1).forEach { lineTo(at(it).x, at(it).y) }
            }
            drawPath(path, Color.White, style = Stroke(width = 26f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, routeColor(model.ride), style = Stroke(width = 16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        fun line(points: List<LatLon>) = Path().apply {
            moveTo(at(points.first()).x, at(points.first()).y)
            points.drop(1).forEach { lineTo(at(it).x, at(it).y) }
        }
        model.planned?.takeIf { it.size >= 2 }?.let {
            drawPath(line(it), RouteColor, style = Stroke(width = 10f, cap = StrokeCap.Butt, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 16f))))
        }
        for (ride in model.rides) {
            drawPath(line(ride.points), Color(ride.colour ?: 0xFF607D8B.toInt()), style = Stroke(width = 16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        for (heat in model.heat.filter { it.points.size >= 2 }) {
            drawPath(line(heat.points), Color(heat.colour).copy(alpha = 0.35f), style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        for (part in model.walked.filter { it.size >= 2 }) {
            drawPath(line(part), WalkedColor, style = Stroke(width = 13f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        for (mark in model.marks) {
            drawCircle(RerouteColor, 24f, at(mark), style = Stroke(width = 8f))
        }
        for (stop in model.stops) {
            drawCircle(Color.White, 21f, at(stop))
            drawCircle(StopColor, 16f, at(stop))
        }
        model.start?.let {
            drawCircle(routeColor(model.ride), 24f, at(it))
            drawCircle(Color.White, 14f, at(it))
        }
        model.here?.let {
            drawCircle(Color.White, 25f, at(it))
            drawCircle(HereColor, 17f, at(it))
        }
        model.destination?.let {
            val tip = at(it)
            drawCircle(Color.White, 34f, tip.copy(y = tip.y - 50f))
            drawPath(
                Path().apply {
                    moveTo(tip.x - 20f, tip.y - 32f)
                    lineTo(tip.x, tip.y)
                    lineTo(tip.x + 20f, tip.y - 32f)
                    close()
                },
                routeColor(model.ride),
            )
            drawCircle(routeColor(model.ride), 28f, tip.copy(y = tip.y - 50f))
            drawCircle(Color.White, 11f, tip.copy(y = tip.y - 50f))
        }
    }
}

/** An old-town street pattern: rings around a centre and streets out from it. */
private fun DrawScope.streets(casing: Color, street: Color) {
    val centre = Offset(size.width * 0.42f, size.height * 0.55f)
    for (ring in 1..9) {
        val r = ring * 120f
        drawCircle(casing, r, centre, style = Stroke(width = if (ring % 3 == 0) 30f else 18f))
        drawCircle(street, r, centre, style = Stroke(width = if (ring % 3 == 0) 22f else 11f))
    }
    for (i in 0 until 14) {
        val a = i * Math.PI / 7 + 0.2
        val end = Offset(centre.x + (cos(a) * 2000).toFloat(), centre.y + (sin(a) * 2000).toFloat())
        drawLine(casing, centre, end, strokeWidth = 18f)
        drawLine(street, centre, end, strokeWidth = 11f)
    }
}
