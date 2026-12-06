package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.share.LinkResolver
import io.github.jsnjack.wristnav.share.MapsUrl
import io.github.jsnjack.wristnav.share.PlaceInput
import io.github.jsnjack.wristnav.share.SharedText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class SharedPlaceTest {
    private val pin = LatLon(52.3712, 4.9001)

    @Test
    fun aSharedPlaceIsItsNameAndShortLink() {
        assertEquals(
            PlaceInput.Link("https://maps.app.goo.gl/AbCdEf12345", "Café De Haven"),
            SharedText.parse("Café De Haven\nHavenkade 12, Amsterdam\nhttps://maps.app.goo.gl/AbCdEf12345"),
        )
        assertEquals(
            PlaceInput.Link("https://maps.app.goo.gl/XyZ?g_st=ac", null),
            SharedText.parse("Dropped pin\nhttps://maps.app.goo.gl/XyZ?g_st=ac"),
        )
    }

    @Test
    fun readsThePinOfAPlacePageRatherThanTheMapCentre() {
        val url = "https://www.google.com/maps/place/Caf%C3%A9+De+Haven/@52.3700,4.9000,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d52.3712!4d4.9001!16s%2Fg%2F11"
        assertEquals(PlaceInput.Coordinates(pin, "Café De Haven"), SharedText.parse("Café De Haven $url"))
        assertEquals(LatLon(52.36, 4.8852), MapsUrl.coordinates("https://www.google.com/maps/place/Rijksmuseum/@52.3600,4.8852,17z"))
    }

    @Test
    fun readsCoordinatesInQueryParameters() {
        assertEquals(pin, MapsUrl.coordinates("https://maps.google.com/?q=52.3712,4.9001"))
        assertEquals(pin, MapsUrl.coordinates("https://www.google.com/maps/search/?api=1&query=52.3712%2C4.9001"))
        assertEquals(pin, MapsUrl.coordinates("https://www.google.com/maps/place/52.3712,+4.9001/@52.3,4.8,15z"))
    }

    @Test
    fun aDirectionsLinkLeadsToItsLastStop() {
        assertEquals(pin, MapsUrl.coordinates("https://www.google.com/maps/dir/52.1,4.2/52.3712,4.9001/@52.2,4.5,10z"))
        val named = "https://www.google.com/maps/dir/Home/Rijksmuseum,+Amsterdam/@52.3,4.8,12z/data=!4m2!4m1"
        assertNull(MapsUrl.coordinates(named))
        assertEquals("Rijksmuseum, Amsterdam", MapsUrl.queryText(named))
    }

    @Test
    fun aLinkWithoutCoordinatesIsSearchedByItsText() {
        assertEquals(
            PlaceInput.Query("Café De Haven, Havenkade 12", "Café De Haven, Havenkade 12"),
            SharedText.parse("https://maps.google.com/?q=Caf%C3%A9+De+Haven,+Havenkade+12&ftid=0x47c6:0x1"),
        )
    }

    @Test
    fun plainTextIsCoordinatesOrASearch() {
        assertEquals(PlaceInput.Coordinates(pin, null), SharedText.parse(" 52.3712, 4.9001 "))
        assertEquals(PlaceInput.Query("Rijksmuseum Amsterdam", "Rijksmuseum Amsterdam"), SharedText.parse("Rijksmuseum Amsterdam"))
        assertNull(SharedText.parse("   "))
    }

    @Test
    fun readsGeoUris() {
        assertEquals(PlaceInput.Coordinates(pin, null), SharedText.parse("geo:52.3712,4.9001"))
        assertEquals(PlaceInput.Coordinates(pin, "Café"), SharedText.parse("geo:0,0?q=52.3712,4.9001(Caf%C3%A9)"))
        assertEquals(PlaceInput.Query("Damrak 1 Amsterdam", "Damrak 1 Amsterdam"), SharedText.parse("geo:0,0?q=Damrak+1+Amsterdam"))
        assertNull(SharedText.parse("geo:0,0"))
    }

    @Test
    fun followsRedirectsThroughTheConsentPage() = runBlocking {
        val consent = "https://consent.google.com/ml?continue=https://www.google.com/maps/place/X/data%3D!3d52.3712!4d4.9001&gl=NL"
        val http = FakeHttp(HttpResponse(302, "", consent))
        val place = LinkResolver(http).resolve(PlaceInput.Link("https://maps.app.goo.gl/AbC", "Café"))
        assertEquals(PlaceInput.Coordinates(pin, "Café"), place)
        assertEquals(listOf("https://maps.app.goo.gl/AbC"), http.requests)
        // An app's User-Agent gets intent:// and Play Store redirects instead.
        assertEquals(LinkResolver.BROWSER_USER_AGENT, http.headers.single()["User-Agent"])
    }

    @Test
    fun aShareIsItsFormattedTextAndItsSubject() {
        // Google Maps sends a CharSequence that is not a String, which getStringExtra would drop.
        val text: CharSequence = StringBuilder("Havenkade 12, Amsterdam\nhttps://maps.app.goo.gl/AbC")
        assertEquals("Café De Haven\nHavenkade 12, Amsterdam\nhttps://maps.app.goo.gl/AbC", SharedText.fromShare(text, "Café De Haven"))
        assertEquals("Café De Haven https://maps.app.goo.gl/AbC", SharedText.fromShare("Café De Haven https://maps.app.goo.gl/AbC", "Café De Haven"))
        assertEquals("Café De Haven", SharedText.fromShare(" ", "Café De Haven"))
        assertNull(SharedText.fromShare(null, null))
    }

    @Test
    fun aRedirectToASearchBecomesAQuery() = runBlocking {
        val http = FakeHttp(
            HttpResponse(302, "", "https://maps.google.com/?q=Caf%C3%A9+De+Haven&ftid=0x1:0x2"),
            HttpResponse(200, "<html></html>"),
        )
        assertEquals(
            PlaceInput.Query("Café De Haven", "Haven"),
            LinkResolver(http).resolve(PlaceInput.Link("https://maps.app.goo.gl/AbC", "Haven")),
        )
    }

    @Test
    fun aPlacePageWithoutCoordinatesInItsUrlStillHasThemInItsPreview() = runBlocking {
        val http = FakeHttp(HttpResponse(200, """<meta content="https://maps.google.com/maps/api/staticmap?center=52.3712%2C4.9001&amp;zoom=15">"""))
        assertEquals(
            PlaceInput.Coordinates(pin, null),
            LinkResolver(http).resolve(PlaceInput.Link("https://maps.app.goo.gl/AbC", null)),
        )
    }

    @Test
    fun anUnreachableLinkResolvesToNothing() = runBlocking {
        val http = FakeHttp().apply { failWith = IOException("offline") }
        assertNull(LinkResolver(http).resolve(PlaceInput.Link("https://maps.app.goo.gl/AbC", "Café")))
    }
}
