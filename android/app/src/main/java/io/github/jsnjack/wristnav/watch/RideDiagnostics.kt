package io.github.jsnjack.wristnav.watch

/** Only these recording totals go into History. Durations use elapsed milliseconds. */
data class RideTotals(
    val elapsed: Int,
    val startTenths: Int,
    val endTenths: Int,
    val flags: Int,
    val firstFix: Int,
    val losses: Int,
    val lost: Int,
    val longest: Int,
    val restarts: Int,
    val phone: Int,
    val stale: Int,
    val paused: Int,
    val transit: Int,
    val acquiring: Int,
) {
    val charged get() = flags and 1 != 0
    val rose get() = flags and 2 != 0 || endTenths > startTenths
    val missing get() = flags and 4 != 0 || startTenths < 0 || endTenths < 0

    /** Whole-watch percentage points, including pauses. */
    val used: Double? get() = if (charged || rose || missing) null else (startTenths - endTenths) / 10.0

    /** Short intervals and tiny changes make an hourly estimate misleading. */
    val perHour: Double? get() = used?.takeIf { it >= 2 && elapsed >= 1_800_000 }?.let { it * 3_600_000 / elapsed }

    /** The same optional versioned header in a summary and a journey. */
    fun encode(): String = listOf(
        1, elapsed, startTenths, endTenths, flags, firstFix, losses, lost, longest, restarts,
        phone, stale, paused, transit, acquiring,
    ).joinToString(",")

    companion object {
        /** Ignore an unsupported or malformed extension without rejecting the track. */
        fun parse(text: String): RideTotals? {
            val n = numbers(text, 15) ?: return null
            if (n[0] != 1 || n[1] < 0 || n[2] !in -1..1000 || n[3] !in -1..1000 || n[4] !in 0..7 ||
                n[5] !in -1..n[1] || n.drop(6).any { it < 0 } || n[8] > n[7] ||
                n[10].toLong() + n[11] + n[12] + n[13] > n[1] || n[7].toLong() + n[12] + n[13] + n[14] > n[1]
            ) return null
            return RideTotals(n[1], n[2], n[3], n[4], n[5], n[6], n[7], n[8], n[9], n[10], n[11], n[12], n[13], n[14])
        }
    }
}

private fun numbers(text: String, size: Int): List<Int>? {
    if (text.length > size * 12) return null
    return text.split(',', limit = size + 1).takeIf { it.size == size }?.map { it.toIntOrNull() ?: return null }
}

/** Short-lived, position-free details for gps.log only. */
data class RideDiagnostics(val totals: RideTotals, val build: String, val lines: List<String>) {
    companion object {
        private val pages = listOf("map", "data", "free", "arrival", "timetable", "waiting")
        private val causes = listOf("acquiring", "silent", "poor", "empty/cached", "recovering")

        /** The reason attached to an existing backup request. */
        fun cause(code: Int?) = code?.let(causes::getOrNull) ?: "unknown"

        /** See docs/protocol.md. Decode only numeric fields, never echo a raw message. */
        fun parse(raw: Any?, build: Any?): RideDiagnostics? {
            if (raw !is String || raw.length > 1200) return null
            val parts = raw.split('|', limit = 7)
            val t = RideTotals.parse(parts.first()) ?: return null
            val id = (build as? String)?.takeIf { it.matches(Regex("[a-f0-9]{10}")) } ?: "unknown"
            val lines = mutableListOf<String>()
            if (parts.size in 3..6) {
                numbers(parts[1], 8)?.let { n ->
                    if (n.take(6).all { it >= 0 }) {
                        lines += "Callbacks · ${n[0]} usable, ${n[1]} poor, ${n[2]} empty/cached"
                        lines += "Longest silence ${n[3]} ms · longest timer gap ${n[4]} ms"
                        lines += "Phone fixes · ${n[5]} rejected · oldest accepted ${age(n[6])}, rejected ${age(n[7])}"
                    }
                }
                numbers(parts[2], 4 * pages.size)?.chunked(4)?.forEachIndexed { index, p ->
                    if (p[1] > 0 && p.all { it >= 0 }) {
                        lines += "${pages[index]} · ${p[0]} ms visible, ${p[1]} frames, ${p[2]} ms drawing, slowest ${p[3]} ms"
                    }
                }
            }
            val incidents = parts.drop(3).take(3).mapNotNull { numbers(it, 9) }.filter { n ->
                n[0] in 1..t.losses && n[1] in 0..t.elapsed && n[2] in 1..3 && n[3] in 0..t.lost &&
                    n.drop(4).all { it >= -1 }
            }.distinctBy { it.first() }
            for (n in incidents) {
                fun offset(index: Int) = if (n[index] < 0) "—" else "+${n[index]} ms"
                lines += "Loss ${n[0]} at ${offset(1)} · ${cause(n[2])}, ${n[3]} ms · asked ${offset(4)}, " +
                    "phone ${offset(5)} (age ${age(n[6])}), retry ${offset(7)}, stable ${offset(8)}"
            }
            if (t.losses > incidents.size) lines += "${t.losses - incidents.size} other incidents omitted"
            return RideDiagnostics(t, id, lines)
        }

        private fun age(seconds: Int) = if (seconds < 0) "—" else "$seconds s"
    }
}
