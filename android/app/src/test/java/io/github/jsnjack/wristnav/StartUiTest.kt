package io.github.jsnjack.wristnav

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.ModeTime
import io.github.jsnjack.wristnav.nav.ModeTimes
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.nav.Problem
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.search.Favourite
import io.github.jsnjack.wristnav.search.FavouriteKind
import io.github.jsnjack.wristnav.search.SavedPlaces
import io.github.jsnjack.wristnav.search.SavedRoute
import io.github.jsnjack.wristnav.ui.MainActions
import io.github.jsnjack.wristnav.ui.MainScreen
import io.github.jsnjack.wristnav.ui.MainUi
import io.github.jsnjack.wristnav.ui.WristnavTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Choosing where a route starts, saving it, and sending it from elsewhere, on the main screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-port")
class StartUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val home = Place("Kade 12", at(500.0, 0.0))
    private val cafe = Place("Cafe", at(200.0, 200.0))
    private val preview = MainUi(
        NavState(Phase.PREVIEW, cafe, Fixtures.lRoute()),
        saved = SavedPlaces().save(Favourite(FavouriteKind.HOME, home)),
    )
    private var ui by mutableStateOf(preview)
    private var tapMap: ((LatLon) -> Unit)? = null

    /** What the screen asked for, one line each. */
    private val asked = ArrayList<String>()

    private val actions = object : MainActions {
        override fun query(text: String, start: Boolean) {
            if (text.isNotEmpty()) asked.add("query $text ${if (start) "start" else "destination"}")
        }

        override fun search(text: String) = note("search $text")

        override fun searchStart(text: String) = note("search start $text")

        override fun choose(place: Place) = note("choose ${place.name}")

        override fun startFrom(place: Place?) = note("start from ${place?.name ?: "here"}")

        override fun pick(point: LatLon) = note("pick destination")

        override fun pickStart(point: LatLon) = note("pick start")

        override fun cancel() = note("cancel")

        override fun saveRoute(route: SavedRoute) = note("save ${route.from?.name} ${route.to.name}")

        override fun removeRoute(route: SavedRoute) = note("remove ${route.name}")

        override fun sendFromHere(viaStart: Boolean) = note("send via start $viaStart")

        override fun skipStart() = note("skip start")

        private fun note(line: String) {
            asked.add(line)
        }
    }

    private fun show() {
        compose.setContent { WristnavTheme { MainScreen(ui, actions) { _, _, onPick -> tapMap = onPick } } }
    }

    private fun change(to: MainUi) {
        compose.runOnIdle { ui = to }
        compose.waitForIdle()
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    @Test
    fun aFavouriteChosenAsTheStartLeavesTheDestinationAlone() {
        show()
        tap("From: My location")
        tap("Home")
        assertEquals(listOf("start from Kade 12"), asked)
        // The search bar names the destination again, and the next search is for one.
        compose.onNode(hasSetTextAction() and hasText("Cafe")).performClick()
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.waitForIdle()
        tap("Home")
        assertEquals(listOf("start from Kade 12", "choose Kade 12"), asked)
    }

    @Test
    fun typedTextForAStartIsSearchedAsOne() {
        show()
        tap("From: My location")
        compose.onNode(hasSetTextAction()).performTextInput("dam")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(listOf("query dam start", "search start dam"), asked)
    }

    @Test
    fun myLocationGoesBackToThePhonesPosition() {
        ui = preview.copy(nav = preview.nav.copy(from = home))
        show()
        tap("From: Kade 12")
        tap("My location")
        assertEquals(listOf("start from here"), asked)
    }

    @Test
    fun oneTapOnTheMapSetsTheStartAndTheNextADestination() {
        show()
        tap("From: My location")
        tap("Choose on the map")
        compose.onNodeWithText("Tap the map to set the start").assertIsDisplayed()
        compose.runOnIdle { tapMap!!(at(0.0, 0.0)) }
        compose.waitForIdle()
        compose.runOnIdle { tapMap!!(at(0.0, 0.0)) }
        assertEquals(listOf("pick start", "pick destination"), asked)
    }

    @Test
    fun leavingTheSearchForAStartKeepsTheRoute() {
        show()
        tap("From: My location")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("From: My location").assertIsDisplayed()
        assertEquals(emptyList<String>(), asked)
        // And Back on the route drops it, as before.
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("cancel"), asked)
    }

    @Test
    fun aRouteIsSavedAndTakenBackWithOneTap() {
        show()
        tap("Save route")
        val route = SavedRoute(null, cafe, preview.nav.mode)
        change(preview.copy(saved = preview.saved.saveRoute(route)))
        tap("Saved")
        assertEquals(listOf("save null Cafe", "remove Cafe"), asked)
    }

    @Test
    fun aPlanThatFailedStillTakesAnotherStart() {
        ui = MainUi(NavState(Phase.IDLE, cafe, problem = Problem.TOO_FAR), saved = preview.saved)
        show()
        compose.onNodeWithText("Too far: the limit is 30 km.").assertIsDisplayed()
        tap("From: My location")
        tap("Home")
        assertEquals(listOf("start from Kade 12"), asked)
    }

    @Test
    fun awayFromTheStartTheWalkerSaysWhereToGo() {
        val from = preview.copy(nav = preview.nav.copy(from = home))
        ui = from.copy(sending = Sending.Away(1240.0, at(0.0, 0.0)))
        show()
        compose.onNodeWithText("You are 1.2 km from Kade 12").assertIsDisplayed()
        tap("Go to the start first")
        tap("Go straight to the destination")
        assertEquals(listOf("send via start true", "send via start false"), asked)
        change(from.copy(sending = Sending.Busy))
        compose.onNodeWithText("Send walk to watch").assertIsNotEnabled()
    }

    @Test
    fun everyModeShowsItsTimeToThePlaceOnTheScreen() {
        val times = mapOf(
            TravelMode.WALK to ModeTime.Takes(1200.0),
            TravelMode.CYCLE to ModeTime.Asking,
            TravelMode.TRANSIT to ModeTime.Unknown,
        )
        ui = preview.copy(times = ModeTimes(cafe.position, times))
        show()
        compose.onNodeWithText("20 min").assertIsDisplayed()
        compose.onNodeWithText("…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Time unknown").assertIsDisplayed()
        // The times of another place, or of the way to a track's end, are not this one's.
        change(ui.copy(times = ModeTimes(home.position, times)))
        compose.onNodeWithText("20 min").assertDoesNotExist()
        change(preview.copy(nav = preview.nav.copy(isTrack = true), times = ModeTimes(cafe.position, times)))
        compose.onNodeWithText("20 min").assertDoesNotExist()
    }
}
