package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.streets.MapShape
import io.github.jsnjack.wristnav.streets.SketchKind
import io.github.jsnjack.wristnav.streets.Tile
import io.github.jsnjack.wristnav.streets.Tiles
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * Where a journey's way lies in its square of [size] pixels in History's
 * list: fitted with [margin] pixels to spare, north up, and at least
 * [Sketch.MIN_METRES] across, so that a few steps are not blown up to fill
 * the square. The map sketch behind the way uses the same frame.
 */
class SketchFrame(points: List<LatLon>, val size: Int, margin: Float) {
    /** The middle of the square. */
    val centre: LatLon

    /** The square's width on the ground. */
    val metres: Double

    private val kx: Double

    /** Pixels per degree of latitude. */
    private val scale: Double

    init {
        require(points.isNotEmpty()) { "a frame needs a point" }
        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLon = points.minOf { it.lon }
        val maxLon = points.maxOf { it.lon }
        kx = cos(Math.toRadians((minLat + maxLat) / 2))
        val least = Sketch.MIN_METRES / METRES_PER_DEGREE
        val spanX = max((maxLon - minLon) * kx, least)
        val spanY = max(maxLat - minLat, least)
        scale = min((size - 2 * margin) / spanX, (size - 2 * margin) / spanY)
        centre = LatLon((minLat + maxLat) / 2, (minLon + maxLon) / 2)
        metres = size / scale * METRES_PER_DEGREE
    }

    fun x(p: LatLon) = (size / 2.0 + (p.lon - centre.lon) * kx * scale).toFloat()

    fun y(p: LatLon) = (size / 2.0 - (p.lat - centre.lat) * scale).toFloat()

    /** The point at pixel [x], [y]. */
    fun at(x: Double, y: Double) = LatLon(centre.lat - (y - size / 2.0) / scale, centre.lon + (x - size / 2.0) / (kx * scale))

    /** Names the frame: the same square at the same size shows the same map. */
    val key: String
        get() = "%.6f,%.6f,%.1f,%d".format(java.util.Locale.ROOT, centre.lat, centre.lon, metres, size)

    private companion object {
        /** Grid's metres per degree (geo.Grid), which the watch uses too. */
        const val METRES_PER_DEGREE = 111_195.08
    }
}

/**
 * History's map sketch (docs/navigation.md, "History"): the water, parks
 * and streets around a journey's way, read from the same OpenFreeMap
 * tiles as the streets for the watch, for the square in the list.
 */
object Sketch {
    /** A short walk's square is at least this wide, so it still shows its streets. */
    const val MIN_METRES = 150.0

    /**
     * The most of a tile's width the square may span: at most three tiles
     * a side, usually two. Detail beyond that would be finer than a pixel.
     */
    private const val TILES_ACROSS = 1.5

    /** Below this zoom the tiles hold little but motorways and the sea. */
    private const val MIN_ZOOM = 6

    /** The width of a tile at [zoom] at [lat], in metres. */
    fun tileMetres(zoom: Int, lat: Double) = EARTH_METRES * cos(Math.toRadians(lat)) / (1 shl zoom)

    /** The highest zoom whose tiles are each at least the square's width divided by [TILES_ACROSS]. */
    fun zoom(frame: SketchFrame): Int {
        var z = Tiles.ZOOM
        while (z > MIN_ZOOM && frame.metres > TILES_ACROSS * tileMetres(z, frame.centre.lat)) z--
        return z
    }

    /** The tiles under the square, at [zoom]. */
    fun tiles(frame: SketchFrame): List<Tile> {
        val z = zoom(frame)
        val topLeft = Tiles.of(frame.at(0.0, 0.0), z)
        val bottomRight = Tiles.of(frame.at(frame.size.toDouble(), frame.size.toDouble()), z)
        return (topLeft.y..bottomRight.y).flatMap { y -> (topLeft.x..bottomRight.x).map { x -> Tile(x, y, z) } }
    }

    /**
     * [shapes] in the frame's pixels, by kind, as x, y pairs: without those
     * outside the square, and with a point only where the line has moved
     * [STEP_PIXELS] on, so a sketch of a city draws quickly.
     */
    fun layers(shapes: List<MapShape>, frame: SketchFrame): Map<SketchKind, List<FloatArray>> {
        val out = HashMap<SketchKind, MutableList<FloatArray>>()
        val edge = frame.size + EDGE_PIXELS
        for (shape in shapes) {
            val points = shape.points
            val xy = FloatArray(points.size * 2)
            var n = 0
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            for ((i, p) in points.withIndex()) {
                val x = frame.x(p)
                val y = frame.y(p)
                minX = min(minX, x)
                minY = min(minY, y)
                maxX = max(maxX, x)
                maxY = max(maxY, y)
                val last = i == points.lastIndex
                if (n > 0 && !last && abs(x - xy[n - 2]) < STEP_PIXELS && abs(y - xy[n - 1]) < STEP_PIXELS) continue
                xy[n++] = x
                xy[n++] = y
            }
            if (maxX < -EDGE_PIXELS || maxY < -EDGE_PIXELS || minX > edge || minY > edge) continue
            if (n < (if (shape.kind.area) 6 else 4)) continue
            out.getOrPut(shape.kind) { ArrayList() }.add(xy.copyOf(n))
        }
        return out
    }

    /** OpenStreetMap's circumference of the Earth, which the tile numbering uses. */
    private const val EARTH_METRES = 2 * PI * 6_378_137.0
    private const val STEP_PIXELS = 0.75f

    /** A line just outside the square still shows its width at the edge. */
    private const val EDGE_PIXELS = 4f
}
