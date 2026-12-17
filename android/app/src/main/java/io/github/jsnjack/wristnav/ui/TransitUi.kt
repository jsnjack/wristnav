package io.github.jsnjack.wristnav.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jsnjack.wristnav.R
import io.github.jsnjack.wristnav.nav.Units
import io.github.jsnjack.wristnav.transit.Leg
import io.github.jsnjack.wristnav.transit.RideLeg
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.transit.TransitPreference
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.Trip
import io.github.jsnjack.wristnav.transit.TripPage
import io.github.jsnjack.wristnav.transit.WalkLeg
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.first

/**
 * When and how to travel by public transport, as two chips above the trips:
 * "Leave now" (or the time chosen) and "Options".
 */
@Composable
fun TransitBar(options: TransitOptions, onOptions: (TransitOptions) -> Unit) {
    var choosingTime by remember { mutableStateOf(false) }
    var choosingOptions by remember { mutableStateOf(false) }
    val time = options.time
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssistChip(
            onClick = { choosingTime = true },
            label = {
                Text(
                    when {
                        time == null -> stringResource(R.string.transit_leave_now)
                        options.arriveBy -> stringResource(R.string.transit_arrive_by, clock(time))
                        else -> stringResource(R.string.transit_depart_at, clock(time))
                    },
                )
            },
        )
        AssistChip(
            onClick = { choosingOptions = true },
            label = { Text(stringResource(R.string.transit_options)) },
            leadingIcon = { Icon(Icons.Default.Settings, null, modifier = Modifier.size(18.dp)) },
        )
    }
    if (choosingTime) {
        WhenDialog(options, onDone = { choosingTime = false }) { onOptions(it) }
    }
    if (choosingOptions) {
        OptionsDialog(options, onDone = { choosingOptions = false }) { onOptions(it) }
    }
}

/** Leave now, depart at or arrive by a time today or tomorrow. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhenDialog(options: TransitOptions, onDone: () -> Unit, onChange: (TransitOptions) -> Unit) {
    val zone = ZoneId.systemDefault()
    val context = LocalContext.current
    val shown = options.time?.atZone(zone) ?: Instant.now().atZone(zone)
    // 0: leave now, 1: depart at, 2: arrive by.
    var choice by remember { mutableStateOf(if (options.time == null) 0 else if (options.arriveBy) 2 else 1) }
    var tomorrow by remember { mutableStateOf(shown.toLocalDate().isAfter(LocalDate.now(zone))) }
    val picker = rememberTimePickerState(shown.hour, shown.minute, DateFormat.is24HourFormat(context))
    AlertDialog(
        onDismissRequest = onDone,
        confirmButton = {
            TextButton(onClick = {
                val time = if (choice == 0) {
                    null
                } else {
                    val day = LocalDate.now(zone).plusDays(if (tomorrow) 1 else 0)
                    day.atTime(LocalTime.of(picker.hour, picker.minute)).atZone(zone).toInstant()
                }
                onChange(options.copy(time = time, arriveBy = choice == 2))
                onDone()
            }) { Text(stringResource(R.string.done)) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val labels = listOf(R.string.transit_leave_now, R.string.transit_when_depart, R.string.transit_when_arrive)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    labels.forEachIndexed { index, label ->
                        SegmentedButton(
                            selected = choice == index,
                            onClick = { choice = index },
                            shape = SegmentedButtonDefaults.itemShape(index, labels.size),
                            icon = {},
                        ) { Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
                if (choice != 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !tomorrow, onClick = { tomorrow = false }, label = { Text(stringResource(R.string.transit_today)) })
                        FilterChip(selected = tomorrow, onClick = { tomorrow = true }, label = { Text(stringResource(R.string.transit_tomorrow)) })
                    }
                    TimePicker(picker)
                }
            }
        },
    )
}

/** The modes to ride, the order of the trips, and step-free trips; all remembered. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionsDialog(options: TransitOptions, onDone: () -> Unit, onChange: (TransitOptions) -> Unit) {
    var kinds by remember { mutableStateOf(options.kinds) }
    var preference by remember { mutableStateOf(options.preference) }
    var wheelchair by remember { mutableStateOf(options.wheelchair) }
    AlertDialog(
        onDismissRequest = onDone,
        confirmButton = {
            TextButton(onClick = {
                onChange(options.copy(kinds = kinds, preference = preference, wheelchair = wheelchair))
                onDone()
            }) { Text(stringResource(R.string.done)) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.transit_options)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.transit_modes), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (kind in TransitOptions.CHOOSABLE) {
                        val on = kind in kinds
                        FilterChip(
                            selected = on,
                            // At least one mode stays chosen.
                            onClick = { if (!on) kinds = kinds + kind else if (kinds.size > 1) kinds = kinds - kind },
                            label = { Text(stringResource(kindName(kind))) },
                            leadingIcon = { Icon(kindIcon(kind), null, modifier = Modifier.size(18.dp)) },
                        )
                    }
                }
                Text(stringResource(R.string.transit_route), style = MaterialTheme.typography.titleSmall)
                for (option in TransitPreference.entries) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .selectable(option == preference, role = Role.RadioButton) { preference = option },
                    ) {
                        RadioButton(selected = option == preference, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(preferenceName(option)))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.transit_wheelchair), modifier = Modifier.weight(1f))
                    Switch(checked = wheelchair, onCheckedChange = { wheelchair = it })
                }
            }
        },
    )
}

/**
 * The trips to choose from, as Google Maps lists them, with earlier and
 * later ones on request and the link to the planner's sources that its
 * terms ask for. The recommended one is outlined.
 */
@Composable
fun TripList(page: TripPage, loadingMore: Boolean, onChoose: (Trip) -> Unit, onMore: (Boolean) -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(page.recommended) {
        // Further down than the list shows, the recommended trip comes into view.
        if (page.recommended == null) return@LaunchedEffect
        val index = page.trips.indexOf(page.recommended) + if (page.earlier != null) 1 else 0
        val layout = snapshotFlow { list.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
        val shown = layout.visibleItemsInfo.lastOrNull { it.offset + it.size <= layout.viewportEndOffset }
        if (index > (shown?.index ?: 0)) list.scrollToItem(index - 1)
    }
    // The bar lies over the list's top edge, so the list does not move while more trips load.
    Box {
        LazyColumn(Modifier.heightIn(max = 380.dp), state = list) {
            if (page.earlier != null) {
                item { MoreTrips(Icons.Default.KeyboardArrowUp, R.string.trips_earlier, !loadingMore) { onMore(false) } }
            }
            itemsIndexed(page.trips) { index, trip ->
                val recommended = trip == page.recommended
                // The recommended trip's outline separates it from its neighbours.
                val outlined = recommended || (index > 0 && page.trips[index - 1] == page.recommended)
                if (!outlined && (index > 0 || page.earlier != null)) HorizontalDivider(color = MaterialTheme.colorScheme.divider)
                if (recommended) {
                    RecommendedTrip(trip) { onChoose(trip) }
                } else {
                    TripRow(trip, Modifier.clickable { onChoose(trip) }.padding(vertical = 12.dp))
                }
            }
            if (page.later != null) {
                item {
                    if (page.trips.lastOrNull() != page.recommended) HorizontalDivider(color = MaterialTheme.colorScheme.divider)
                    MoreTrips(Icons.Default.KeyboardArrowDown, R.string.trips_later, !loadingMore) { onMore(true) }
                }
            }
        }
        if (loadingMore) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
    }
    Attribution()
}

/** The trip to take, outlined and named as such. */
@Composable
private fun RecommendedTrip(trip: Trip, onChoose: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.padding(vertical = 4.dp).clip(shape).border(2.dp, accent, shape).clickable(onClick = onChoose).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            stringResource(R.string.trip_recommended),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(accent).padding(horizontal = 6.dp, vertical = 2.dp),
        )
        TripRow(trip)
    }
}

/** Earlier or Later, in line with the trips' text. */
@Composable
private fun MoreTrips(icon: ImageVector, label: Int, enabled: Boolean, onClick: () -> Unit) {
    val ink = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(vertical = 12.dp),
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = ink)
    }
}

/** "Public transport by Transitous", linked to its list of sources. */
@Composable
fun Attribution() {
    val uri = LocalUriHandler.current
    Text(
        stringResource(R.string.transit_attribution),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textDecoration = TextDecoration.Underline,
        modifier = Modifier.clickable { uri.openUri(Transitous.SOURCES_URL) },
    )
}

/** One trip of the list: its times and length, its legs as chips, and where the first ride leaves from. */
@Composable
fun TripRow(trip: Trip, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.trip_times, clock(trip.start), clock(trip.end)),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(Units.duration(trip.seconds.toDouble()), style = MaterialTheme.typography.titleMedium)
        }
        LegChips(trip)
        val first = trip.rides.firstOrNull()
        val from = when {
            first == null -> stringResource(R.string.trip_walk_only) + " · " + Units.distance(trip.walkMetres)
            else -> stringResource(R.string.trip_from, clock(first.start), first.from.name) +
                (first.from.platform?.let { " · " + stringResource(R.string.trip_platform, it) } ?: "")
        }
        Text(from, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Walk 9 › [52] › walk 10: the legs in order, each ride in its line's colours. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LegChips(trip: Trip) {
    // Short walks between two rides, such as across a platform, are left out.
    val legs = trip.legs.filter { it !is WalkLeg || it.seconds >= 60 || trip.legs.size == 1 }
    FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        legs.forEachIndexed { index, leg ->
            // The arrow goes with the leg after it, so no line ends in one.
            Row(
                Modifier.align(Alignment.CenterVertically),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (index > 0) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                LegChip(leg)
            }
        }
    }
}

@Composable
private fun LegChip(leg: Leg) {
    when (leg) {
        is WalkLeg -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Walk, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Text(minutes(leg.seconds), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        is RideLeg -> LineBadge(leg.kind, leg.line, leg.colour)
    }
}

/** The [line]'s name on its [colour], after the icon of its [kind] where known. */
@Composable
fun LineBadge(kind: TransitKind?, line: String, colour: Int?) {
    val background = colour?.let { Color(it) } ?: MaterialTheme.colorScheme.secondaryContainer
    val ink = if (colour == null) MaterialTheme.colorScheme.onSecondaryContainer else inkOn(background)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (kind != null) {
            Icon(kindIcon(kind), null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(3.dp))
        }
        Text(
            line.ifEmpty { "?" },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = ink,
            maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(background).padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/** The most of the screen's height a trip's steps take: two rides fit, and the map above still shows the way. */
private const val STEPS_SHARE = 0.38f

/** The chosen trip's title: when it leaves and arrives, and how long it takes. */
@Composable
fun TripTitle(trip: Trip) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.trip_times, clock(trip.start), clock(trip.end)),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Text(Units.duration(trip.seconds.toDouble()), style = MaterialTheme.typography.titleLarge)
    }
}

/**
 * The chosen trip step by step, as a timetable: the times in a column, each
 * ride a line in its colour from the stop to get on to the stop to get off,
 * the walks between, and the destination. Stop names stand out; the rest is
 * lighter. A long trip scrolls, so Send to watch below stays on the screen.
 */
@Composable
fun TripSteps(trip: Trip, destination: String) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val room = (LocalConfiguration.current.screenHeightDp * STEPS_SHARE).dp
    Column(Modifier.heightIn(max = room).verticalScroll(rememberScrollState())) {
        trip.legs.forEachIndexed { index, leg ->
            when (leg) {
                is WalkLeg -> {
                    if (leg.seconds < 60 && trip.legs.size > 1) return@forEachIndexed
                    StepRow(if (index == 0) clock(trip.start) else "", { Icon(AppIcons.Walk, null, tint = muted, modifier = Modifier.size(20.dp)) }) {
                        Text(
                            stringResource(R.string.step_walk, minutes(leg.seconds)) + " · " + Units.distance(leg.metres),
                            style = MaterialTheme.typography.bodyMedium,
                            color = muted,
                            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                        )
                    }
                }
                is RideLeg -> {
                    val colour = leg.colour?.let { Color(it) } ?: muted
                    StepRow(clock(leg.start), { Rail(colour, start = true) }) {
                        StopName(leg.from.name, after = leg.from.platform?.let { " · " + stringResource(R.string.trip_platform, it) }.orEmpty())
                    }
                    StepRow("", { Rail(colour) }) {
                        Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LineBadge(leg.kind, leg.line, leg.colour)
                                Spacer(Modifier.width(8.dp))
                                Text("→ " + leg.headsign, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                pluralStringResource(R.plurals.step_stops, leg.stopCount, leg.stopCount, minutes(leg.seconds)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = muted,
                            )
                        }
                    }
                    StepRow(clock(leg.end), { Rail(colour, end = true) }) {
                        StopName(leg.to.name, before = stringResource(R.string.step_get_off) + " ", modifier = Modifier.padding(bottom = 8.dp))
                    }
                }
            }
        }
        StepRow(clock(trip.end), { Icon(Icons.Default.Place, null, tint = RouteColor, modifier = Modifier.size(22.dp)) }) {
            StopName(destination.ifEmpty { trip.legs.last().to.name })
        }
    }
}

/** One row of the steps: its time or none, its [mark] (an icon or a part of the ride's line), and what happens. */
@Composable
private fun StepRow(time: String, mark: @Composable () -> Unit, content: @Composable () -> Unit) {
    // Room for "10:11 AM" where the phone has a 12-hour clock; it grows with the text size.
    val width = with(LocalDensity.current) { (if (DateFormat.is24HourFormat(LocalContext.current)) 48.sp else 76.sp).toDp() }
    Row(Modifier.height(IntrinsicSize.Min).semantics(mergeDescendants = true) {}) {
        Text(time, style = MaterialTheme.typography.bodyLarge, maxLines = 1, modifier = Modifier.width(width))
        Box(Modifier.width(22.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) { mark() }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

/** A part of a ride's line: from the dot at the stop to get on, to the one to get off. */
@Composable
private fun Rail(colour: Color, start: Boolean = false, end: Boolean = false) {
    val dot = MaterialTheme.colorScheme.onSurface
    val inside = MaterialTheme.colorScheme.surfaceContainerLow
    // Half the first text line, so the dot stands beside the stop's name.
    val middle = with(LocalDensity.current) { 12.sp.toPx() }
    Canvas(Modifier.fillMaxSize()) {
        val x = size.width / 2
        drawLine(colour, Offset(x, if (start) middle else 0f), Offset(x, if (end) middle else size.height), 5.dp.toPx())
        if (start || end) {
            drawCircle(dot, 6.dp.toPx(), Offset(x, middle))
            drawCircle(inside, 3.dp.toPx(), Offset(x, middle))
        }
    }
}

/** A stop's [name] in bold, with what stands [before] and [after] it lighter. */
@Composable
private fun StopName(name: String, modifier: Modifier = Modifier, before: String = "", after: String = "") {
    Text(
        buildAnnotatedString {
            append(before)
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(name) }
            append(after)
        },
        style = MaterialTheme.typography.bodyLarge,
        modifier = modifier,
    )
}

/** The kind's icon: a bus, a train for metro, tram and rail, a boat for a ferry. */
fun kindIcon(kind: TransitKind): ImageVector = when (kind) {
    TransitKind.BUS -> AppIcons.Bus
    TransitKind.FERRY -> AppIcons.Boat
    TransitKind.METRO, TransitKind.TRAM, TransitKind.TRAIN, TransitKind.OTHER -> AppIcons.Train
}

private fun kindName(kind: TransitKind) = when (kind) {
    TransitKind.BUS -> R.string.kind_bus
    TransitKind.METRO -> R.string.kind_metro
    TransitKind.TRAM -> R.string.kind_tram
    TransitKind.TRAIN, TransitKind.OTHER -> R.string.kind_train
    TransitKind.FERRY -> R.string.kind_ferry
}

private fun preferenceName(preference: TransitPreference) = when (preference) {
    TransitPreference.BEST -> R.string.preference_best
    TransitPreference.FEWER_TRANSFERS -> R.string.preference_fewer_transfers
    TransitPreference.LESS_WALKING -> R.string.preference_less_walking
}

/** "9 min", from seconds rounded to whole minutes. */
private fun minutes(seconds: Long): String = Units.duration(((seconds + 30) / 60 * 60).toDouble())

/** The time of day in the phone's own 12- or 24-hour format. */
@Composable
fun clock(instant: Instant): String {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val pattern = if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a"
    return DateTimeFormatter.ofPattern(pattern, locale).withZone(ZoneId.systemDefault()).format(instant)
}
