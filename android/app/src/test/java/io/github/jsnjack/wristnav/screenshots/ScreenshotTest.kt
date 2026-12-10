package io.github.jsnjack.wristnav.screenshots

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.jsnjack.wristnav.SearchState
import io.github.jsnjack.wristnav.SettingsValues
import io.github.jsnjack.wristnav.WatchLink
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Delivery
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.nav.Problem
import io.github.jsnjack.wristnav.nav.StreetsStatus
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.Valhalla
import io.github.jsnjack.wristnav.search.Favourite
import io.github.jsnjack.wristnav.search.FavouriteKind
import io.github.jsnjack.wristnav.search.SavedPlaces
import io.github.jsnjack.wristnav.ui.HereColor
import io.github.jsnjack.wristnav.ui.MainActions
import io.github.jsnjack.wristnav.ui.MainScreen
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.TripRoute
import io.github.jsnjack.wristnav.ui.MainUi
import io.github.jsnjack.wristnav.ui.MapModel
import io.github.jsnjack.wristnav.ui.RouteColor
import io.github.jsnjack.wristnav.ui.SettingsScreen
import io.github.jsnjack.wristnav.ui.WristnavTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val LIGHT = "w411dp-h891dp-port-notnight-420dpi"
private const val DARK = "w411dp-h891dp-port-night-420dpi"

/**
 * Renders the phone screens with made-up state, as a Galaxy A56 shows them,
 * into the directory `make phone-screenshots` names. They are for looking at:
 * nothing compares them. The map is a drawn stand-in, because MapLibre's
 * native renderer does not run on the JVM; on the phone it is OpenFreeMap.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = LIGHT)
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun start() = capture("1-start") { Main(MainUi(watch = connected, here = dam)) }

    @Test
    fun startFavourites() = capture("1-start-favourites") { Main(MainUi(watch = connected, here = dam, saved = saved)) }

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
    fun preview() = capture("3-preview") { Main(previewUi()) }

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

    @Test
    fun shareDuringWalk() = capture("4-share-during-walk") {
        Main(previewUi().let { it.copy(nav = it.nav.copy(phase = Phase.NAVIGATING), shareDuringWalk = true) })
    }

    @Test
    fun arrived() = capture("5-arrived") { Main(previewUi().let { it.copy(nav = it.nav.copy(phase = Phase.ARRIVED)) }) }

    @Test
    fun noRoute() = capture("6-no-route") {
        Main(MainUi(nav = NavState(Phase.IDLE, centraal, problem = Problem.NO_ROUTE), watch = disconnected, here = dam))
    }

    @Test
    fun trips() = capture("8-trips") { Main(tripsUi()) }

    @Test
    fun trip() = capture("8-trip") {
        Main(
            tripsUi().let { ui ->
                val trip = ui.nav.trips!!.trips.first()
                ui.copy(nav = ui.nav.copy(phase = Phase.PREVIEW, trip = trip, route = TripRoute.of(trip), streets = StreetsStatus.READY))
            },
        )
    }

    @Test
    @Config(qualifiers = DARK)
    fun tripsDark() = capture("8-trips-dark") { Main(tripsUi()) }

    /** Public transport from the Rijksmuseum to Noorderpark, Transitous's real answer (TransitousTest). */
    private fun tripsUi(): MainUi {
        val page = Transitous.parse(javaClass.getResource("/routes/transitous-rijks-noorderpark.json")!!.readText())
        val noorderpark = Place("Noorderpark", LatLon(52.3893, 4.9255), "Amsterdam-Noord")
        return MainUi(
            NavState(Phase.TRIPS, noorderpark, mode = TravelMode.TRANSIT, trips = page),
            watch = connected,
            here = LatLon(52.3600, 4.8852),
            mode = TravelMode.TRANSIT,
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
        return MainUi(NavState(Phase.PREVIEW, centraal, route, StreetsStatus.READY), watch = connected, here = dam)
    }

    @Composable
    private fun Main(ui: MainUi) = MainScreen(ui, object : MainActions {}) { model, padding, _ -> StandInMap(model, padding) }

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
        return File(dir, "$name.png").path
    }

    private companion object {
        val dam = LatLon(52.3731, 4.8926)
        val centraal = Place("Amsterdam Centraal", LatLon(52.3791, 4.9003), "Stationsplein, Amsterdam")
        val connected = WatchLink.State(WatchLink.Status.CONNECTED, "Forerunner 255")
        val disconnected = WatchLink.State(WatchLink.Status.DISCONNECTED, "Forerunner 255")
        val saved = SavedPlaces()
            .save(Favourite(FavouriteKind.HOME, Place("Kees Broekmanstraat 12", LatLon(52.3712, 4.9590), "Amsterdam")))
            .save(Favourite(FavouriteKind.OTHER, Place("Sportfondsenbad Oost", LatLon(52.3580, 4.9300)), "Pool"))
            .visited(Place("Station Sloterdijk", LatLon(52.3889, 4.8380), "Amsterdam"))
            .visited(Place("Vondelpark", LatLon(52.3580, 4.8686), "Amsterdam"))
        val suggestions = listOf(
            Place("Albert Heijn", LatLon(52.3727, 4.8997), "Nieuwmarkt 18, Amsterdam"),
            Place("Albert Heijn", LatLon(52.3688, 4.9037), "Jodenbreestraat 21, Amsterdam"),
            Place("Albert Heijn", LatLon(52.3654, 4.8979), "Utrechtsestraat 17, Amsterdam"),
            Place("Albert Heijn", LatLon(52.3755, 4.8736), "Frederik Hendrikstraat 81, Amsterdam"),
            Place("Albert Heijn", LatLon(52.3573, 4.8971), "Stadhouderskade 101, Amsterdam"),
        )
    }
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
    Canvas(Modifier.fillMaxSize()) {
        drawRect(land)
        // Room above for the pin, as RouteMap leaves it.
        val top = padding.calculateTopPadding().toPx() + 90f
        val bottom = size.height - padding.calculateBottomPadding().toPx()
        // Projection: the route (or the walker) fitted into the uncovered part of the screen.
        val focus = model.route.orEmpty() + listOfNotNull(model.destination, model.here)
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
            drawPath(path, RouteColor, style = Stroke(width = 16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        for (ride in model.rides) {
            val path = Path().apply {
                moveTo(at(ride.points.first()).x, at(ride.points.first()).y)
                ride.points.drop(1).forEach { lineTo(at(it).x, at(it).y) }
            }
            drawPath(path, Color(ride.colour ?: 0xFF607D8B.toInt()), style = Stroke(width = 16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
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
                RouteColor,
            )
            drawCircle(RouteColor, 28f, tip.copy(y = tip.y - 50f))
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
