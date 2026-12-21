package io.github.jsnjack.wristnav.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import io.github.jsnjack.wristnav.history.Sketch
import io.github.jsnjack.wristnav.history.SketchFrame
import io.github.jsnjack.wristnav.streets.SketchKind
import io.github.jsnjack.wristnav.streets.StreetsException
import io.github.jsnjack.wristnav.streets.TileStreets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** The map sketches behind the journeys in History's list (history.Sketch). */
interface Sketches {
    /** The sketch when it is at hand without waiting. */
    fun cached(frame: SketchFrame, dark: Boolean): ImageBitmap? = null

    /** The sketch, or null when its tiles cannot be had, as offline. */
    suspend fun draw(frame: SketchFrame, dark: Boolean): ImageBitmap?
}

/**
 * Sketches from OpenFreeMap's tiles, drawn once and kept as PNG files in
 * [dir] (the app's cache, which Android may empty) and the latest in
 * memory. The tiles come through the HTTP cache, which the streets for the
 * watch have often filled already.
 */
class TileSketches(private val tiles: TileStreets, private val dir: File) : Sketches {
    private val memory = LruCache<String, ImageBitmap>(MEMORY)

    /** A long list asks for many at once: a few at a time keeps the tiles of the rows in view first. */
    private val gate = Semaphore(2)

    override fun cached(frame: SketchFrame, dark: Boolean): ImageBitmap? = memory.get(key(frame, dark))

    override suspend fun draw(frame: SketchFrame, dark: Boolean): ImageBitmap? {
        val key = key(frame, dark)
        memory.get(key)?.let { return it }
        val file = File(dir, key + ".png")
        withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }?.let { image ->
            memory.put(key, image)
            return image
        }
        return gate.withPermit {
            val shapes = try {
                tiles.sketch(Sketch.tiles(frame))
            } catch (_: StreetsException) {
                // Offline, or a tile failed: the list shows the way alone, and tries again next time.
                return@withPermit null
            }
            val image = withContext(Dispatchers.Default) { paintSketch(Sketch.layers(shapes, frame), frame.size, dark) }
            memory.put(key, image)
            withContext(Dispatchers.IO) { keep(file, image) }
            image
        }
    }

    private fun keep(file: File, image: ImageBitmap) {
        try {
            dir.mkdirs()
            val part = File(dir, file.name + ".part")
            part.outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!part.renameTo(file)) part.delete()
            val all = dir.listFiles { f -> f.name.endsWith(".png") }.orEmpty()
            if (all.size > FILES) all.sortedBy { it.lastModified() }.take(all.size - FILES).forEach { it.delete() }
        } catch (_: IOException) {
            // A full disk: the sketch is drawn again next time.
        }
    }

    /** The file name: what the sketch shows, without saying where. */
    private fun key(frame: SketchFrame, dark: Boolean): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$VERSION|${frame.key}|$dark".toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        /** Raised when the sketch's look changes, so the kept ones are drawn again. */
        const val VERSION = 1
        const val MEMORY = 64

        /** About 20 KB each: the newest 400 take some 8 MB. */
        const val FILES = 400
    }
}

/** Paints [layers] (Sketch.layers) into a square of [size] pixels, light or [dark]. */
fun paintSketch(layers: Map<SketchKind, List<FloatArray>>, size: Int, dark: Boolean): ImageBitmap {
    val image = ImageBitmap(size, size)
    val palette = if (dark) DARK else LIGHT
    // Widths are hundredths of the square, as in the approved mock-up.
    val unit = size / 100f
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(size.toFloat(), size.toFloat())) {
        drawRect(palette.land)
        for (kind in SketchKind.entries) {
            val shapes = layers[kind] ?: continue
            if (kind.area) fill(shapes, palette.colour(kind)) else stroke(shapes, palette.colour(kind), WIDTHS.getValue(kind) * unit)
        }
    }
    return image
}

private fun DrawScope.fill(shapes: List<FloatArray>, colour: Color) {
    // Holes run the other way round (Mapbox Vector Tile 2.1), so the default fill rule leaves them open.
    val path = Path()
    for (xy in shapes) {
        path.moveTo(xy[0], xy[1])
        for (i in 2 until xy.size step 2) path.lineTo(xy[i], xy[i + 1])
        path.close()
    }
    drawPath(path, colour)
}

private fun DrawScope.stroke(shapes: List<FloatArray>, colour: Color, width: Float) {
    val path = Path()
    for (xy in shapes) {
        path.moveTo(xy[0], xy[1])
        for (i in 2 until xy.size step 2) path.lineTo(xy[i], xy[i + 1])
    }
    drawPath(path, colour, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private class SketchPalette(
    val land: Color,
    val water: Color,
    val park: Color,
    val road: Color,
    val minor: Color,
    val path: Color,
) {
    fun colour(kind: SketchKind) = when (kind) {
        SketchKind.PARK -> park
        SketchKind.WATER, SketchKind.WATERWAY -> water
        SketchKind.PATH -> path
        SketchKind.MINOR -> minor
        SketchKind.MEDIUM, SketchKind.MAJOR -> road
    }
}

/** Muted, so the way on top stands out; water and parks tell the place. */
private val LIGHT = SketchPalette(
    land = Color(0xFFEDEFE9), water = Color(0xFFB7D4E6), park = Color(0xFFD3E5C6),
    road = Color(0xFFFFFFFF), minor = Color(0xFFFBFBF8), path = Color(0xFFC9CEC6),
)
private val DARK = SketchPalette(
    land = Color(0xFF1A1E1A), water = Color(0xFF1C3A4D), park = Color(0xFF1F3324),
    road = Color(0xFF3B423C), minor = Color(0xFF323833), path = Color(0xFF2C322D),
)

private val WIDTHS = mapOf(
    SketchKind.WATERWAY to 0.9f,
    SketchKind.PATH to 0.35f,
    SketchKind.MINOR to 0.7f,
    SketchKind.MEDIUM to 1.1f,
    SketchKind.MAJOR to 1.6f,
)
