package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.track.Gpx
import io.github.jsnjack.wristnav.track.TrackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GpxTest {
    private fun parse(xml: String) = Gpx.parse(xml.byteInputStream())

    @Test
    fun readsEveryTrackSegmentInOrderAndTheFilesName() {
        val track = Gpx.parse(javaClass.getResourceAsStream("/tracks/loop.gpx")!!)
        assertEquals("Vondelpark loop", track.name)
        // The repeated first point is dropped; the second segment follows the first.
        assertEquals(
            listOf(LatLon(52.3676, 4.9041), LatLon(52.3685, 4.9041), LatLon(52.3694, 4.9041), LatLon(52.3694, 4.9056)),
            track.points,
        )
    }

    @Test
    fun writesTheWayWalkedOneSegmentAPart() {
        val parts = listOf(
            listOf(LatLon(52.3676, 4.9041), LatLon(52.3685, 4.9041)),
            listOf(LatLon(52.3794, 4.9003), LatLon(52.3794, 4.9025)),
        )
        val xml = Gpx.write("Café <De Haven> & co", parts)
        assertEquals(2, Regex("<trkseg>").findAll(xml).count())
        val back = parse(xml)
        assertEquals("Café <De Haven> & co", back.name)
        assertEquals(parts.flatten(), back.points)
    }

    @Test
    fun readsTheRoutePointsOfAFileWithoutATrack() {
        val track = parse(
            """<gpx version="1.0"><rte><name>Errand</name>
              <rtept lat="52.0" lon="4.0"/><rtept lat="52.001" lon="4.0"/></rte></gpx>""",
        )
        assertEquals("Errand", track.name)
        assertEquals(2, track.points.size)
    }

    @Test
    fun takesTheTracksNameWhenTheFileHasNone() {
        val track = parse(
            """<gpx><trk><name> Ridge </name><trkseg>
              <trkpt lat="52.0" lon="4.0"><name>a point</name></trkpt><trkpt lat="52.001" lon="4.0"/></trkseg></trk></gpx>""",
        )
        assertEquals("Ridge", track.name)
    }

    @Test
    fun hasNoNameWhenTheFileGivesNone() {
        assertNull(parse("""<gpx><trk><trkseg><trkpt lat="52.0" lon="4.0"/><trkpt lat="52.001" lon="4.0"/></trkseg></trk></gpx>""").name)
    }

    @Test
    fun refusesAFileWithOnlyWaypoints() {
        assertThrows(TrackException::class.java) {
            parse("""<gpx><wpt lat="52.0" lon="4.0"/><wpt lat="52.1" lon="4.0"/></gpx>""")
        }
    }

    @Test
    fun refusesAFileThatIsNotXml() {
        assertThrows(TrackException::class.java) { parse("lat,lon\n52.0,4.0\n") }
    }

    @Test
    fun skipsPointsWithoutValidCoordinates() {
        val track = parse(
            """<gpx><trk><trkseg><trkpt lat="52.0" lon="4.0"/><trkpt lat="x" lon="4.0"/>
              <trkpt lat="95.0" lon="4.0"/><trkpt lat="52.001" lon="4.0"/></trkseg></trk></gpx>""",
        )
        assertEquals(2, track.points.size)
    }

    @Test
    fun neverReadsAnotherFileThroughAnEntity() {
        val secret = java.io.File.createTempFile("secret", ".txt").apply { writeText("52.5") }
        try {
            val xml = """<?xml version="1.0"?>
                <!DOCTYPE gpx [<!ENTITY lat SYSTEM "${secret.toURI()}">]>
                <gpx><trk><name>&lat;</name><trkseg><trkpt lat="52.0" lon="4.0"/><trkpt lat="52.001" lon="4.0"/></trkseg></trk></gpx>"""
            val result = runCatching { parse(xml) }
            // Either the document type is refused, or the entity reads as nothing.
            result.onSuccess { assertNull(it.name) }
            result.onFailure { assertEquals(TrackException::class.java, it.javaClass) }
        } finally {
            secret.delete()
        }
    }
}
