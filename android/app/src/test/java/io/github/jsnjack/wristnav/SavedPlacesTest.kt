package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.search.Favourite
import io.github.jsnjack.wristnav.search.FavouriteKind
import io.github.jsnjack.wristnav.search.SavedPlaces
import io.github.jsnjack.wristnav.search.SavedRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedPlacesTest {
    private val home = Place("Kees Broekmanstraat 1", LatLon(52.3712, 4.9590), "Amsterdam")
    private val office = Place("WTC Amsterdam", LatLon(52.3418, 4.8737), "Strawinskylaan, Amsterdam")
    private val gym = Place("Sportcentrum", LatLon(52.3550, 4.9300))
    private val label = { f: Favourite -> if (f.kind == FavouriteKind.HOME) "Home" else if (f.kind == FavouriteKind.WORK) "Work" else f.name }

    @Test
    fun aNewHomeReplacesTheOldOneWhileNamedPlacesAddUp() {
        val saved = SavedPlaces()
            .save(Favourite(FavouriteKind.HOME, office))
            .save(Favourite(FavouriteKind.WORK, gym))
            .save(Favourite(FavouriteKind.HOME, home))
            .save(Favourite(FavouriteKind.OTHER, Place("Pool", LatLon(52.36, 4.91)), "Pool"))
            .save(Favourite(FavouriteKind.OTHER, Place("Park", LatLon(52.35, 4.92)), "Park"))
        assertEquals(home, saved.home?.place)
        assertEquals(gym, saved.work?.place)
        assertEquals(listOf("Pool", "Park"), saved.favourites.filter { it.kind == FavouriteKind.OTHER }.map { it.name })
        assertEquals(4, saved.favourites.size)
    }

    @Test
    fun savingAPlaceAgainChangesHowItIsSavedInsteadOfAddingIt() {
        val saved = SavedPlaces()
            .save(Favourite(FavouriteKind.OTHER, office, "Office"))
            .save(Favourite(FavouriteKind.WORK, office.copy(position = LatLon(52.3419, 4.8738))))
        assertEquals(listOf(FavouriteKind.WORK), saved.favourites.map { it.kind })
        assertEquals(FavouriteKind.WORK, saved.favouriteAt(office)?.kind)
        assertNull(saved.remove(saved.work!!).favouriteAt(office))
    }

    @Test
    fun recentsKeepTheLastTenNewestFirstAndEachPlaceOnce() {
        var saved = SavedPlaces()
        for (i in 1..12) saved = saved.visited(Place("Place $i", LatLon(52.0 + i / 100.0, 4.9)))
        saved = saved.visited(Place("Place 5 again", LatLon(52.05, 4.9)))
        assertEquals(SavedPlaces.RECENT_LIMIT, saved.recents.size)
        assertEquals("Place 5 again", saved.recents.first().name)
        assertEquals(1, saved.recents.count { it.position == LatLon(52.05, 4.9) })
        assertEquals("Place 12", saved.recents[1].name)
    }

    @Test
    fun typedTextFindsFavouritesByLabelOrNameThenRecentsOnce() {
        val saved = SavedPlaces()
            .save(Favourite(FavouriteKind.HOME, home))
            .save(Favourite(FavouriteKind.WORK, office))
            .visited(Place("Station Sloterdijk", LatLon(52.3889, 4.8380), "Amsterdam"))
            .visited(office)
        assertEquals(listOf(home), saved.matching("hom", label).map { it.place })
        assertEquals(listOf(office), saved.matching("wtc", label).map { it.place })
        assertEquals(listOf("Station Sloterdijk"), saved.matching("slot", label).map { it.place.name })
        // Nothing typed: the favourites, then the recents that are not favourites.
        val all = saved.matching("", label)
        assertEquals(listOf(home, office), all.mapNotNull { it.favourite?.place })
        assertEquals(listOf("Station Sloterdijk"), all.filter { it.favourite == null }.map { it.place.name })
    }

    @Test
    fun savedPlacesSurviveJsonAndUnreadablePartsAreLeftOut() {
        val saved = SavedPlaces()
            .save(Favourite(FavouriteKind.HOME, home))
            .save(Favourite(FavouriteKind.OTHER, gym, "Gym"))
            .visited(office)
        assertEquals(saved, SavedPlaces.fromJson(saved.toJson()))
        val broken = """{"favourites":[{"kind":"CASTLE","place":{"name":"x","lat":1,"lon":2}},""" +
            """{"kind":"WORK","place":{"name":"WTC","lat":52.34,"lon":4.87}}],"recents":[{"name":"no position"}]}"""
        val read = SavedPlaces.fromJson(broken)
        assertEquals(listOf(FavouriteKind.WORK), read.favourites.map { it.kind })
        assertEquals(emptyList<Place>(), read.recents)
        assertEquals(SavedPlaces(), SavedPlaces.fromJson("not json"))
        assertEquals(SavedPlaces(), SavedPlaces.fromJson(null))
    }

    @Test
    fun aRouteIsSavedOnceForItsEndsAndModeNewestFirst() {
        val walk = SavedRoute(home, office, TravelMode.WALK)
        val near = office.copy(name = "WTC", position = LatLon(52.3419, 4.8738))
        val saved = SavedPlaces()
            .saveRoute(walk)
            .saveRoute(walk.copy(mode = TravelMode.CYCLE))
            .saveRoute(walk.copy(from = null))
            .saveRoute(SavedRoute(home, near, TravelMode.WALK))
        assertEquals(listOf("WTC", "WTC Amsterdam", "WTC Amsterdam"), saved.routes.map { it.name })
        assertEquals("WTC", saved.savedRoute(walk)?.name)
        // From wherever the phone is then is not the same route as from home.
        assertEquals(null, saved.savedRoute(walk.copy(from = null))?.from)
        assertNull(saved.removeRoute(walk).savedRoute(walk))
        assertEquals(2, saved.removeRoute(walk).routes.size)
    }

    @Test
    fun aRouteTakesAnotherNameUntilABlankOne() {
        val route = SavedRoute(null, office, TravelMode.CYCLE)
        val named = SavedPlaces().saveRoute(route).renameRoute(route, " To work ")
        assertEquals("To work", named.routes.single().name)
        assertEquals("WTC Amsterdam", named.renameRoute(named.routes.single(), " ").routes.single().name)
    }

    @Test
    fun savedRoutesSurviveJsonAndAreAbsentFromAnOlderApps() {
        val saved = SavedPlaces()
            .saveRoute(SavedRoute(home, office, TravelMode.TRANSIT, "To work"))
            .saveRoute(SavedRoute(null, gym, TravelMode.CYCLE))
        assertEquals(saved, SavedPlaces.fromJson(saved.toJson()))
        assertEquals(emptyList<SavedRoute>(), SavedPlaces.fromJson("""{"favourites":[],"recents":[]}""").routes)
        // A start that cannot be read must not turn into "from here".
        val to = """{"name":"WTC","lat":52.34,"lon":4.87}"""
        val broken = """{"routes":[{"mode":"WALK","from":{"name":"x"},"to":$to},{"mode":"HOP","to":$to},{"mode":"WALK","to":$to}]}"""
        assertEquals(listOf(null), SavedPlaces.fromJson(broken).routes.map { it.from })
    }
}
