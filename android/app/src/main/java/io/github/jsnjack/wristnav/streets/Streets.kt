package io.github.jsnjack.wristnav.streets

import io.github.jsnjack.wristnav.geo.LatLon

/** Street kinds shared with the watch (watch/source/Streets.mc). */
enum class StreetKind(val code: Int) { MAIN(0), MINOR(1), PATH(2) }

/** One street or path. */
data class Way(val kind: StreetKind, val points: List<LatLon>)

/** A street's name and the line it labels, which may join several ways. */
data class NamedLine(val name: String, val points: List<LatLon>)

/** The streets near a route, and the names of those that have one. */
data class StreetData(val ways: List<Way>, val names: List<NamedLine> = emptyList())

class StreetsException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Downloads the streets near a route. */
fun interface StreetSource {
    suspend fun fetch(line: List<LatLon>, radiusMetres: Int): StreetData

    /** The streets near several lines: the walking parts of a public transport trip. */
    suspend fun fetchAll(lines: List<List<LatLon>>, radiusMetres: Int): StreetData {
        val each = lines.map { fetch(it, radiusMetres) }
        return StreetData(each.flatMap { it.ways }, each.flatMap { it.names })
    }
}
