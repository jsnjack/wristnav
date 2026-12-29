package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.route.TravelMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** The stretches History shows: a calendar week, month or year, or everything. */
enum class Period { WEEK, MONTH, YEAR, ALL }

/** One bar's recorded time, from [start]: a day, a month in a year, or a year of them all. */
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
    /** How many journeys the watch recorded. */
    val activities: Int,
    /** A bar a day for a week or month, a month for a year, a year for all, oldest first. */
    val bars: List<BarTotals>,
    /**
     * The time over the period before: all of it, or while the period still
     * runs the same days, as last week from its first day up to this weekday.
     */
    val previousSeconds: Long,
) {
    val seconds: Long get() = walkingSeconds + cyclingSeconds + transitSeconds
    val metres: Double get() = walkingMetres + cyclingMetres

    operator fun contains(date: LocalDate): Boolean = date in start..end

    companion object {
        /** The [period] that holds [day], up to [today] by default, in [zone]; weeks begin on [firstDay]. */
        fun of(
            journeys: List<Journey>,
            period: Period,
            today: LocalDate,
            zone: ZoneId,
            firstDay: DayOfWeek = DayOfWeek.MONDAY,
            day: LocalDate = today,
        ): Totals {
            val recorded = journeys.filter { it.recorded != null }.groupBy { it.began.atZone(zone).toLocalDate() }
            fun on(from: LocalDate, to: LocalDate) = recorded.filterKeys { !it.isBefore(from) && !it.isAfter(to) }.values.flatten()
            val start: LocalDate
            val end: LocalDate
            val previousStart: LocalDate
            when (period) {
                Period.WEEK -> {
                    start = day.with(TemporalAdjusters.previousOrSame(firstDay))
                    end = start.plusDays(6)
                    previousStart = start.minusWeeks(1)
                }
                Period.MONTH -> {
                    start = day.withDayOfMonth(1)
                    end = day.with(TemporalAdjusters.lastDayOfMonth())
                    previousStart = start.minusMonths(1)
                }
                Period.YEAR -> {
                    start = day.withDayOfYear(1)
                    end = day.with(TemporalAdjusters.lastDayOfYear())
                    previousStart = start.minusYears(1)
                }
                Period.ALL -> {
                    // Every journey counts, also one a changed clock put after today.
                    val days = journeys.map { it.began.atZone(zone).toLocalDate() }
                    start = minOf(days.minOrNull() ?: today, today).withDayOfYear(1)
                    end = maxOf(days.maxOrNull() ?: today, today).with(TemporalAdjusters.lastDayOfYear())
                    previousStart = start
                }
            }
            // The same days before: a month after a shorter one compares with all of it.
            val previousEnd = when {
                period == Period.ALL || today !in start..end -> start.minusDays(1)
                period == Period.WEEK -> today.minusWeeks(1)
                period == Period.MONTH -> today.minusMonths(1)
                else -> today.minusYears(1)
            }
            val bars = if (period == Period.ALL) {
                generateSequence(start) { it.plusYears(1) }.takeWhile { !it.isAfter(end) }
                    .map { year -> bar(year, on(year, year.with(TemporalAdjusters.lastDayOfYear()))) }.toList()
            } else if (period == Period.YEAR) {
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
                all.size,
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
