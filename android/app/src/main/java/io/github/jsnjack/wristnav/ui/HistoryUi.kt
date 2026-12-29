package io.github.jsnjack.wristnav.ui

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jsnjack.wristnav.R
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.history.Estimate
import io.github.jsnjack.wristnav.history.HeatLine
import io.github.jsnjack.wristnav.history.Heatmap
import io.github.jsnjack.wristnav.history.Journey
import io.github.jsnjack.wristnav.history.JourneyEvent
import io.github.jsnjack.wristnav.history.JourneyFilter
import io.github.jsnjack.wristnav.history.JourneyLine
import io.github.jsnjack.wristnav.history.JourneyStop
import io.github.jsnjack.wristnav.watch.RideTotals
import io.github.jsnjack.wristnav.history.OwnSpeed
import io.github.jsnjack.wristnav.history.OwnSpeeds
import io.github.jsnjack.wristnav.history.Period
import io.github.jsnjack.wristnav.history.SketchFrame
import io.github.jsnjack.wristnav.history.SpeedProfile
import io.github.jsnjack.wristnav.history.Speeds
import io.github.jsnjack.wristnav.history.Stops
import io.github.jsnjack.wristnav.history.Totals
import io.github.jsnjack.wristnav.nav.Units
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.watch.RideTaken
import io.github.jsnjack.wristnav.watch.WatchSummary
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** What the History screens' controls do; the defaults do nothing, for previews and tests. */
interface HistoryActions {
    /** Detailed events stay on the phone and load only on demand. */
    suspend fun diagnostics(start: Instant): String = ""
    fun back() {}

    fun open(journey: Journey) {}

    /** Gives a journey its own name; blank gives it the destination's back. */
    fun rename(journey: Journey, title: String) {}

    fun delete(journey: Journey) {}

    /** Corrects a walk recorded as a ride, or the other way round. */
    fun changeMode(journey: Journey, mode: TravelMode) {}

    /** Calls a walk a run, or ([run] false) a run a walk again. */
    fun changeRun(journey: Journey, run: Boolean) {}

    fun deleteAll() {}

    /** Plans the way to the journey's destination from where the walker is. */
    fun goThere(journey: Journey) {}

    /** Plans the way walked again, as a track. */
    fun sameWay(journey: Journey) {}

    /** Shares the way walked as a GPX file. */
    fun gpx(journey: Journey) {}
}

/** The time on foot, by bike and aboard public transport: one colour each, in the totals and the bars. */
private val WalkingColor @Composable get() = MaterialTheme.colorScheme.primary
private val TransitColor @Composable get() = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) Color(0xFFE8710A) else Color(0xFFE37400)

/**
 * History (docs/navigation.md, "History"), a period at a time, the current
 * week first: its time walking, cycling and on public transport with a bar
 * a day, then the map of its ways and its activities, newest first. Arrows
 * lead to the weeks, months or years before; All shows everything. The mode
 * filter applies to the map and the list. A tap on the map shows it full
 * screen. [map] draws the map into the space it is given; [sketches] the
 * map behind each journey in the list, which without it shows the way alone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    journeys: List<Journey>,
    today: LocalDate,
    zone: ZoneId,
    actions: HistoryActions,
    sketches: Sketches? = null,
    map: @Composable (MapModel, PaddingValues) -> Unit,
) {
    var period by rememberSaveable { mutableStateOf(Period.WEEK) }
    // A day in the period shown, as LocalDate.toEpochDay; null follows today.
    var shownDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var filter by rememberSaveable { mutableStateOf<JourneyFilter?>(null) }
    var fullMap by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val locale = locale()
    val firstDay = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val day = shownDay?.let(LocalDate::ofEpochDay)?.takeIf { it < today } ?: today
    val totals = remember(journeys, today, period, day, firstDay) { Totals.of(journeys, period, today, zone, firstDay, day) }
    val chosen = remember(journeys, filter) { journeys.filter { journey -> filter?.matches(journey) ?: true } }
    val shown = remember(chosen, totals, zone) { chosen.filter { it.began.atZone(zone).toLocalDate() in totals } }
    fun show(date: LocalDate) {
        shownDay = date.toEpochDay().takeIf { date < today }
    }
    // The newest activity before the period, for an empty one: on Monday the week has none yet.
    val before = remember(chosen, totals, zone) { chosen.map { it.began.atZone(zone).toLocalDate() }.filter { it < totals.start }.maxOrNull() }
    val earlier = remember(journeys, totals, zone) { journeys.any { it.began.atZone(zone).toLocalDate() < totals.start } }
    val colours = HeatColours(WalkingColor.toArgb(), CyclingColor.toArgb(), TransitColor.toArgb())
    val heat = remember(shown, colours) { heatModel(shown, colours) }
    val speeds = remember(journeys) { Estimate.speeds(journeys) }
    if (fullMap && heat != null) {
        BackHandler { fullMap = false }
        FullMap(heat, map) { fullMap = false }
        return
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history)) },
                navigationIcon = {
                    IconButton(onClick = actions::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    if (journeys.isNotEmpty()) {
                        Menu(MenuItem(stringResource(R.string.history_delete_all), Icons.Default.Delete) { confirm = true })
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        val months = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMMyyyy"), locale)
        val side = Modifier.padding(horizontal = 16.dp)
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).navigationBarsPadding(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(key = "period") {
                PeriodCard(
                    totals, speeds, today, locale, side,
                    onPeriod = { period = it },
                    onEarlier = if (earlier) ({ show(totals.start.minusDays(1)) }) else null,
                    onLater = if (today !in totals) ({ show(totals.end.plusDays(1)) }) else null,
                )
            }
            item(key = "activities") {
                Text(
                    stringResource(R.string.history_activities),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = side.padding(top = 20.dp),
                )
            }
            item(key = "filters") { Filters(filter) { filter = it } }
            if (heat != null) {
                item(key = "heatmap") { MapPreview(heat, map, Modifier.fillMaxWidth().padding(vertical = 8.dp).height(200.dp)) { fullMap = true } }
            }
            if (shown.isEmpty()) {
                item(key = "empty") {
                    Column(side.padding(vertical = 12.dp)) {
                        Text(
                            stringResource(if (before == null) R.string.history_empty else R.string.history_empty_period),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (before != null) {
                            OutlinedButton(onClick = { show(before) }, modifier = Modifier.padding(top = 8.dp)) {
                                Text(stringResource(R.string.history_show_last, shortDate(before, locale)))
                            }
                        }
                    }
                }
            }
            // A year's and all activities stand by month; a week or month needs no headings.
            val headed = period == Period.YEAR || period == Period.ALL
            shown.groupBy { YearMonth.from(it.began.atZone(zone)) }.forEach { (month, list) ->
                if (headed) item(key = "month-$month") {
                    Row(side.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
                        Text(
                            months.format(month).uppercase(locale),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        val metres = list.sumOf { it.recorded?.distanceMetres ?: 0.0 }
                        if (metres > 0) {
                            Text(Units.distance(metres), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(list, key = { it.id }) { journey -> JourneyRow(journey, zone, sketches, side) { actions.open(journey) } }
            }
        }
    }
    if (confirm) {
        Confirm(stringResource(R.string.history_delete_all_title), stringResource(R.string.history_delete_text), stringResource(R.string.history_delete), { confirm = false }) {
            confirm = false
            actions.deleteAll()
        }
    }
}

/** The heatmap's colours (ARGB): History's walking, cycling and public transport colours. */
private data class HeatColours(val walk: Int, val cycle: Int, val transit: Int)

/** The heatmap of [journeys] as a map to draw; null when none of them has a way walked. */
private fun heatModel(journeys: List<Journey>, colours: HeatColours): MapModel? {
    val lines = Heatmap.lines(journeys)
    if (lines.isEmpty()) return null
    val heat = lines.map { line ->
        val colour = when (line.kind) {
            HeatLine.Kind.WALK -> colours.walk
            HeatLine.Kind.CYCLE -> colours.cycle
            HeatLine.Kind.TRANSIT -> colours.transit
        }
        MapHeat(line.points, colour)
    }
    return MapModel(heat = heat, heatFocus = Heatmap.focus(lines))
}

/** The speeds that time new walks and rides, with how many journeys taught them ([Estimate.speeds]). */
@Composable
private fun estimates(speeds: OwnSpeeds, locale: Locale): String {
    fun kmh(speed: OwnSpeed) = String.format(locale, "%.1f", speed.kmh)
    val walk = speeds.walk.let {
        if (it.learned) pluralStringResource(R.plurals.history_estimate_walks, it.journeys, kmh(it), it.journeys) else stringResource(R.string.history_estimate_walk, kmh(it))
    }
    val ride = speeds.ride.let {
        if (it.learned) pluralStringResource(R.plurals.history_estimate_rides, it.journeys, kmh(it), it.journeys) else stringResource(R.string.history_estimate_ride, kmh(it))
    }
    return stringResource(R.string.history_estimates, walk, ride)
}

/**
 * The period's stats: which one, with arrows to the one before and after
 * (null where there is none), how many activities, how far and how long, a
 * bar a day (a month for a year, a year for all), the time on foot, by bike
 * and aboard public transport, and the period before when it had any. All
 * ends with the speeds learned.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodCard(
    totals: Totals,
    speeds: OwnSpeeds,
    today: LocalDate,
    locale: Locale,
    modifier: Modifier,
    onPeriod: (Period) -> Unit,
    onEarlier: (() -> Unit)?,
    onLater: (() -> Unit)?,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val names = listOf(R.string.history_period_week, R.string.history_period_month, R.string.history_period_year, R.string.history_period_all)
            Period.entries.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option == totals.period,
                    onClick = { onPeriod(option) },
                    shape = SegmentedButtonDefaults.itemShape(index, Period.entries.size),
                    icon = {},
                ) { Text(stringResource(names[index])) }
            }
        }
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PeriodTitle(totals, today, locale, onEarlier, onLater)
                Text(
                    pluralStringResource(R.plurals.history_all_time_totals, totals.activities, totals.activities, Units.distance(totals.metres), time(totals.seconds)),
                    style = MaterialTheme.typography.titleMedium,
                )
                // One year alone is no comparison.
                if (totals.period != Period.ALL || totals.bars.size > 1) Bars(totals, today, locale)
                Total(AppIcons.Walk, WalkingColor, stringResource(R.string.history_walking), time(totals.walkingSeconds) + " · " + Units.distance(totals.walkingMetres))
                Total(AppIcons.Bike, CyclingColor, stringResource(R.string.history_cycling), time(totals.cyclingSeconds) + " · " + Units.distance(totals.cyclingMetres))
                Total(AppIcons.Bus, TransitColor, stringResource(R.string.history_transit), time(totals.transitSeconds))
                val notes = buildList {
                    if (totals.transitSeconds > 0) add(stringResource(R.string.history_trip_walks))
                    if (totals.previousSeconds > 0) {
                        val runs = today in totals
                        val before = when (totals.period) {
                            Period.WEEK -> if (runs) R.string.history_before_week else R.string.history_before_whole_week
                            Period.MONTH -> if (runs) R.string.history_before_month else R.string.history_before_whole_month
                            else -> if (runs) R.string.history_before_year else R.string.history_before_whole_year
                        }
                        add(stringResource(before, time(totals.previousSeconds)))
                    }
                    if (totals.period == Period.ALL) add(estimates(speeds, locale))
                }
                for (note in notes) {
                    Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** "This week" over its days, "December 2026", "2026" or "All time", between the arrows. */
@Composable
private fun PeriodTitle(totals: Totals, today: LocalDate, locale: Locale, onEarlier: (() -> Unit)?, onLater: (() -> Unit)?) {
    val days = shortDate(totals.start, locale) + " – " + shortDate(totals.end, locale)
    val title = when (totals.period) {
        Period.WEEK -> if (today in totals) stringResource(R.string.history_week) else days
        Period.MONTH -> DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMMyyyy"), locale).format(totals.start)
        Period.YEAR -> totals.start.year.toString()
        Period.ALL -> stringResource(R.string.history_all_time)
    }
    val under = if (totals.period != Period.WEEK) null else if (today in totals) days else totals.start.year.toString()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (totals.period != Period.ALL) {
            IconButton(onClick = { onEarlier?.invoke() }, enabled = onEarlier != null) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.history_earlier))
            }
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (under != null) Text(under, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (totals.period != Period.ALL) {
            IconButton(onClick = { onLater?.invoke() }, enabled = onLater != null) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.history_later))
            }
        }
    }
}

/** "7 Dec" in the phone's language. */
private fun shortDate(date: LocalDate, locale: Locale): String =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMM"), locale).format(date)

@Composable
private fun Total(icon: ImageVector, color: Color, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * The bars, each its time on foot, by bike and aboard stacked against the
 * busiest bar, labelled by weekday, every seventh day of a month, month or
 * year; today's label in the accent colour.
 */
@Composable
private fun Bars(totals: Totals, today: LocalDate, locale: Locale) {
    val bars = totals.bars
    val most = max(bars.maxOfOrNull { it.seconds } ?: 0L, 1L).toFloat()
    val walking = WalkingColor
    val transit = TransitColor
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val gap = when (totals.period) {
        Period.WEEK -> 8.dp
        Period.MONTH -> 2.dp
        Period.YEAR -> 4.dp
        Period.ALL -> 8.dp
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        for (bar in bars) {
            val current = when (totals.period) {
                Period.YEAR -> YearMonth.from(bar.start) == YearMonth.from(today)
                Period.ALL -> bar.start.year == today.year
                else -> bar.start == today
            }
            val label = when (totals.period) {
                Period.WEEK -> bar.start.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).take(2)
                Period.MONTH -> bar.start.dayOfMonth.takeIf { (it - 1) % 7 == 0 }?.toString().orEmpty()
                Period.YEAR -> bar.start.month.getDisplayName(TextStyle.NARROW, locale)
                Period.ALL -> bar.start.year.toString()
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(3.dp)).background(track)) {
                    var top = size.height
                    for ((seconds, color) in listOf(bar.walkingSeconds to walking, bar.cyclingSeconds to CyclingColor, bar.transitSeconds to transit)) {
                        val height = size.height * seconds / most
                        drawRect(color, Offset(0f, top - height), androidx.compose.ui.geometry.Size(size.width, height))
                        top -= height
                    }
                }
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (current) FontWeight.Bold else null,
                    softWrap = false,
                    modifier = Modifier.padding(top = 4.dp).wrapContentWidth(unbounded = true),
                )
            }
        }
    }
}

/** Walk, Cycle and Public transport: one chosen shows only its activities; tapped again, all show. */
@Composable
private fun Filters(filter: JourneyFilter?, onFilter: (JourneyFilter?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (option in JourneyFilter.entries) {
            val selected = option == filter
            FilterChip(
                selected = selected,
                onClick = { onFilter(if (selected) null else option) },
                label = { Text(stringResource(modeName(option.mode))) },
                leadingIcon = { Icon(modeIcon(option.mode), null, modifier = Modifier.size(18.dp)) },
            )
        }
    }
}

/** A journey in the list: the way walked over its map sketch, where to and when, how far, and the time moving, or the total time without one. */
@Composable
private fun JourneyRow(journey: Journey, zone: ZoneId, sketches: Sketches?, modifier: Modifier, onOpen: () -> Unit) {
    val recorded = journey.recorded
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen).padding(vertical = 8.dp),
    ) {
        WayShape(journey, sketches, Modifier.size(WAY_SHAPE))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(journeyName(journey), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(journeyIcon(journey), null, tint = muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                val parts = listOfNotNull(dayAndTime(journey.began, zone), stringResource(R.string.history_gpx).takeIf { journey.isTrack })
                Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Lines(journey.lines)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (recorded != null) {
                Text(Units.distance(recorded.distanceMetres), style = MaterialTheme.typography.titleMedium)
                val seconds = remember(journey) { journey.movingSeconds ?: recorded.totalSeconds }
                Text(Units.duration(seconds.toDouble()), style = MaterialTheme.typography.bodyMedium, color = muted)
            } else {
                Text(Units.distance(journey.plannedMetres), style = MaterialTheme.typography.titleMedium, color = muted)
            }
        }
    }
}

/** The lines ridden, in order; nothing for a walk or a bike ride. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Lines(lines: List<JourneyLine>) {
    if (lines.isEmpty()) return
    FlowRow(
        Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (line in lines) LineBadge(line.kind, line.line, line.colour)
    }
}

/** The square of a journey in the list. */
private val WAY_SHAPE = 56.dp

/** What lies under the way in a journey's square. */
private sealed interface Backdrop {
    /** The sketch is on its way from the cache or the tiles. */
    data object Waiting : Backdrop

    /** The map sketch: water, parks and streets. */
    class Map(val image: ImageBitmap) : Backdrop

    /** No sketch, as offline: the mode's colour, with the way in it. */
    data object Mode : Backdrop
}

/**
 * The way walked, or the route as planned before the watch reported, over
 * a sketch of the map around it (history.Sketch; [sketches] draws it once,
 * then keeps it). A hollow dot marks where it set off and a full one where
 * it ended; a ride on public transport is dashed in the line's colour.
 * Without a sketch the square takes the mode's colour, as does the way.
 */
@Composable
private fun WayShape(journey: Journey, sketches: Sketches?, modifier: Modifier) {
    val density = LocalDensity.current
    val size = with(density) { WAY_SHAPE.roundToPx() }
    val margin = with(density) { 8.dp.toPx() }
    val parts = remember(journey) { journey.walked.ifEmpty { listOf(journey.planned) }.filter { it.size >= 2 } }
    val rides = remember(journey) {
        journey.rides.mapNotNull { ride -> journey.planned.takeIf { ride.alight < it.size }?.let { ride to it.subList(ride.board, ride.alight + 1) } }
    }
    val frame = remember(parts, rides, size, margin) {
        (parts.flatten() + rides.flatMap { it.second }).takeIf { it.isNotEmpty() }?.let { SketchFrame(it, size, margin) }
    }
    val colours = MaterialTheme.colorScheme
    val dark = colours.surface.luminance() < 0.5f
    val start = if (frame == null || sketches == null) Backdrop.Mode else sketches.cached(frame, dark)?.let { Backdrop.Map(it) } ?: Backdrop.Waiting
    val backdrop by produceState(start, frame, dark, sketches) {
        value = start
        if (start != Backdrop.Waiting || frame == null || sketches == null) return@produceState
        value = sketches.draw(frame, dark)?.let { Backdrop.Map(it) } ?: Backdrop.Mode
    }
    // A sketch that comes after the square is shown fades in.
    val shown by animateFloatAsState(if (backdrop is Backdrop.Map) 1f else 0f, tween(200), label = "sketch")
    val modeColour = when (journey.mode) {
        TravelMode.WALK -> WalkingColor
        TravelMode.CYCLE -> CyclingColor
        TravelMode.TRANSIT -> TransitColor
    }
    val square = colours.surfaceContainerHigh
    val casing = colours.surfaceContainerLowest
    val muted = colours.onSurfaceVariant
    Canvas(modifier.clip(RoundedCornerShape(14.dp))) {
        drawRect(square)
        val map = backdrop
        if (map is Backdrop.Map) {
            drawImage(map.image, dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt()), alpha = shown)
        } else if (map == Backdrop.Mode) {
            drawRect(modeColour.copy(alpha = if (dark) 0.2f else 0.13f))
        }
        if (frame == null) return@Canvas
        val project = { p: LatLon -> Offset(frame.x(p), frame.y(p)) }
        val line = when {
            backdrop == Backdrop.Mode -> modeColour
            journey.walked.isEmpty() -> RouteColor
            else -> WalkedColor
        }
        val wide = 5.dp.toPx()
        val stroke = 2.5.dp.toPx()
        val dashes = PathEffect.dashPathEffect(floatArrayOf(2.5.dp.toPx(), 2.dp.toPx()))
        for ((ride, points) in rides) {
            val path = points.map(project)
            drawLine(path, casing, wide, null)
            drawLine(path, ride.colour?.let { Color(it) } ?: muted, stroke, dashes)
        }
        for (part in parts) drawLine(part.map(project), casing, wide, null)
        for (part in parts) drawLine(part.map(project), line, stroke, null)
        val first = parts.firstOrNull()?.first() ?: return@Canvas
        val last = parts.last().last()
        drawCircle(casing, 2.6.dp.toPx(), project(first))
        drawCircle(line, 2.6.dp.toPx(), project(first), style = Stroke(1.6.dp.toPx()))
        drawCircle(line, 3.dp.toPx(), project(last))
        drawCircle(casing, 3.dp.toPx(), project(last), style = Stroke(1.2.dp.toPx()))
    }
}

private fun DrawScope.drawLine(points: List<Offset>, color: Color, width: Float, effect: PathEffect?) {
    if (points.size < 2) return
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        points.drop(1).forEach { lineTo(it.x, it.y) }
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = effect))
}

/**
 * One journey: the map with the route as planned (dashed), the way walked
 * and where the walker left the route, then when, the watch's numbers, the
 * speed over time, what happened on the way, and Go there, Same way and
 * GPX. ⋮ holds Rename, Change to walk (or ride), unless it is a public
 * transport trip, and Delete. A tap on the map shows it full screen, where
 * it pans and zooms; Back returns. [map] draws the map into the space it
 * is given.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JourneyScreen(journey: Journey, zone: ZoneId, actions: HistoryActions, map: @Composable (MapModel, PaddingValues) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var changeTo by remember { mutableStateOf<TravelMode?>(null) }
    var toRun by remember { mutableStateOf(false) }
    var fullMap by rememberSaveable(journey.id) { mutableStateOf(false) }
    val recorded = journey.recorded
    // Garmin Connect has its own copy, which the phone cannot change: ask first.
    val change = { mode: TravelMode -> if (recorded?.keptOnGarmin == true) changeTo = mode else actions.changeMode(journey, mode) }
    val changeToRun = { if (recorded?.keptOnGarmin == true) toRun = true else actions.changeRun(journey, true) }
    val rides = journey.rides.filter { it.alight < journey.planned.size }
        .map { MapRide(journey.planned.subList(it.board, it.alight + 1), it.colour) }
    val marks = journey.events.mapNotNull { event -> event.position.takeIf { event.kind == JourneyEvent.Kind.REROUTE } }
    val stops = remember(journey) { Stops.of(journey) }
    val model = MapModel(
        destination = journey.destination.position, rides = rides, planned = journey.planned, walked = journey.walked,
        marks = marks, stops = stops.map { it.position },
    )
    if (fullMap) {
        BackHandler { fullMap = false }
        FullMap(model, map) { fullMap = false }
        return
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text(journeyName(journey), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = actions::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    val other = when (journey.mode) {
                        TravelMode.WALK -> TravelMode.CYCLE
                        TravelMode.CYCLE -> TravelMode.WALK
                        TravelMode.TRANSIT -> null
                    }
                    val changeItem = other?.let { mode ->
                        val label = if (mode == TravelMode.WALK) R.string.history_change_to_walk else R.string.history_change_to_ride
                        MenuItem(stringResource(label), modeIcon(mode)) { change(mode) }
                    }
                    // A walk can be called a run, and a run a walk again; Garmin Connect has it as a walk either way.
                    val runItem = when {
                        journey.mode != TravelMode.WALK || journey.riddenByBike -> null
                        journey.run -> MenuItem(stringResource(R.string.history_change_to_walk), AppIcons.Walk) { actions.changeRun(journey, false) }
                        else -> MenuItem(stringResource(R.string.history_change_to_run), AppIcons.Run) { changeToRun() }
                    }
                    val rename = MenuItem(stringResource(R.string.history_rename), Icons.Default.Edit) { renaming = true }
                    val items = listOfNotNull(rename, runItem, changeItem, MenuItem(stringResource(R.string.history_delete), Icons.Default.Delete) { confirm = true })
                    Menu(*items.toTypedArray())
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            MapPreview(model, map) { fullMap = true }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(journeyIcon(journey), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    val day = dayAndTime(journey.began, zone, withTime = false)
                    val times = if (recorded != null) {
                        stringResource(R.string.trip_times, timeOfDay(recorded.start, zone), timeOfDay(recorded.end, zone))
                    } else {
                        timeOfDay(journey.sent, zone)
                    }
                    Text("$day, $times", style = MaterialTheme.typography.titleMedium)
                }
                Numbers(journey)
                recorded?.diagnostics?.toSortedMap()?.forEach { (start, totals) ->
                    RecordingHealth(start, totals, zone, actions)
                }
                if (journey.looksLikeAWalk && recorded != null) {
                    SlowRideNote(recorded.distanceMetres, recorded.timerSeconds) { change(TravelMode.WALK) }
                }
                if (journey.looksLikeARun) RunNote(journey) { changeToRun() }
                remember(journey) { Speeds.of(journey) }?.let { SpeedChart(it, journey, zone) }
                Timeline(journey, stops, zone)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { actions.goThere(journey) }, modifier = Modifier.weight(1f).height(48.dp)) {
                        Text(stringResource(R.string.history_go_there), maxLines = 1)
                    }
                    val walked = journey.walked.isNotEmpty()
                    if (walked && journey.mode != TravelMode.TRANSIT) {
                        OutlinedButton(onClick = { actions.sameWay(journey) }, modifier = Modifier.weight(1f).height(48.dp)) {
                            Text(stringResource(R.string.history_same_way), maxLines = 1)
                        }
                    }
                    if (walked) {
                        OutlinedButton(onClick = { actions.gpx(journey) }, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Default.Share, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.history_gpx))
                        }
                    }
                }
            }
        }
    }
    if (confirm) {
        Confirm(
            stringResource(R.string.history_delete_title),
            if (recorded?.keptOnGarmin == true) stringResource(R.string.history_delete_text) else null,
            stringResource(R.string.history_delete),
            { confirm = false },
        ) {
            confirm = false
            actions.delete(journey)
        }
    }
    if (renaming) {
        RenameDialog(journeyName(journey), { renaming = false }) { title ->
            renaming = false
            actions.rename(journey, title)
        }
    }
    changeTo?.let { mode ->
        ChangeModeDialog(mode, { changeTo = null }) {
            changeTo = null
            actions.changeMode(journey, mode)
        }
    }
    if (toRun) {
        ChangeToRunDialog({ toRun = false }) {
            toRun = false
            actions.changeRun(journey, true)
        }
    }
}

/** A journey's or a saved route's own name, which shows instead of the destination's; blank gives that back. */
@Composable
internal fun RenameDialog(name: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(name, TextRange(0, name.length))) }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_rename)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.history_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(text.text) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text.text) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/**
 * A journey's speed over time ([Speeds]) in its mode's colour, with gaps
 * where the watch recorded nothing, on a scale of round speeds and round
 * clock times, against the speed the phone's time for the route assumed
 * (dashed). The top speed shows in the corner; a tap or a sideways drag on
 * the chart marks a moment and shows its time and speed there instead (a
 * finger that scrolls the page marks nothing).
 */
@Composable
private fun SpeedChart(profile: SpeedProfile, journey: Journey, zone: ZoneId) {
    val colour = if (journey.riddenByBike) CyclingColor else WalkingColor
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.divider
    val marker = MaterialTheme.colorScheme.onSurface
    val surface = MaterialTheme.colorScheme.surface
    val locale = locale()
    val estimate = (journey.plannedMetres / journey.plannedSeconds * 3.6).takeIf { journey.plannedSeconds > 0 && journey.mode != TravelMode.TRANSIT }
    val scale = remember(profile, estimate) { Speeds.scale(max(profile.most, estimate ?: 0.0)) }
    val top = scale.last()
    val ticks = remember(profile, zone) { Speeds.timeTicks(profile.start, profile.end, zone) }
    var selected by remember(profile) { mutableStateOf<Int?>(null) }
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelMedium.copy(color = muted)
    val density = LocalDensity.current
    // The scale's labels sit left of the chart, right-aligned to the widest.
    val gutter = with(density) { scale.maxOf { measurer.measure(speedLabel(it), label).size.width }.toFloat() + 8.dp.toPx() }
    val bottom = with(density) { 22.dp.toPx() }
    val span = Duration.between(profile.start, profile.end).seconds.toFloat()
    fun sliceAtX(x: Float, width: Float): Int {
        val fraction = ((x - gutter) / (width - gutter)).coerceIn(0f, 1f)
        return profile.sliceAt(profile.start.plusSeconds((fraction * span).toLong()))
    }
    val clocks = ticks.associateWith { timeOfDay(it, zone) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(stringResource(R.string.history_speed), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            val index = selected
            val readout = if (index == null) {
                stringResource(R.string.history_speed_max, String.format(locale, "%.1f", profile.most))
            } else {
                val at = timeOfDay(profile.middleOf(index), zone)
                profile.kmh[index]?.let { stringResource(R.string.history_speed_at, at, String.format(locale, "%.1f", it)) } ?: at
            }
            Text(readout, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        Canvas(
            Modifier.fillMaxWidth().height(150.dp).testTag("speed")
                .pointerInput(profile, gutter) {
                    detectTapGestures(onTap = { selected = sliceAtX(it.x, size.width.toFloat()) })
                }
                .pointerInput(profile, gutter) {
                    detectHorizontalDragGestures(
                        onDragStart = { selected = sliceAtX(it.x, size.width.toFloat()) },
                        onHorizontalDrag = { change, _ -> selected = sliceAtX(change.position.x, size.width.toFloat()) },
                    )
                },
        ) {
            val left = gutter
            val chart = size.width - left
            val height = size.height - bottom
            fun y(kmh: Double) = (height * (1 - kmh / top)).toFloat()
            fun x(at: Instant) = left + chart * Duration.between(profile.start, at).seconds / span
            // The scale: a line and a label for each round speed.
            for (kmh in scale) {
                val lineY = y(kmh).coerceIn(0.5f, height)
                drawLine(grid, Offset(left, lineY), Offset(size.width, lineY), 1.dp.toPx())
                val text = measurer.measure(speedLabel(kmh), label)
                val textY = (lineY - text.size.height / 2f).coerceIn(0f, size.height - text.size.height)
                drawText(text, topLeft = Offset(left - 8.dp.toPx() - text.size.width, textY))
            }
            // The time axis: a tick and the clock time at each round time.
            for (tick in ticks) {
                val tickX = x(tick)
                drawLine(grid, Offset(tickX, height), Offset(tickX, height + 4.dp.toPx()), 1.dp.toPx())
                val text = measurer.measure(clocks.getValue(tick), label)
                val textX = (tickX - text.size.width / 2f).coerceIn(left, size.width - text.size.width)
                drawText(text, topLeft = Offset(textX, height + 6.dp.toPx()))
            }
            // Each run of slices with a speed is one line with the area under it filled.
            val step = chart * profile.sliceSeconds / span
            var k = 0
            while (k < profile.kmh.size) {
                if (profile.kmh[k] == null) {
                    k++
                    continue
                }
                val run = ArrayList<Offset>()
                while (k < profile.kmh.size && profile.kmh[k] != null) {
                    run.add(Offset(min(left + step * (k + 0.5f), size.width), y(profile.kmh[k]!!)))
                    k++
                }
                val line = Path().apply {
                    moveTo(run.first().x, run.first().y)
                    run.drop(1).forEach { lineTo(it.x, it.y) }
                }
                val area = Path().apply {
                    addPath(line)
                    lineTo(run.last().x, height)
                    lineTo(run.first().x, height)
                    close()
                }
                drawPath(area, colour.copy(alpha = 0.18f))
                drawPath(line, colour, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            if (estimate != null) {
                drawLine(muted, Offset(left, y(estimate)), Offset(size.width, y(estimate)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
            }
            // The moment marked: a line down the chart and a dot on the speed.
            selected?.let { index ->
                val markX = min(left + step * (index + 0.5f), size.width)
                drawLine(marker, Offset(markX, 0f), Offset(markX, height), 1.dp.toPx())
                profile.kmh[index]?.let { kmh ->
                    drawCircle(surface, 6.dp.toPx(), Offset(markX, y(kmh)))
                    drawCircle(colour, 4.5.dp.toPx(), Offset(markX, y(kmh)))
                }
            }
        }
        if (estimate != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = with(density) { gutter.toDp() })) {
                Canvas(Modifier.width(20.dp).height(2.dp)) {
                    drawLine(muted, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.history_speed_estimate, String.format(locale, "%.1f", estimate)), style = MaterialTheme.typography.labelMedium, color = muted)
            }
        }
    }
}

/** A speed on the scale: "20", or "2.5" for a step below one. */
private fun speedLabel(kmh: Double): String = if (kmh % 1.0 == 0.0) kmh.toInt().toString() else "%.1f".format(Locale.ROOT, kmh)

/** Asks before changing a walk or ride saved to Garmin, whose copy there keeps the old mode. */
@Composable
internal fun ChangeModeDialog(mode: TravelMode, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val walk = mode == TravelMode.WALK
    Confirm(
        stringResource(if (walk) R.string.history_change_to_walk_title else R.string.history_change_to_ride_title),
        stringResource(if (walk) R.string.history_change_to_walk_text else R.string.history_change_to_ride_text),
        stringResource(R.string.history_change),
        onDismiss,
        onConfirm,
    )
}

/** Asks before calling a walk saved to Garmin a run: Garmin Connect keeps it as a walk. */
@Composable
internal fun ChangeToRunDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Confirm(
        stringResource(R.string.history_change_to_run_title),
        stringResource(R.string.history_change_to_ride_text),
        stringResource(R.string.history_change),
        onDismiss,
        onConfirm,
    )
}

/**
 * A walk at a running pace (Journey.looksLikeARun): its speed while moving
 * and Change to run, on a journey's page and the arrival card.
 */
@Composable
internal fun RunNote(journey: Journey, onChange: () -> Unit) {
    val recorded = journey.recorded ?: return
    val speed = Units.speed(recorded.distanceMetres, journey.movingSeconds ?: recorded.timerSeconds) ?: return
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Icon(AppIcons.Run, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.fast_walk, speed), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onChange) { Text(stringResource(R.string.history_change_to_run)) }
        }
    }
}

/**
 * A ride at a walking speed (Journey.slowForARide): its average speed and
 * Change to walk, on a journey's page and the arrival card.
 */
@Composable
internal fun SlowRideNote(metres: Double, timerSeconds: Long, onChange: () -> Unit) {
    val speed = Units.speed(metres, timerSeconds) ?: return
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Icon(AppIcons.Walk, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.slow_ride, speed), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onChange) { Text(stringResource(R.string.history_change_to_walk)) }
        }
    }
}

/**
 * A journey's map on its page, or History's heatmap. A layer over it takes
 * every touch, so a drag scrolls the page instead of the map and a pinch
 * never half-zooms it; a tap calls [onOpen].
 */
@Composable
private fun MapPreview(
    model: MapModel,
    map: @Composable (MapModel, PaddingValues) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth().height(280.dp),
    onOpen: () -> Unit,
) {
    Box(modifier) {
        map(model, PaddingValues(0.dp))
        Box(Modifier.matchParentSize().clickable(onClick = onOpen)) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(12.dp).size(40.dp)
                    .shadow(4.dp, CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.Fullscreen, stringResource(R.string.full_screen), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * A journey's map over the whole screen, edge to edge, with a back button
 * over its top corner; the route fits between that and the navigation bar.
 */
@Composable
private fun FullMap(model: MapModel, map: @Composable (MapModel, PaddingValues) -> Unit, onClose: () -> Unit) {
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val direction = LocalLayoutDirection.current
    Box(Modifier.fillMaxSize()) {
        map(
            model,
            PaddingValues(
                start = safe.calculateStartPadding(direction),
                top = safe.calculateTopPadding() + BACK_MARGIN + BACK_SIZE,
                end = safe.calculateEndPadding(direction),
                bottom = safe.calculateBottomPadding(),
            ),
        )
        Surface(
            onClick = onClose,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 6.dp,
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(BACK_MARGIN).size(BACK_SIZE),
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        }
    }
}

private val BACK_MARGIN = 12.dp
private val BACK_SIZE = 48.dp

/** A number on a journey's page: its value, a unit in smaller type, and what it is. */
private data class Stat(val value: String, val unit: String?, val label: String)

/**
 * The watch's numbers, three to a row: distance (against the plan), the
 * total time from start to end, the time moving, average pace or speed,
 * elevation gain, average and highest heart rate, and reroutes. A public
 * transport trip first shows its time walking against its time aboard.
 */
@Composable
private fun Numbers(journey: Journey) {
    val recorded = journey.recorded
    val reroutes = journey.events.count { it.kind == JourneyEvent.Kind.REROUTE }
    val planned = Units.distance(journey.plannedMetres)
    val stats = ArrayList<Stat>()
    val trip = recorded != null && (journey.mode == TravelMode.TRANSIT || recorded.aboardSeconds > 0)
    if (recorded == null) {
        stats.add(Stat(planned, null, stringResource(R.string.stat_planned_distance)))
    } else {
        val ride = journey.mode == TravelMode.CYCLE || recorded.ride
        // A trip's plan includes its rides, which the watch does not record.
        val comparable = journey.plannedMetres > 0 && !trip
        val label = if (comparable) stringResource(R.string.stat_planned, planned) else stringResource(R.string.stat_distance)
        stats.add(Stat(Units.distance(recorded.distanceMetres), null, label))
        // A trip has no time moving: its split above shows its time on foot.
        stats.add(Stat(Units.clock(recorded.totalSeconds), null, stringResource(R.string.stat_total)))
        journey.movingSeconds?.let { stats.add(Stat(Units.clock(it), null, stringResource(R.string.stat_moving))) }
        averageStat(recorded.distanceMetres, recorded.timerSeconds, ride)?.let { stats.add(it) }
        recorded.ascentMetres?.let { stats.add(Stat(it.toString(), "m", stringResource(R.string.stat_elevation))) }
        recorded.averageHeartRate?.let { stats.add(Stat(it.toString(), "bpm", stringResource(R.string.stat_heart_rate))) }
        recorded.maxHeartRate?.let { stats.add(Stat(it.toString(), "bpm", stringResource(R.string.stat_max_heart_rate))) }
    }
    if (reroutes > 0) stats.add(Stat(reroutes.toString(), null, pluralStringResource(R.plurals.stat_reroutes, reroutes)))
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (trip && recorded != null) TripSplit(recorded.timerSeconds, recorded.distanceMetres, recorded.aboardSeconds)
        StatRows(stats, 3)
        if (recorded == null) {
            Text(stringResource(R.string.history_not_recorded), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The average speed of a ride or pace of a walk on the watch's timer, which leaves out pauses; null when too slow to mean anything. */
@Composable
private fun averageStat(metres: Double, timerSeconds: Long, ride: Boolean): Stat? = if (ride) {
    Units.speed(metres, timerSeconds)?.let { Stat(it, "km/h", stringResource(R.string.stat_avg_speed)) }
} else {
    Units.pace(metres, timerSeconds)?.let { Stat(it, "/km", stringResource(R.string.stat_avg_pace)) }
}

/** [stats] in rows of [columns], each column equally wide. */
@Composable
private fun StatRows(stats: List<Stat>, columns: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for (row in stats.chunked(columns)) {
            Row {
                for (stat in row) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            buildAnnotatedString {
                                append(stat.value)
                                stat.unit?.let { withStyle(SpanStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal)) { append(" $it") } }
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Text(stat.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A trip's time on foot against its time aboard, as History's totals count them: one bar, then each with its numbers. */
@Composable
private fun TripSplit(walkingSeconds: Long, walkingMetres: Double, aboardSeconds: Long) {
    val walking = WalkingColor
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (walkingSeconds > 0) Box(Modifier.weight(walkingSeconds.toFloat()).fillMaxHeight().background(walking))
            if (aboardSeconds > 0) Box(Modifier.weight(aboardSeconds.toFloat()).fillMaxHeight().background(TransitColor))
        }
        Row {
            Total(AppIcons.Walk, walking, stringResource(R.string.history_walking), Units.duration(walkingSeconds.toDouble()) + " · " + Units.distance(walkingMetres))
        }
        Row {
            Total(AppIcons.Bus, TransitColor, stringResource(R.string.history_transit), Units.duration(aboardSeconds.toDouble()))
        }
    }
}

/**
 * What happened when: sent, new destinations, [stops], each ride on public
 * transport, arrival, and how the walk ended on the watch. Reroutes show on
 * the map and in the numbers instead.
 */
@Composable
private fun Timeline(journey: Journey, stops: List<JourneyStop>, zone: ZoneId) {
    val recorded = journey.recorded
    val arrivedText = journey.estimatedArrival?.let { stringResource(R.string.event_arrived_estimate, timeOfDay(it, zone)) }
        ?: stringResource(R.string.event_arrived)
    val lines = ArrayList<Pair<Instant, Any>>()
    recorded?.rides.orEmpty().forEach { lines.add(it.boarded to it) }
    for (event in journey.events) {
        eventText(event, arrivedText)?.let { lines.add(event.at to it) }
    }
    for (stop in stops) {
        lines.add(stop.at to stringResource(R.string.event_stop, Units.duration(stop.seconds.toDouble())))
    }
    val arrived = recorded?.arrived
    if (arrived != null && journey.events.none { it.kind == JourneyEvent.Kind.ARRIVED }) {
        lines.add(arrived to arrivedText)
    }
    if (recorded != null) {
        lines.add(recorded.end to stringResource(if (recorded.keptOnGarmin) R.string.event_saved else R.string.event_ended))
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((at, what) in lines.sortedBy { it.first }) {
            // A ride takes three lines; its time stands by the first.
            Row(verticalAlignment = if (what is RideTaken) Alignment.Top else Alignment.CenterVertically) {
                Box(
                    if (what is RideTaken) Modifier.padding(top = 6.dp) else Modifier,
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                }
                Text(
                    timeOfDay(at, zone),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(76.dp).padding(start = 12.dp),
                )
                if (what is RideTaken) RideLines(what, zone) else Text(what.toString(), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** A ride taken: its line and direction, from where to where, and until when, how long and from which platform. */
@Composable
private fun RideLines(ride: RideTaken, zone: ZoneId) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineBadge(ride.kind, ride.line, ride.colour)
            if (ride.headsign.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text("→ " + ride.headsign, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(listOf(ride.from, ride.to).filter { it.isNotEmpty() }.joinToString(" → "), style = MaterialTheme.typography.bodyMedium)
        val details = listOfNotNull(
            stringResource(R.string.event_ride_until, timeOfDay(ride.left, zone)),
            Units.duration(ride.seconds.toDouble()),
            ride.platform?.let { stringResource(R.string.trip_platform, it) },
        )
        Text(details.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = muted)
    }
}

/** The timeline's line for [event]; null for a reroute, which it leaves out. An arrival says [arrived]. */
@Composable
private fun eventText(event: JourneyEvent, arrived: String): String? = when (event.kind) {
    JourneyEvent.Kind.SENT -> event.provider?.let { stringResource(R.string.event_sent_by, providerName(it)) } ?: stringResource(R.string.event_sent)
    JourneyEvent.Kind.NEW_DESTINATION -> stringResource(R.string.event_new_destination, event.name.orEmpty())
    JourneyEvent.Kind.REROUTE -> null
    JourneyEvent.Kind.ARRIVED -> arrived
    JourneyEvent.Kind.STOPPED -> stringResource(R.string.event_stopped)
}

@Composable
private fun providerName(provider: Provider): String = stringResource(
    when (provider) {
        Provider.BROUTER -> R.string.route_brouter
        Provider.VALHALLA -> R.string.route_valhalla
        Provider.OSRM -> R.string.route_osrm
    },
)

/** One choice in a ⋮ menu. */
private class MenuItem(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** ⋮ with [items]. */
@Composable
private fun Menu(vararg items: MenuItem) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more_options)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (item in items) {
                DropdownMenuItem(
                    text = { Text(item.label) },
                    leadingIcon = { Icon(item.icon, null) },
                    onClick = {
                        open = false
                        item.onClick()
                    },
                )
            }
        }
    }
}

@Composable
private fun Confirm(title: String, text: String?, confirmLabel: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = text?.let { { Text(it) } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The phone's language, read so a change redraws the screen. */
@Composable
private fun locale(): Locale = LocalConfiguration.current.locales[0]

/** "3 h 35 min", or "0 min" for none. */
private fun time(seconds: Long): String = if (seconds <= 0) "0 min" else Units.duration(seconds.toDouble())

/** "Wed 10 Dec · 23:59" in the phone's language and clock, or the day alone. */
@Composable
private fun dayAndTime(at: Instant, zone: ZoneId, withTime: Boolean = true): String {
    val locale = locale()
    val day = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEdMMM"), locale).format(at.atZone(zone))
    return if (withTime) "$day · ${timeOfDay(at, zone)}" else day
}

/** "23:59", or "11:59 PM" on a phone set to 12 hours. */
@Composable
private fun timeOfDay(at: Instant, zone: ZoneId): String {
    val locale = locale()
    val pattern = DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(LocalContext.current)) "Hm" else "hm")
    return DateTimeFormatter.ofPattern(pattern, locale).format(at.atZone(zone))
}

/**
 * The arrival card's numbers once the walker ended the walk on the watch:
 * distance and average pace or speed, then the total time from start to end
 * beside the time moving, which a public transport trip ([trip]) does not show.
 */
@Composable
internal fun EndedNumbers(ended: WatchSummary, trip: Boolean) {
    val moving = remember(ended) {
        if (trip) null else Journey.timedParts(ended.track, ended.trackAt).let { (walked, times) -> Stops.movingSeconds(walked, times) }
    }
    val stats = listOfNotNull(
        Stat(Units.distance(ended.distanceMetres), null, stringResource(R.string.stat_distance)),
        averageStat(ended.distanceMetres, ended.timerSeconds, ended.ride),
        Stat(Units.clock(ended.totalSeconds), null, stringResource(R.string.stat_total)),
        moving?.let { Stat(Units.clock(it), null, stringResource(R.string.stat_moving)) },
    )
    StatRows(stats, if (stats.size == 4) 2 else 3)
}

/** The journey's name; a free ride or walk, started on the watch without a route, has no destination to name it by. */
@Composable
private fun journeyName(journey: Journey): String = journey.name.ifBlank {
    stringResource(if (journey.mode == TravelMode.CYCLE) R.string.history_free_ride else R.string.history_free_walk)
}


/** The gauge measures the whole watch, including time spent paused. */
@Composable
private fun RecordingHealth(start: Instant, totals: RideTotals, zone: ZoneId, actions: HistoryActions) {
    var expanded by remember(start) { mutableStateOf(false) }
    val format = remember { java.text.DecimalFormat("0.#") }
    fun gauge(tenths: Int) = if (tenths < 0) "—" else format.format(tenths / 10.0) + "%"
    val used = totals.used
    val change = when {
        totals.charged -> stringResource(R.string.battery_charged)
        totals.missing -> stringResource(R.string.battery_missing)
        totals.rose -> stringResource(R.string.battery_rising)
        used == null || used == 0.0 -> stringResource(R.string.battery_unchanged)
        used == 1.0 -> stringResource(R.string.battery_one_point)
        else -> stringResource(R.string.battery_used, format.format(used))
    }
    val rate = totals.perHour?.let { stringResource(R.string.battery_hourly, format.format(it)) }.orEmpty()
    val gps = when {
        totals.firstFix < 0 -> stringResource(R.string.gps_no_fix)
        totals.losses == 1 -> stringResource(R.string.gps_one_loss)
        else -> stringResource(R.string.gps_losses, totals.losses)
    }
    fun duration(ms: Int) = Units.clock((ms.toLong() + 500) / 1000)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.watch_battery, timeOfDay(start, zone), gauge(totals.startTenths), gauge(totals.endTenths)),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(listOf(change, rate).filter(String::isNotEmpty).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
        Text(gps, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        Text(
            stringResource(R.string.gps_coverage, duration(totals.phone), duration(totals.stale)),
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = { expanded = !expanded }) {
            Text(stringResource(if (expanded) R.string.diagnostics_hide else R.string.diagnostics_show))
        }
        if (expanded) {
            val detail by produceState<String?>(null, start) { value = actions.diagnostics(start) }
            SelectionContainer {
                Text(
                    detail?.ifBlank { stringResource(R.string.diagnostics_unavailable) } ?: "…",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
