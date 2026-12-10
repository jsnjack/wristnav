package io.github.jsnjack.wristnav.track

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParserFactory

/** A track from a file: its [name], when the file has one, and its points in order. */
data class Track(val name: String?, val points: List<LatLon>)

class TrackException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Reads GPX 1.0 and 1.1 (docs/routing.md, "GPX tracks"): the points of every
 * track segment in order, or the route points of a file without a track.
 * Waypoints alone are no track. The name is the file's, its first track's or
 * route's. SAX reads the file as a stream, so a long recording does not have
 * to fit in memory as a document; files over [MAX_BYTES] and points beyond
 * [MAX_POINTS] are refused.
 */
object Gpx {
    const val MAX_BYTES = 30L * 1024 * 1024
    const val MAX_POINTS = 200_000

    /** Points closer than this to the one before are dropped: a GPS standing still. */
    private const val MIN_STEP_METRES = 1.0

    fun parse(input: InputStream): Track {
        val handler = Handler()
        try {
            val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
            // No document type and no outside entities: a file must not make the parser read others.
            for ((feature, on) in FEATURES) {
                try {
                    factory.setFeature(feature, on)
                } catch (e: ParserConfigurationException) {
                    // Android's parser knows fewer features; the resolver below covers it.
                } catch (e: SAXException) {
                }
            }
            val reader = factory.newSAXParser().xmlReader
            reader.contentHandler = handler
            reader.setEntityResolver { _, _ -> InputSource(StringReader("")) }
            reader.parse(InputSource(Limited(input, MAX_BYTES)))
        } catch (e: SAXException) {
            throw TrackException("not a GPX file", e)
        } catch (e: ParserConfigurationException) {
            throw TrackException("no XML parser", e)
        } catch (e: IOException) {
            throw TrackException("could not read the file", e)
        }
        val points = handler.trackPoints.ifEmpty { handler.routePoints }
        val kept = ArrayList<LatLon>(points.size)
        for (p in points) {
            if (kept.isEmpty() || Geometry.metres(kept.last(), p) >= MIN_STEP_METRES) kept.add(p)
        }
        if (kept.size < 2) throw TrackException("no track in the file")
        return Track(handler.name?.trim()?.takeIf { it.isNotEmpty() }, kept)
    }

    /**
     * A GPX 1.1 file of a way walked: one track named [name], one segment for
     * each part (History leaves a gap where the watch did not record).
     */
    fun write(name: String, parts: List<List<LatLon>>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<gpx version="1.1" creator="Wristnav" xmlns="http://www.topografix.com/GPX/1/1">""").append('\n')
        append("  <trk>\n    <name>").append(escape(name)).append("</name>\n")
        for (part in parts) {
            append("    <trkseg>\n")
            for (p in part) {
                append("""      <trkpt lat="${"%.6f".format(Locale.ROOT, p.lat)}" lon="${"%.6f".format(Locale.ROOT, p.lon)}"/>""").append('\n')
            }
            append("    </trkseg>\n")
        }
        append("  </trk>\n</gpx>\n")
    }

    private fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private val FEATURES = listOf(
        "http://apache.org/xml/features/disallow-doctype-decl" to true,
        "http://xml.org/sax/features/external-general-entities" to false,
        "http://xml.org/sax/features/external-parameter-entities" to false,
    )

    private class Handler : DefaultHandler() {
        val trackPoints = ArrayList<LatLon>()
        val routePoints = ArrayList<LatLon>()
        var name: String? = null
        private val path = ArrayList<String>()
        private var text: StringBuilder? = null

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            val tag = tagOf(localName, qName)
            path.add(tag)
            when (tag) {
                "trkpt" -> point(attributes)?.let { add(trackPoints, it) }
                "rtept" -> point(attributes)?.let { add(routePoints, it) }
                "name" -> if (name == null && path.size >= 2 && path[path.size - 2] in NAMED) text = StringBuilder()
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text?.appendRange(ch, start, start + length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            if (tagOf(localName, qName) == "name") {
                text?.let { name = it.toString() }
                text = null
            }
            if (path.isNotEmpty()) path.removeAt(path.size - 1)
        }

        private fun add(list: ArrayList<LatLon>, p: LatLon) {
            if (trackPoints.size + routePoints.size >= MAX_POINTS) throw SAXException("more than $MAX_POINTS points")
            list.add(p)
        }

        private fun point(attributes: Attributes): LatLon? {
            val lat = attributes.getValue("lat")?.trim()?.toDoubleOrNull() ?: return null
            val lon = attributes.getValue("lon")?.trim()?.toDoubleOrNull() ?: return null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            return LatLon(lat, lon)
        }

        private fun tagOf(localName: String?, qName: String?): String =
            localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty().substringAfter(':')

        private companion object {
            val NAMED = setOf("metadata", "trk", "rte")
        }
    }

    /** Fails once more than [limit] bytes are read. */
    private class Limited(input: InputStream, private val limit: Long) : FilterInputStream(input) {
        private var count = 0L

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) count(1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) count(n.toLong())
            return n
        }

        private fun count(n: Long) {
            count += n
            if (count > limit) throw IOException("file larger than $limit bytes")
        }
    }
}
