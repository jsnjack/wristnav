package io.github.jsnjack.wristnav

import androidx.compose.ui.graphics.ImageBitmap
import io.github.jsnjack.wristnav.history.SketchFrame
import io.github.jsnjack.wristnav.net.BytesResponse
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.route.Valhalla
import io.github.jsnjack.wristnav.streets.TileStreets
import io.github.jsnjack.wristnav.ui.TileSketches
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

/** Drawing History's map sketches and keeping them (ui.TileSketches), from the SketchTest fixtures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class SketchesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val walk = Valhalla.parse(javaClass.getResource("/routes/valhalla-dam-centraal.json")!!.readText()).points
    private val frame = SketchFrame(walk, 147, 21f)

    @Test
    fun aSketchIsDrawnOnceThenKept() {
        val http = tiles(2)
        val dir = folder.newFolder("sketches")
        val light = runBlocking { TileSketches(TileStreets(http), dir).draw(frame, dark = false) }
        assertNotNull(light)
        assertEquals(147, light!!.width)
        assertEquals(1 + 4, http.requests.size)
        // The canals and Damrak's water, on the land's colour.
        assertTrue(light.count(WATER) > 100)
        assertTrue(light.count(LAND) > 1000)

        // A new start of the app reads the file and asks for nothing.
        val again = TileSketches(TileStreets(http), dir)
        assertNull(again.cached(frame, dark = false))
        assertNotNull(runBlocking { again.draw(frame, dark = false) })
        assertEquals(5, http.requests.size)
        assertNotNull(again.cached(frame, dark = false))

        // The dark theme has its own.
        val dark = runBlocking { again.draw(frame, dark = true) }
        assertEquals(0, dark!!.count(WATER))
        assertEquals(2, dir.listFiles()!!.count { it.name.endsWith(".png") })
    }

    @Test
    fun offlineThereIsNoSketchAndTheNextTimeTriesAgain() {
        val http = tiles(2)
        http.failWith = IOException("offline")
        val sketches = TileSketches(TileStreets(http), folder.newFolder("sketches"))
        assertNull(runBlocking { sketches.draw(frame, dark = false) })
        http.failWith = null
        assertNotNull(runBlocking { sketches.draw(frame, dark = false) })
    }

    @Test
    fun theFileNameDoesNotSayWhere() {
        val dir = folder.newFolder("sketches")
        runBlocking { TileSketches(TileStreets(tiles(1)), dir).draw(frame, dark = false) }
        val name = dir.listFiles()!!.single().name
        assertTrue(name, Regex("[0-9a-f]{24}\\.png").matches(name))
    }

    /** OpenFreeMap with the fixture tiles, answering the tile list [times] times. */
    private fun tiles(times: Int): FakeHttp {
        val list = HttpResponse(200, """{"tiles":["https://t.example/{z}/{x}/{y}.pbf"]}""")
        val http = FakeHttp(*Array(times) { list })
        http.bytes = { url ->
            val (x, y) = Regex("/14/(\\d+)/(\\d+)\\.pbf$").find(url)!!.destructured
            val bytes = javaClass.getResource("/tiles/openfreemap-sketch-14-$x-$y.pbf")?.readBytes()
            if (bytes == null) BytesResponse(404, ByteArray(0)) else BytesResponse(200, bytes)
        }
        return http
    }

    /** How many pixels are [colour]. */
    private fun ImageBitmap.count(colour: Long): Int {
        val pixels = IntArray(width * height)
        readPixels(pixels)
        return pixels.count { it == colour.toInt() }
    }

    private companion object {
        /** The light sketch's water and land (ui.Sketches). */
        const val WATER = 0xFFB7D4E6
        const val LAND = 0xFFEDEFE9
    }
}
