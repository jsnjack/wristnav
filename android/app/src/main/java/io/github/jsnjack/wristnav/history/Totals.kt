package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.route.TravelMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** The stretches History sums up: the calendar week, month or year. */
enum class Period { WEEK, MONTH, YEAR }

/** One bar's recorded time, from [start]: a day, or a month in a year. */
data class BarTotals(val start: LocalDate, val walkingSeconds: Long, val cyclingSeconds: Long, val transitSeconds: Long) {
    val seconds: Long get() = walkingSeconds + cyclingSeconds + transitSeconds
}

/**
 * History's totals over a [period] from [start] to [end], whatever each
 * journey's mode: a walk's time is walking, a ride's is cycling, and a public
 * transport trip counts its walks as walking and its rides as public
 * transport. Only what the watch recorded counts, on the day it began.
 */
data class Totals(
    val period: Period,
    val start: LocalDate,
    val end: LocalDate,
    val walkingSeconds: Long,
    val cyclingSeconds: Long,
    val transitSeconds: Long,
    val walkingMetres: Double,
    val cyclingMetres: Double,
    /** A bar a day for a week or month, a bar a month for a year, oldest first. */
    val bars: List<BarTotals>,
    /** The time over the same days of the period before: last week from its first day up to this weekday. */
    val previousSeconds: Long,
) {
    val seconds: Long get() = walkingSeconds + cyclingSeconds + transitSeconds

    companion object {
        /** The [period] that holds [today] in [zone]; weeks begin on [firstDay]. */
        fun of(journeys: List<Journey>, period: Period, today: LocalDate, zone: ZoneId, firstDay: DayOfWeek = DayOfWeek.MONDAY): Totals {
            val recorded = journeys.filter { it.recorded != null }.groupBy { it.began.atZone(zone).toLocalDate() }
            fun on(from: LocalDate, to: LocalDate) = recorded.filterKeys { !it.isBefore(from) && !it.isAfter(to) }.values.flatten()
            val start: LocalDate
            val end: LocalDate
            val previousStart: LocalDate
            when (period) {
                Period.WEEK -> {
                    start = today.with(TemporalAdjusters.previousOrSame(firstDay))
                    end = start.plusDays(6)
                    previousStart = start.minusWeeks(1)
                }
                Period.MONTH -> {
                    start = today.withDayOfMonth(1)
                    end = today.with(TemporalAdjusters.lastDayOfMonth())
                    previousStart = start.minusMonths(1)
                }
                Period.YEAR -> {
                    start = today.withDayOfYear(1)
                    end = today.with(TemporalAdjusters.lastDayOfYear())
                    previousStart = start.minusYears(1)
                }
            }
            // The same days before: a month after a shorter one compares with all of it.
            val previousEnd = when (period) {
                Period.WEEK -> today.minusWeeks(1)
                Period.MONTH -> today.minusMonths(1)
                Period.YEAR -> today.minusYears(1)
            }
            val bars = if (period == Period.YEAR) {
                (0L until 12L).map { start.plusMonths(it) }.map { month -> bar(month, on(month, month.with(TemporalAdjusters.lastDayOfMonth()))) }
            } else {
                generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.map { day -> bar(day, recorded[day].orEmpty()) }.toList()
            }
            val all = on(start, end)
            return Totals(
                period, start, end,
                bars.sumOf { it.walkingSeconds },
                bars.sumOf { it.cyclingSeconds },
                bars.sumOf { it.transitSeconds },
                all.sumOf { it.walkingMetres },
                all.sumOf { it.cyclingMetres },
                bars,
                on(previousStart, previousEnd).sumOf { it.walkingSeconds + it.cyclingSeconds + it.transitSeconds },
            )
        }

        private fun bar(start: LocalDate, journeys: List<Journey>) =
            BarTotals(start, journeys.sumOf { it.walkingSeconds }, journeys.sumOf { it.cyclingSeconds }, journeys.sumOf { it.transitSeconds })
    }
}

/** History's list filters, by each journey's mode; none chosen shows them all. */
enum class JourneyFilter(val mode: TravelMode) {
    WALK(TravelMode.WALK),
    RIDE(TravelMode.CYCLE),
    TRANSIT(TravelMode.TRANSIT),
    ;

    fun matches(journey: Journey): Boolean = journey.mode == mode
}
