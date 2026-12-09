package io.github.jsnjack.wristnav.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jsnjack.wristnav.BuildConfig
import io.github.jsnjack.wristnav.R
import io.github.jsnjack.wristnav.SearchProblem
import io.github.jsnjack.wristnav.SearchState
import io.github.jsnjack.wristnav.WatchLink
import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Delivery
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.nav.Problem
import io.github.jsnjack.wristnav.nav.StreetsStatus
import io.github.jsnjack.wristnav.nav.Units
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.TravelMode

/** Everything the main screen shows. */
data class MainUi(
    val nav: NavState = NavState(),
    val search: SearchState = SearchState(),
    val watch: WatchLink.State = WatchLink.State(),
    val here: LatLon? = null,
    /** The mode the next route is planned for. */
    val mode: TravelMode = TravelMode.WALK,
    /** A place was shared during a walk, and the walker must say whether it replaces the walk. */
    val shareDuringWalk: Boolean = false,
)

/** What the main screen's controls do; the defaults do nothing, for previews and tests. */
interface MainActions {
    fun query(text: String) {}

    fun search(text: String) {}

    fun choose(place: Place) {}

    fun pick(point: LatLon) {}

    fun mode(mode: TravelMode) {}

    fun send() {}

    fun cancel() {}

    fun reroute() {}

    fun stop() {}

    /** The place shared during a walk replaces it. */
    fun replaceWalk() {}

    /** The walk goes on; the shared place is dropped. */
    fun keepWalk() {}

    fun settings() {}

    /** Import GPX: pick a file with a track. */
    fun importTrack() {}
}

/**
 * The map with the route, a search bar with suggestions over it, and a sheet
 * at the bottom for the destination, the route and the watch. [map] draws the
 * map into the space it is given; the padding says what the bars cover, and
 * the callback, when there is one, takes a point tapped on the map.
 */
@Composable
fun MainScreen(ui: MainUi, actions: MainActions, map: @Composable (MapModel, PaddingValues, ((LatLon) -> Unit)?) -> Unit) {
    val density = LocalDensity.current
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var topHeight by remember { mutableIntStateOf(0) }
    var sheetHeight by remember { mutableIntStateOf(0) }
    val phase = ui.nav.phase
    val planned = phase == Phase.PLANNING || phase == Phase.PREVIEW
    val onTheWay = phase == Phase.NAVIGATING || phase == Phase.ARRIVED

    // A destination from a share, a suggestion or the map shows its name in the search bar.
    LaunchedEffect(ui.nav.place) {
        val name = ui.nav.place?.name
        if (name != null && !searching) query = name
    }
    BackHandler(enabled = searching) { focus.clearFocus() }
    BackHandler(enabled = !searching && planned) {
        query = ""
        actions.cancel()
    }

    Box(Modifier.fillMaxSize()) {
        val padding = with(density) {
            PaddingValues(top = topHeight.toDp(), bottom = if (searching) 0.dp else sheetHeight.toDp())
        }
        // A tap picks the destination, but never during a walk; while typing it only closes the keyboard.
        val onPick: ((LatLon) -> Unit)? = when {
            searching -> { _ -> focus.clearFocus() }
            onTheWay -> null
            else -> { point -> actions.pick(point) }
        }
        map(MapModel(ui.nav.route?.points, ui.search.pin ?: ui.nav.place?.position, ui.here), padding, onPick)

        Column(
            Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)
                .onSizeChanged { topHeight = it.height },
        ) {
            if (!onTheWay) {
                SearchField(
                    query = query,
                    showBack = planned || searching,
                    onQuery = {
                        query = it
                        actions.query(it)
                    },
                    onSearch = {
                        if (query.isNotBlank()) actions.search(query)
                    },
                    onBack = {
                        focus.clearFocus()
                        if (planned) {
                            query = ""
                            actions.cancel()
                        }
                    },
                    onClear = {
                        query = ""
                        actions.query("")
                    },
                    onFocus = { searching = it },
                    onSettings = actions::settings,
                )
            }
            AnimatedVisibility(searching && (query.trim().length >= 2 || ui.search.suggestions.isNotEmpty()), enter = fadeIn(), exit = fadeOut()) {
                Suggestions(ui.search, ui.here) { place ->
                    query = place.name
                    focus.clearFocus()
                    actions.choose(place)
                }
            }
        }

        if (!searching) {
            Sheet(Modifier.align(Alignment.BottomCenter).onSizeChanged { sheetHeight = it.height }) {
                when (phase) {
                    Phase.IDLE -> Start(ui, actions::mode, actions::importTrack)
                    Phase.PLANNING -> Planning(ui, actions::mode)
                    Phase.PREVIEW -> Preview(ui, actions::mode, actions::send) {
                        query = ""
                        actions.cancel()
                    }
                    Phase.NAVIGATING -> Navigating(ui, actions::reroute, actions::stop)
                    Phase.ARRIVED -> Arrived(ui.nav) {
                        query = ""
                        actions.cancel()
                    }
                }
            }
        }
    }

    if (ui.shareDuringWalk && phase == Phase.NAVIGATING) {
        ShareDuringWalk(ui.nav.place?.name.orEmpty(), actions::replaceWalk, actions::keepWalk)
    }
}

/**
 * A place shared during a walk would end the walk on the watch, so the
 * walker decides; back or a tap outside keeps the walk.
 */
@Composable
private fun ShareDuringWalk(destination: String, onReplace: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(stringResource(R.string.share_during_walk_title)) },
        text = { Text(stringResource(R.string.share_during_walk_text, destination)) },
        confirmButton = { TextButton(onClick = onReplace) { Text(stringResource(R.string.share_during_walk_replace)) } },
        dismissButton = { TextButton(onClick = onKeep) { Text(stringResource(R.string.share_during_walk_keep)) } },
    )
}

@Composable
private fun SearchField(
    query: String,
    showBack: Boolean,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
    onClear: () -> Unit,
    onFocus: (Boolean) -> Unit,
    onSettings: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            if (showBack) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            } else {
                IconButton(onClick = { focusRequester.requestFocus() }) {
                    Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = textStyle,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.weight(1f).focusRequester(focusRequester).onFocusChanged { onFocus(it.isFocused) },
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(stringResource(R.string.search_hint), style = textStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        inner()
                    }
                },
            )
            if (query.isNotEmpty()) {
                IconButton(onClick = onClear) { Icon(Icons.Default.Close, stringResource(R.string.clear)) }
            } else {
                IconButton(onClick = onSettings) {
                    Icon(Icons.Default.Settings, stringResource(R.string.settings), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Suggestions(search: SearchState, here: LatLon?, onChoose: (Place) -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = Modifier.padding(top = 8.dp).fillMaxWidth().imePadding(),
    ) {
        Column {
            if (search.suggesting || search.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            } else {
                Spacer(Modifier.height(2.dp))
            }
            LazyColumn(Modifier.heightIn(max = 440.dp)) {
                items(search.suggestions) { place ->
                    SuggestionRow(place, here, onChoose)
                }
            }
            val problem = search.problem?.takeIf { search.suggestions.isEmpty() }
            when {
                problem != null -> Text(
                    searchProblemText(problem),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
                search.suggestions.isEmpty() -> Text(
                    stringResource(R.string.searching),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
    }
}

@Composable
private fun SuggestionRow(place: Place, here: LatLon?, onChoose: (Place) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onChoose(place) }.padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Icon(Icons.Default.Place, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(place.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            place.address?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (here != null) {
            Text(
                Units.distance(Geometry.metres(here, place.position)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Sheet(modifier: Modifier, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 16.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 16.dp)) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).size(width = 32.dp, height = 4.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            Spacer(Modifier.height(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
        }
    }
}

/** Nothing chosen yet: how to start, the watch, and what went wrong last. */
@Composable
private fun Start(ui: MainUi, onMode: (TravelMode) -> Unit, onImport: () -> Unit) {
    when {
        ui.search.busy -> Busy(stringResource(R.string.finding_place))
        else -> {
            Text(stringResource(R.string.start_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            ModeSwitch(ui.mode, onMode)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Share, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.share_tip),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.import_gpx))
            }
        }
    }
    ui.search.problem?.takeIf { it != SearchProblem.NOT_FOUND || ui.search.suggestions.isEmpty() }
        ?.let { ProblemCard(searchProblemText(it)) }
    ui.nav.problem?.let { ProblemCard(problemText(it)) }
    WatchStatus(ui.watch)
}

@Composable
private fun Planning(ui: MainUi, onMode: (TravelMode) -> Unit) {
    PlaceTitle(ui.nav.place, onClose = null)
    ModeSwitch(ui.mode, onMode)
    Busy(stringResource(R.string.planning))
}

@Composable
private fun Preview(ui: MainUi, onMode: (TravelMode) -> Unit, onSend: () -> Unit, onCancel: () -> Unit) {
    val route = ui.nav.route ?: return
    PlaceTitle(ui.nav.place, onClose = onCancel)
    ModeSwitch(ui.nav.mode, onMode)
    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        Stat(Units.distance(route.distanceMetres), stringResource(R.string.stat_distance))
        Stat(Units.duration(route.durationSeconds), stringResource(timeLabel(ui.nav.mode)))
        Stat(route.turnCount.toString(), pluralStringResource(R.plurals.stat_turns, route.turnCount))
    }
    // Which server answered: the order in Settings decides, and an outage moves on to the next.
    Text(
        when {
            ui.nav.isTrack -> stringResource(R.string.route_track)
            route.provider != null -> stringResource(R.string.route_from, stringResource(providerName(route.provider)))
            else -> ""
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    StreetsLine(ui.nav.streets, ui.nav.mode, ui.nav.streetsTrimmed)
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    WatchStatus(ui.watch)
    Button(
        onClick = onSend,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        contentPadding = PaddingValues(horizontal = 24.dp),
    ) {
        Icon(AppIcons.Watch, null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.send_to_watch), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Navigating(ui: MainUi, onReroute: () -> Unit, onStop: () -> Unit) {
    val nav = ui.nav
    Text(
        stringResource(R.string.on_watch_label),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
    Text(
        nav.place?.name.orEmpty(),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    nav.route?.let { route ->
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Stat(Units.distance(route.distanceMetres), stringResource(if (nav.reroutes > 0) R.string.stat_new_route else R.string.stat_distance))
            Stat(Units.duration(route.durationSeconds), stringResource(timeLabel(nav.mode)))
            if (nav.reroutes > 0) Stat(nav.reroutes.toString(), pluralStringResource(R.plurals.stat_reroutes, nav.reroutes))
        }
    }
    StreetsLine(nav.streets, nav.mode, nav.streetsTrimmed)
    DeliveryLine(nav.delivery)
    nav.problem?.let { ProblemCard(problemText(it)) }
    WatchStatus(ui.watch)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onReroute, modifier = Modifier.weight(1f).height(52.dp)) {
            Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_reroute_now))
        }
        Button(
            onClick = onStop,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
            modifier = Modifier.weight(1f).height(52.dp),
        ) {
            Icon(Icons.Default.Close, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.stop_navigation))
        }
    }
}

@Composable
private fun Arrived(nav: NavState, onDone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            Text(stringResource(R.string.arrived_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(nav.place?.name.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.done)) }
}

/** Walk or cycle; a change plans the route on the screen again. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeSwitch(mode: TravelMode, onMode: (TravelMode) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        TravelMode.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == mode,
                onClick = { onMode(option) },
                shape = SegmentedButtonDefaults.itemShape(index, TravelMode.entries.size),
                icon = {
                    val icon = if (option == TravelMode.CYCLE) AppIcons.Bike else AppIcons.Walk
                    Icon(icon, null, modifier = Modifier.size(SegmentedButtonDefaults.IconSize))
                },
            ) {
                Text(stringResource(if (option == TravelMode.CYCLE) R.string.mode_cycle else R.string.mode_walk))
            }
        }
    }
}

private fun timeLabel(mode: TravelMode) = if (mode == TravelMode.CYCLE) R.string.stat_ride else R.string.stat_walk

@Composable
private fun PlaceTitle(place: Place?, onClose: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(
                place?.name.orEmpty(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            place?.address?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onClose != null) {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) }
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StreetsLine(status: StreetsStatus, mode: TravelMode, trimmed: Boolean) {
    val (text, color) = when (status) {
        StreetsStatus.NONE, StreetsStatus.LOADING -> stringResource(R.string.streets_loading) to MaterialTheme.colorScheme.onSurfaceVariant
        StreetsStatus.READY -> stringResource(if (trimmed) R.string.streets_trimmed else R.string.streets_ready) to MaterialTheme.colorScheme.primary
        StreetsStatus.FAILED -> stringResource(R.string.streets_failed) to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (mode == TravelMode.CYCLE) AppIcons.Bike else AppIcons.Walk, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

/** What has reached the watch: the route, and how many of the street chunks. */
@Composable
private fun DeliveryLine(delivery: Delivery) {
    val text = when {
        !delivery.route -> stringResource(R.string.delivery_sending)
        delivery.of == 0 -> stringResource(R.string.delivery_route)
        else -> stringResource(R.string.delivery_route_streets, delivery.chunks, delivery.of)
    }
    val done = delivery.route && delivery.chunks == delivery.of && delivery.of > 0
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun providerName(provider: Provider) = when (provider) {
    Provider.BROUTER -> R.string.route_brouter
    Provider.VALHALLA -> R.string.route_valhalla
    Provider.OSRM -> R.string.route_osrm
}

@Composable
private fun WatchStatus(watch: WatchLink.State) {
    val name = watch.deviceName ?: stringResource(R.string.your_watch)
    val connected = watch.status == WatchLink.Status.CONNECTED
    val text = when (watch.status) {
        WatchLink.Status.STARTING -> stringResource(R.string.watch_starting)
        WatchLink.Status.NO_GARMIN_CONNECT -> stringResource(R.string.watch_no_garmin_connect)
        WatchLink.Status.UPDATE_GARMIN_CONNECT -> stringResource(R.string.watch_update_garmin_connect)
        WatchLink.Status.SDK_ERROR -> stringResource(R.string.watch_sdk_error)
        WatchLink.Status.NO_WATCH -> stringResource(R.string.watch_none)
        WatchLink.Status.DISCONNECTED -> stringResource(R.string.watch_disconnected, name)
        WatchLink.Status.CONNECTED -> stringResource(R.string.watch_connected, name)
    }
    val waiting = watch.status == WatchLink.Status.STARTING || watch.status == WatchLink.Status.DISCONNECTED
    val dot = when {
        connected -> MaterialTheme.colorScheme.primary
        waiting -> MaterialTheme.colorScheme.outline
        else -> MaterialTheme.colorScheme.error
    }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Icon(AppIcons.Watch, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        }
    }
    val phone = BuildConfig.VERSION_NAME
    if (watch.appMismatch(phone)) {
        val version = watch.app?.version
        ProblemCard(
            if (version == null) {
                stringResource(R.string.watch_app_older, phone)
            } else {
                stringResource(R.string.watch_app_mismatch, version, phone)
            },
        )
    }
}

@Composable
private fun Busy(text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun ProblemCard(text: String, icon: ImageVector = Icons.Default.Warning) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

@Composable
private fun searchProblemText(problem: SearchProblem) = when (problem) {
    SearchProblem.NOT_FOUND -> stringResource(R.string.problem_not_found)
    SearchProblem.NO_LOCATION -> stringResource(R.string.problem_no_location)
    SearchProblem.SEARCH_FAILED -> stringResource(R.string.problem_search_failed)
    SearchProblem.SUGGESTIONS_DOWN -> stringResource(R.string.problem_suggestions_down)
    SearchProblem.LINK_FAILED -> stringResource(R.string.problem_link_failed)
    SearchProblem.NO_TRACK -> stringResource(R.string.problem_no_track)
}

@Composable
private fun problemText(problem: Problem) = when (problem) {
    Problem.NO_NETWORK -> stringResource(R.string.problem_no_network)
    Problem.NO_ROUTE -> stringResource(R.string.problem_no_route)
    Problem.LIMIT_REACHED -> stringResource(R.string.problem_limit)
    Problem.SERVICE_DOWN -> stringResource(R.string.problem_service_down)
    Problem.TOO_FAR -> stringResource(R.string.problem_too_far)
    Problem.REROUTE_FAILED -> stringResource(R.string.problem_reroute_failed)
}
