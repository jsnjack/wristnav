package io.github.jsnjack.wristnav.transit

import io.github.jsnjack.wristnav.net.Http
import io.github.jsnjack.wristnav.streets.Proto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Duration
import java.time.Instant

/** Where the platforms that trains really leave from come from. */
fun interface PlatformSource {
    /** Throws [IOException] when it cannot be read. */
    suspend fun read(): PlatformChanges
}

/**
 * The trains that leave from another platform than planned, by run of the
 * train and station. [stations] has the station of each platform's stop id.
 */
class PlatformChanges(private val changes: Map<String, Map<String, Change>>, private val stations: Map<String, String>) {
    /** From platform [planned] to [actual]. */
    data class Change(val planned: String, val actual: String)

    val size: Int get() = changes.values.sumOf { it.size }

    /**
     * [ride] from the platform it really leaves from. A change counts only
     * when it starts from the platform the planner has too, so that one of
     * another train can never send the walker wrong.
     */
    fun applied(ride: RideLeg): RideLeg {
        val run = OpenOv.run(ride) ?: return ride
        val station = stations[ride.from.id?.substringAfter(OpenOv.PREFIX, "")] ?: return ride
        val change = changes[run]?.get(station)?.takeIf { it.planned == ride.from.platform } ?: return ride
        return ride.copy(from = ride.from.copy(platform = change.actual))
    }
}

/**
 * The Dutch railways' live feed from OpenOV (gtfs.openov.nl), free and
 * without a key. The planner reads the same feed but not its platform changes,
 * an extension of OVapi's (docs/routing.md, "Changed platforms").
 */
class OpenOv(private val http: Http) : PlatformSource {
    override suspend fun read(): PlatformChanges {
        val answer = http.getBytes(URL)
        if (answer.code !in 200..299) throw IOException("OpenOV failed (${answer.code})")
        return withContext(Dispatchers.Default) { parse(answer.body) }
    }

    companion object {
        const val URL = "https://gtfs.openov.nl/gtfs-rt/trainUpdates.pb"

        /** What the planner puts before the feed's own ids. */
        const val PREFIX = "nl-OpenOV_"
        private const val EXTENSION = 1003
        private val TRIP = Regex("""(\d{8})_.*$PREFIX(\d+)""")

        /** The feed's name for the run of a Dutch train: its day and trip; null for any other vehicle. */
        fun run(ride: RideLeg): String? =
            if (ride.kind != TransitKind.TRAIN) null else ride.tripId?.let(TRIP::matchEntire)?.let { "${it.groupValues[1]}:${it.groupValues[2]}" }

        /** Reads a GTFS-realtime message with OVapi's extension. Throws [IOException] when it is something else. */
        fun parse(body: ByteArray): PlatformChanges = try {
            val changes = HashMap<String, Map<String, PlatformChanges.Change>>()
            val stations = HashMap<String, String>()
            fields(body, 2) { entity -> fields(entity, 3) { update -> readUpdate(update, changes, stations) } }
            PlatformChanges(changes, stations)
        } catch (e: IndexOutOfBoundsException) {
            throw IOException("unexpected OpenOV answer", e)
        }

        private fun readUpdate(update: ByteArray, changes: MutableMap<String, Map<String, PlatformChanges.Change>>, stations: MutableMap<String, String>) {
            var trip = ""
            var day = ""
            val moved = HashMap<String, PlatformChanges.Change>()
            each(update) { field, value ->
                if (field == 1) {
                    each(value) { f, v ->
                        if (f == 1) trip = String(v)
                        if (f == 3) day = String(v)
                    }
                } else if (field == 2) {
                    var stop = ""
                    var planned = ""
                    var actual = ""
                    var station = ""
                    each(value) { f, v ->
                        if (f == 4) stop = String(v)
                        if (f == EXTENSION) {
                            each(v) { g, text ->
                                when (g) {
                                    2 -> planned = String(text)
                                    3 -> actual = String(text)
                                    4 -> station = String(text)
                                }
                            }
                        }
                    }
                    if (stop.isNotEmpty() && station.isNotEmpty()) stations[stop] = station
                    if (planned.isNotEmpty() && actual.isNotEmpty() && actual != planned && station.isNotEmpty()) {
                        moved[station] = PlatformChanges.Change(planned, actual)
                    }
                }
            }
            if (moved.isNotEmpty()) changes["$day:$trip"] = moved
        }

        /** Runs [use] on each part [number] of a message. */
        private inline fun fields(message: ByteArray, number: Int, use: (ByteArray) -> Unit) =
            each(message) { field, value -> if (field == number) use(value) }

        /** Runs [use] on every text or nested message in [message]. */
        private inline fun each(message: ByteArray, use: (Int, ByteArray) -> Unit) {
            val reader = Proto(message)
            while (reader.more()) {
                val (field, wire) = reader.key()
                if (wire == Proto.LENGTH) use(field, reader.bytes()) else reader.skip(wire)
            }
        }
    }
}

/**
 * Keeps the platforms of the trains the walker may take right. The feed has
 * every train of the country, 1.8 MB, so it is read only while one of them leaves
 * within [AHEAD], and at most every [EVERY_MS].
 */
class LivePlatforms(
    private val source: PlatformSource,
    /** A monotonic clock in milliseconds. */
    private val clock: () -> Long,
    private val now: () -> Instant = Instant::now,
    private val log: (String) -> Unit = {},
) {
    private var changes: PlatformChanges? = null
    private var readAt: Long? = null

    /** [rides] with the changes read so far. */
    fun applied(rides: List<RideLeg>): List<RideLeg> = changes?.let { rides.map(it::applied) } ?: rides

    fun applied(trip: Trip): Trip = changes?.let { known -> trip.copy(legs = trip.legs.map { if (it is RideLeg) known.applied(it) else it }) } ?: trip

    /** Reads the feed again if it is time to for [rides]; returns whether it did. After a failure the last changes stand. */
    suspend fun refresh(rides: List<RideLeg>): Boolean {
        val from = now()
        if (rides.none { OpenOv.run(it) != null && it.start >= from.minusSeconds(60) && it.start <= from + AHEAD }) return false
        val began = clock()
        readAt?.let { if (began - it < EVERY_MS) return false }
        readAt = began
        return try {
            val read = source.read()
            changes = read
            log("platforms: ${read.size} changes, read in ${clock() - began} ms")
            true
        } catch (_: IOException) {
            log("platforms: no answer after ${clock() - began} ms")
            false
        }
    }

    companion object {
        /** A platform is seldom changed earlier, and the walker has not set off for it yet. */
        val AHEAD: Duration = Duration.ofMinutes(20)

        /** Just under two minutes, for the watch asks about once a minute. */
        const val EVERY_MS = 110_000L
    }
}
