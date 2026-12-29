package io.github.jsnjack.wristnav.streets

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Streets from OpenFreeMap's vector tiles, the tiles the phone's map draws
 * (docs/streets.md): the street lines of every zoom-14 tile within the
 * corridor around the route. A CDN serves them in a fraction of a second.
 */
class TileStreets(private val http: Http, private val tileJson: String = Tiles.TILE_JSON) : StreetSource {
    override suspend fun fetch(line: List<LatLon>, radiusMetres: Int): StreetData = fetchAll(listOf(line), radiusMetres)

    /** Each tile once, however many of the lines it serves. */
    override suspend fun fetchAll(lines: List<List<LatLon>>, radiusMetres: Int): StreetData {
        val template = template()
        val tiles = lines.flatMap { Tiles.along(it, radiusMetres + Tiles.MARGIN_METRES) }.distinct().take(Tiles.MAX_TILES)
        val each = coroutineScope {
            val gate = Semaphore(PARALLEL)
            tiles.map { tile -> async { gate.withPermit { download(template, tile) } } }.awaitAll()
        }
        return StreetData(each.flatMap { it.ways }, each.flatMap { it.names })
    }

    /** The tile URL, which names the current weekly build of the tiles. */
    private suspend fun template(): String {
        val response = try {
            // OpenFreeMap allows an hour; a tile URL names its weekly build and keeps for years.
            http.get(tileJson, cache = true)
        } catch (e: IOException) {
            throw StreetsException("the tile server is unreachable", e)
        }
        if (response.code != 200) throw StreetsException("the tile server answered ${response.code}")
        return Tiles.template(response.body) ?: throw StreetsException("the tile server sent no tile URL")
    }

    private suspend fun download(template: String, tile: Tile): StreetData {
        val bytes = bytes(template, tile) ?: return StreetData(emptyList())
        return withContext(Dispatchers.Default) { VectorTile.read(bytes, tile) }
    }

    override suspend fun entrances(stops: List<LatLon>): List<Entrance> {
        if (stops.isEmpty()) return emptyList()
        val template = template()
        val tiles = stops.flatMap { Tiles.along(listOf(it), STATION_METRES) }.distinct().take(Tiles.MAX_TILES)
        return coroutineScope {
            val gate = Semaphore(PARALLEL)
            tiles.map { tile ->
                async {
                    gate.withPermit {
                        val bytes = bytes(template, tile)
                        if (bytes == null) emptyList() else withContext(Dispatchers.Default) { VectorTile.entrances(bytes, tile) }
                    }
                }
            }.awaitAll()
        }.flatten()
    }

    /** What a free ride needs of each of [tiles] ([VectorTile.facts]), in their order. */
    suspend fun facts(tiles: List<Tile>): List<TileFacts> {
        val template = template()
        return coroutineScope {
            val gate = Semaphore(PARALLEL)
            tiles.map { tile ->
                async {
                    gate.withPermit {
                        val bytes = bytes(template, tile)
                        if (bytes == null) TileFacts(emptyList(), emptyList(), emptyList())
                        else withContext(Dispatchers.Default) { VectorTile.facts(bytes, tile) }
                    }
                }
            }.awaitAll()
        }
    }

    /**
     * The water, parks and streets of [tiles] that History's map sketches
     * draw ([VectorTile.sketch]). Fails as a whole when one tile does.
     */
    suspend fun sketch(tiles: List<Tile>): List<MapShape> {
        val template = template()
        val each = coroutineScope {
            val gate = Semaphore(PARALLEL)
            tiles.map { tile ->
                async {
                    gate.withPermit {
                        val bytes = bytes(template, tile)
                        if (bytes == null) emptyList() else withContext(Dispatchers.Default) { VectorTile.sketch(bytes, tile) }
                    }
                }
            }.awaitAll()
        }
        return each.flatten()
    }

    /** The tile's bytes, from the disk cache when they are there; null for an empty tile. */
    private suspend fun bytes(template: String, tile: Tile): ByteArray? {
        val response = try {
            http.getBytes(tile.url(template), cache = true)
        } catch (e: IOException) {
            throw StreetsException("tile $tile failed", e)
        }
        // Empty tiles come as a tiny tile with 200; tolerate servers that say so with 204 or 404.
        if (response.code == 204 || response.code == 404) return null
        if (response.code != 200) throw StreetsException("tile $tile answered ${response.code}")
        return response.body
    }

    private companion object {
        const val PARALLEL = 4

        /** How far from a stop its station's entrances are looked for. */
        const val STATION_METRES = 350
    }
}

/** A map tile in the usual web numbering. */
data class Tile(val x: Int, val y: Int, val z: Int = Tiles.ZOOM) {
    fun url(template: String) = template.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")

    /** The position of a point in tile units, [extent] to a side, measured from the top-left corner. */
    fun toLatLon(px: Double, py: Double, extent: Int): LatLon {
        val n = (1 shl z).toDouble()
        val lon = (x + px / extent) / n * 360.0 - 180.0
        val lat = Math.toDegrees(atan(sinh(PI * (1 - 2 * (y + py / extent) / n))))
        return LatLon(lat, lon)
    }

    override fun toString() = "$z/$x/$y"
}

object Tiles {
    /** OpenFreeMap's TileJSON, which lists the URL of the current tiles. */
    const val TILE_JSON = "https://tiles.openfreemap.org/planet"

    /** The highest zoom of the tiles, and the only one that has footpaths. */
    const val ZOOM = 14

    /** A 32 km walk crosses about 30 tiles; more would only cost data, since the watch's street budget is full long before. */
    const val MAX_TILES = 64

    /** Added to the street radius: the encoder keeps streets up to radius + 40 m from the route. */
    const val MARGIN_METRES = 50

    /** Distance between the route samples whose surroundings are looked up; well below a tile's 1–2 km. */
    private const val STEP_METRES = 100.0

    fun template(tileJson: String): String? = try {
        Json.parseToJsonElement(tileJson).jsonObject["tiles"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.contains("{z}") && it.contains("{x}") && it.contains("{y}") }
    } catch (e: IllegalArgumentException) {
        null
    }

    fun of(p: LatLon, z: Int = ZOOM): Tile {
        val n = 1 shl z
        val lat = Math.toRadians(p.lat.coerceIn(-85.0, 85.0))
        val x = floor((p.lon + 180.0) / 360.0 * n).toInt()
        val y = floor((1 - ln(tan(lat) + 1 / cos(lat)) / PI) / 2 * n).toInt()
        return Tile(x.coerceIn(0, n - 1), y.coerceIn(0, n - 1), z)
    }

    /**
     * The four tiles nearest [p]: its own and the three beside its nearest
     * corner, so that they hold everything within half a tile of [p] (750 m
     * at zoom 14 in the Netherlands).
     */
    fun around(p: LatLon, z: Int = ZOOM): List<Tile> {
        val n = 1 shl z
        val lat = Math.toRadians(p.lat.coerceIn(-85.0, 85.0))
        val fx = (p.lon + 180.0) / 360.0 * n
        val fy = (1 - ln(tan(lat) + 1 / cos(lat)) / PI) / 2 * n
        val x0 = floor(fx - 0.5).toInt()
        val y0 = floor(fy - 0.5).toInt()
        return listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1)
            .map { (dx, dy) -> Tile((x0 + dx).coerceIn(0, n - 1), (y0 + dy).coerceIn(0, n - 1), z) }
            .distinct()
    }

    /** The tiles within [metres] of the line, in the order the line reaches them. */
    fun along(line: List<LatLon>, metres: Int): List<Tile> {
        val tiles = LinkedHashSet<Tile>()
        for (p in samples(line)) {
            val dLat = metres / METRES_PER_DEGREE
            val dLon = dLat / cos(Math.toRadians(p.lat))
            val topLeft = of(LatLon(p.lat + dLat, p.lon - dLon))
            val bottomRight = of(LatLon(p.lat - dLat, p.lon + dLon))
            for (x in topLeft.x..bottomRight.x) {
                for (y in topLeft.y..bottomRight.y) tiles.add(Tile(x, y))
            }
        }
        return tiles.toList()
    }

    /** The line's points, with extra points on long segments so that no tile in between is skipped. */
    private fun samples(line: List<LatLon>): List<LatLon> {
        if (line.size < 2) return line
        val out = ArrayList<LatLon>()
        line.zipWithNext { a, b ->
            val parts = maxOf(1, ceil(Geometry.metres(a, b) / STEP_METRES).toInt())
            for (i in 0 until parts) {
                val t = i.toDouble() / parts
                out.add(LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t))
            }
        }
        out.add(line.last())
        return out
    }

    private const val METRES_PER_DEGREE = 111_195.08
}

/**
 * Reads the streets from a Mapbox Vector Tile (protobuf, specification 2.1):
 * the lines of its `transportation` layer, and their names from its
 * `transportation_name` layer, in the OpenMapTiles schema; for History's
 * map sketches also its water and parks.
 */
object VectorTile {
    private const val LAYER = "transportation"
    private const val NAME_LAYER = "transportation_name"
    private const val PLACE_LAYER = "place"
    private const val POI_LAYER = "poi"
    private const val WATER_LAYER = "water"
    private const val WATERWAY_LAYER = "waterway"
    private const val PARK_LAYER = "park"
    private const val LANDCOVER_LAYER = "landcover"

    /** The landcover classes a sketch draws as parks; farmland, sand and wetland stay land. */
    private val GREEN = setOf("grass", "wood")

    /** Returns the streets and paths a walker can use, sorted into the watch's kinds. */
    fun streets(bytes: ByteArray, tile: Tile): List<Way> = read(bytes, tile).ways

    /** The streets and paths a walker can use, and the names of those that have one. */
    fun read(bytes: ByteArray, tile: Tile): StreetData {
        val sink = Sink(ways = ArrayList(), names = ArrayList())
        readInto(bytes, tile, sink)
        return StreetData(sink.ways.orEmpty(), sink.names.orEmpty())
    }

    /**
     * What a free ride tells the walker about this tile (explore.Surroundings):
     * the named streets, the names of towns and neighbourhoods, and the
     * points of interest it shows.
     */
    fun facts(bytes: ByteArray, tile: Tile): TileFacts {
        val sink = Sink(names = ArrayList(), places = ArrayList(), pois = ArrayList())
        readInto(bytes, tile, sink)
        return TileFacts(sink.names.orEmpty(), sink.places.orEmpty(), sink.pois.orEmpty())
    }

    /** The named station entrances of this tile, but for its lifts, which all share one name. */
    fun entrances(bytes: ByteArray, tile: Tile): List<Entrance> {
        val sink = Sink(entrances = ArrayList())
        readInto(bytes, tile, sink)
        return sink.entrances.orEmpty()
    }

    /**
     * What History's map sketch draws of this tile: water and parks (with
     * grass and woods) as areas, waterways, streets by size and paths as
     * lines. Tunnels are left out, as the map leaves them out.
     */
    fun sketch(bytes: ByteArray, tile: Tile): List<MapShape> {
        val sink = Sink(shapes = ArrayList())
        readInto(bytes, tile, sink)
        return sink.shapes.orEmpty()
    }

    /** The lists to fill; a layer whose list is null is skipped. */
    private class Sink(
        val ways: MutableList<Way>? = null,
        val names: MutableList<NamedLine>? = null,
        val places: MutableList<PlaceName>? = null,
        val pois: MutableList<Poi>? = null,
        val shapes: MutableList<MapShape>? = null,
        val entrances: MutableList<Entrance>? = null,
    )

    private fun readInto(bytes: ByteArray, tile: Tile, sink: Sink) {
        val data = if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            GZIPInputStream(bytes.inputStream()).use { it.readBytes() }
        } else {
            bytes
        }
        try {
            val reader = Proto(data)
            while (reader.more()) {
                val (field, wire) = reader.key()
                if (field == 3 && wire == Proto.LENGTH) readLayer(reader.bytes(), tile, sink) else reader.skip(wire)
            }
        } catch (e: IndexOutOfBoundsException) {
            throw StreetsException("tile $tile is cut short", e)
        }
    }

    /** The watch's kind for an OpenMapTiles line, or null when it is no place to walk. */
    fun kindOf(cls: String?, subclass: String?, service: String?): StreetKind? = when (cls) {
        "trunk", "primary", "secondary", "tertiary" -> StreetKind.MAIN
        "minor" -> StreetKind.MINOR
        "service" -> if (service in LEFT_OUT_SERVICE) null else StreetKind.MINOR
        "track" -> StreetKind.PATH
        "path" -> when (subclass) {
            "pedestrian" -> StreetKind.MINOR
            "footway", "path", "steps", "cycleway", "bridleway" -> StreetKind.PATH
            // Platforms, corridors and via ferratas.
            else -> null
        }
        // Motorways, busways, railways, ferries, piers, lifts and roads under construction.
        else -> null
    }

    private val LEFT_OUT_SERVICE = setOf("driveway", "parking_aisle", "drive-through")

    private fun readLayer(layer: ByteArray, tile: Tile, sink: Sink) {
        var name = ""
        var extent = 4096
        val keys = ArrayList<String>()
        val values = ArrayList<Any?>()
        val features = ArrayList<ByteArray>()
        val reader = Proto(layer)
        while (reader.more()) {
            val (field, wire) = reader.key()
            when {
                field == 1 && wire == Proto.LENGTH -> name = reader.string()
                field == 2 && wire == Proto.LENGTH -> features.add(reader.bytes())
                field == 3 && wire == Proto.LENGTH -> keys.add(reader.string())
                field == 4 && wire == Proto.LENGTH -> values.add(value(reader.bytes()))
                field == 5 && wire == Proto.VARINT -> extent = reader.varint().toInt()
                else -> reader.skip(wire)
            }
        }
        sink.shapes?.let { shapes ->
            if (name in SKETCH_LAYERS) features.forEach { readShape(name, Feature.of(it, keys, values), extent, tile, shapes) }
        }
        when (name) {
            LAYER -> sink.ways?.let { ways -> features.forEach { readLine(Feature.of(it, keys, values), extent, tile, ways, null) } }
            NAME_LAYER -> sink.names?.let { names -> features.forEach { readLine(Feature.of(it, keys, values), extent, tile, null, names) } }
            PLACE_LAYER -> sink.places?.let { places -> features.forEach { readPlace(Feature.of(it, keys, values), extent, tile, places) } }
            POI_LAYER -> {
                sink.pois?.let { pois -> features.forEach { readPoi(Feature.of(it, keys, values), extent, tile, pois) } }
                sink.entrances?.let { all -> features.forEach { readEntrance(Feature.of(it, keys, values), extent, tile, all) } }
            }
        }
    }

    /** One feature: its geometry type, its tags by name, and its geometry commands. */
    private class Feature(val type: Int, val properties: Map<String, Any?>, val geometry: IntArray) {
        companion object {
            fun of(feature: ByteArray, keys: List<String>, values: List<Any?>): Feature {
                var tags = IntArray(0)
                var type = 0
                var geometry = IntArray(0)
                val reader = Proto(feature)
                while (reader.more()) {
                    val (field, wire) = reader.key()
                    when {
                        field == 2 && wire == Proto.LENGTH -> tags = reader.packed()
                        field == 3 && wire == Proto.VARINT -> type = reader.varint().toInt()
                        field == 4 && wire == Proto.LENGTH -> geometry = reader.packed()
                        else -> reader.skip(wire)
                    }
                }
                val properties = HashMap<String, Any?>()
                for (i in 0 until tags.size - 1 step 2) {
                    val key = keys.getOrNull(tags[i]) ?: continue
                    properties[key] = values.getOrNull(tags[i + 1])
                }
                return Feature(type, properties, geometry)
            }
        }
    }

    private fun readLine(feature: Feature, extent: Int, tile: Tile, ways: MutableList<Way>?, names: MutableList<NamedLine>?) {
        val properties = feature.properties
        val geometry = feature.geometry
        if (feature.type != LINESTRING) return
        if (properties["access"] == "no" || truthy(properties["indoor"])) return
        val kind = kindOf(properties["class"] as? String, properties["subclass"] as? String, properties["service"] as? String)
            ?: return
        // The local name, as the street signs show it.
        val label = (properties["name"] as? String)?.trim()
        if (names != null && label.isNullOrEmpty()) return
        for (line in lines(geometry)) {
            if (line.size < 4) continue
            val points = (line.indices step 2).map { tile.toLatLon(line[it].toDouble(), line[it + 1].toDouble(), extent) }
            ways?.add(Way(kind, points))
            if (label != null) names?.add(NamedLine(label, points))
        }
    }

    private val SKETCH_LAYERS = setOf(LAYER, WATER_LAYER, WATERWAY_LAYER, PARK_LAYER, LANDCOVER_LAYER)

    private fun readShape(layer: String, feature: Feature, extent: Int, tile: Tile, shapes: MutableList<MapShape>) {
        val cls = feature.properties["class"] as? String
        val kind = when (layer) {
            WATER_LAYER -> SketchKind.WATER
            WATERWAY_LAYER -> SketchKind.WATERWAY
            PARK_LAYER -> SketchKind.PARK
            LANDCOVER_LAYER -> SketchKind.PARK.takeIf { cls in GREEN }
            else -> SketchKind.road(cls).takeIf { feature.properties["brunnel"] != "tunnel" }
        } ?: return
        // A polygon's rings each start with MOVE_TO, so they read as lines; the area's fill closes them.
        if (feature.type != (if (kind.area) POLYGON else LINESTRING)) return
        for (line in lines(feature.geometry)) {
            if (line.size < 4) continue
            shapes.add(MapShape(kind, (line.indices step 2).map { tile.toLatLon(line[it].toDouble(), line[it + 1].toDouble(), extent) }))
        }
    }

    private fun readPlace(feature: Feature, extent: Int, tile: Tile, places: MutableList<PlaceName>) {
        val kind = PlaceKind.of(feature.properties["class"] as? String) ?: return
        val name = (feature.properties["name"] as? String)?.trim()
        if (name.isNullOrEmpty()) return
        val at = point(feature, extent, tile) ?: return
        places.add(PlaceName(name, kind, at))
    }

    private fun readPoi(feature: Feature, extent: Int, tile: Tile, pois: MutableList<Poi>) {
        val kind = PoiKind.of(feature.properties["class"] as? String) ?: return
        // A landmark is worth telling only by its name.
        val name = (feature.properties["name"] as? String)?.trim()
        if (name.isNullOrEmpty()) return
        val at = point(feature, extent, tile) ?: return
        pois.add(Poi(name, kind, at))
    }

    private fun readEntrance(feature: Feature, extent: Int, tile: Tile, entrances: MutableList<Entrance>) {
        if (feature.properties["subclass"] !in ENTRANCES) return
        val name = (feature.properties["name"] as? String)?.trim()
        if (name.isNullOrEmpty() || name.lowercase() in setOf("lift", "elevator")) return
        val at = point(feature, extent, tile) ?: return
        entrances.add(Entrance(name, at))
    }

    private val ENTRANCES = setOf("subway_entrance", "train_station_entrance")

    /** The first point of a POINT feature. */
    private fun point(feature: Feature, extent: Int, tile: Tile): LatLon? {
        val geometry = feature.geometry
        if (feature.type != POINT || geometry.size < 3 || geometry[0] and 0x7 != MOVE_TO) return null
        return tile.toLatLon(zigzag(geometry[1]).toDouble(), zigzag(geometry[2]).toDouble(), extent)
    }

    /** The lines of a LINESTRING geometry as flat x, y lists in tile units. */
    private fun lines(geometry: IntArray): List<IntArray> {
        val out = ArrayList<IntArray>()
        var current = ArrayList<Int>()
        var x = 0
        var y = 0
        var i = 0
        while (i < geometry.size) {
            val command = geometry[i++]
            val id = command and 0x7
            val count = command ushr 3
            when (id) {
                MOVE_TO, LINE_TO -> repeat(count) {
                    if (i + 1 >= geometry.size) return out.also { add(it, current) }
                    if (id == MOVE_TO) {
                        add(out, current)
                        current = ArrayList()
                    }
                    x += zigzag(geometry[i++])
                    y += zigzag(geometry[i++])
                    current.add(x)
                    current.add(y)
                }
                CLOSE_PATH -> Unit
                else -> return out.also { add(it, current) }
            }
        }
        add(out, current)
        return out
    }

    private fun add(out: MutableList<IntArray>, line: List<Int>) {
        if (line.isNotEmpty()) out.add(line.toIntArray())
    }

    private fun zigzag(n: Int) = (n ushr 1) xor -(n and 1)

    private fun truthy(value: Any?) = when (value) {
        null -> false
        is Boolean -> value
        is Long -> value != 0L
        is String -> value.isNotEmpty() && value != "no" && value != "0"
        else -> true
    }

    /** A Value message: a string, a number or a boolean. */
    private fun value(bytes: ByteArray): Any? {
        val reader = Proto(bytes)
        var out: Any? = null
        while (reader.more()) {
            val (field, wire) = reader.key()
            out = when {
                field == 1 && wire == Proto.LENGTH -> reader.string()
                field == 2 && wire == Proto.FIXED32 -> Float.fromBits(reader.fixed32()).toDouble()
                field == 3 && wire == Proto.FIXED64 -> Double.fromBits(reader.fixed64())
                (field == 4 || field == 5) && wire == Proto.VARINT -> reader.varint()
                field == 6 && wire == Proto.VARINT -> reader.varint().let { (it ushr 1) xor -(it and 1) }
                field == 7 && wire == Proto.VARINT -> reader.varint() != 0L
                else -> {
                    reader.skip(wire)
                    out
                }
            }
        }
        return out
    }

    private const val POINT = 1
    private const val LINESTRING = 2
    private const val POLYGON = 3
    private const val MOVE_TO = 1
    private const val LINE_TO = 2
    private const val CLOSE_PATH = 7
}

/** Just enough of a protobuf reader for vector tiles. */
internal class Proto(private val data: ByteArray) {
    private var pos = 0

    fun more() = pos < data.size

    fun key(): Pair<Int, Int> {
        val key = varint()
        return (key ushr 3).toInt() to (key and 0x7).toInt()
    }

    fun varint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            val b = data[pos++].toInt() and 0xff
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b < 0x80) return result
            shift += 7
            if (shift > 63) throw IndexOutOfBoundsException("varint too long")
        }
    }

    fun bytes(): ByteArray {
        val length = varint().toInt()
        if (length < 0 || pos + length > data.size) throw IndexOutOfBoundsException("field runs past the end")
        return data.copyOfRange(pos, pos + length).also { pos += length }
    }

    fun string() = String(bytes(), Charsets.UTF_8)

    /** Packed unsigned 32-bit varints. */
    fun packed(): IntArray {
        val inner = Proto(bytes())
        val out = ArrayList<Int>()
        while (inner.more()) out.add(inner.varint().toInt())
        return out.toIntArray()
    }

    fun fixed32(): Int {
        if (pos + 4 > data.size) throw IndexOutOfBoundsException("fixed32 runs past the end")
        var v = 0
        for (i in 0 until 4) v = v or ((data[pos + i].toInt() and 0xff) shl (8 * i))
        pos += 4
        return v
    }

    fun fixed64(): Long {
        if (pos + 8 > data.size) throw IndexOutOfBoundsException("fixed64 runs past the end")
        var v = 0L
        for (i in 0 until 8) v = v or ((data[pos + i].toLong() and 0xff) shl (8 * i))
        pos += 8
        return v
    }

    fun skip(wire: Int) {
        when (wire) {
            VARINT -> varint()
            FIXED64 -> pos += 8
            LENGTH -> bytes()
            FIXED32 -> pos += 4
            else -> throw IndexOutOfBoundsException("unknown wire type $wire")
        }
    }

    companion object {
        const val VARINT = 0
        const val FIXED64 = 1
        const val LENGTH = 2
        const val FIXED32 = 5
    }
}
