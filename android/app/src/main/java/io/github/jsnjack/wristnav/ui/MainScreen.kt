package io.github.jsnjack.wristnav.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jsnjack.wristnav.BuildConfig
import io.github.jsnjack.wristnav.R
import io.github.jsnjack.wristnav.SearchProblem
import io.github.jsnjack.wristnav.SearchState
import io.github.jsnjack.wristnav.Sending
import io.github.jsnjack.wristnav.WatchLink
import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.history.Journey
import io.github.jsnjack.wristnav.nav.Delivery
import io.github.jsnjack.wristnav.nav.ModeTime
import io.github.jsnjack.wristnav.nav.ModeTimes
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.nav.Problem
import io.github.jsnjack.wristnav.nav.StreetsStatus
import io.github.jsnjack.wristnav.nav.Units
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.search.Favourite
import io.github.jsnjack.wristnav.search.FavouriteKind
import io.github.jsnjack.wristnav.search.SavedHit
import io.github.jsnjack.wristnav.search.SavedPlaces
import io.github.jsnjack.wristnav.search.SavedRoute
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.transit.Trip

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
    /** What public transport is planned with. */
    val transit: TransitOptions = TransitOptions(),
    /** Favourites, recent destinations and saved routes, kept on the phone. */
    val saved: SavedPlaces = SavedPlaces(),
    /** The newest walk, ride or trip in History, which the start panel's History row shows. */
    val lastJourney: Journey? = null,
    /** Where Send to watch is for a route with a chosen start; null when nothing waits. */
    val sending: Sending? = null,
    /** How long the way to a place takes by each mode, for the switch. */
    val times: ModeTimes = ModeTimes(),
    /** The phone's power saving keeps its GPS off while the screen is off, so it cannot help the watch. */
    val powerSaving: Boolean = false,
)

/** The times for the place on the screen, by mode; none for a GPX track, which has its own way. */
private val MainUi.modeTimes: Map<TravelMode, ModeTime>
    get() = if (nav.place != null && nav.place.position == times.to && !nav.isTrack) times.times else emptyMap()

/**
 * The main screen's map: the route, or once the walk ended on the watch the
 * whole way walked, since after a reroute the route covers only the part
 * from there. On the way to a chosen start the route from there is dashed.
 */
fun MainUi.mapModel(): MapModel {
    val route = nav.route
    val walked = Journey.parts(nav.ended?.track.orEmpty())
    return MapModel(
        route = route?.points.takeIf { walked.isEmpty() },
        destination = search.pin ?: nav.place?.position,
        here = here,
        planned = nav.next?.route?.points,
        start = nav.from?.position.takeIf { nav.phase != Phase.NAVIGATING && nav.phase != Phase.ARRIVED },
        rides = route?.rides.orEmpty().map { MapRide(route!!.points.subList(it.board, it.alight + 1), it.colour) },
        walked = walked,
        // A route keeps the mode it was planned for; a place alone shows the mode the next route takes.
        ride = (if (route != null) nav.mode else mode) == TravelMode.CYCLE,
    )
}

/** What the main screen's controls do; the defaults do nothing, for previews and tests. */
interface MainActions {
    /** Suggests places for the text typed so far, as a destination or a [start]. */
    fun query(text: String, start: Boolean = false) {}

    fun search(text: String) {}

    /** [search] for the start of the route on the screen. */
    fun searchStart(text: String) {}

    /** Plans the route on the screen from another start; null is the phone's position. */
    fun startFrom(place: Place?) {}

    /** [startFrom] a point tapped on the map. */
    fun pickStart(point: LatLon) {}

    fun choose(place: Place) {}

    fun pick(point: LatLon) {}

    fun mode(mode: TravelMode) {}

    /** New options for public transport; trips on the screen are planned again. */
    fun transitOptions(options: TransitOptions) {}

    /** Shows one of the listed trips on the map. */
    fun chooseTrip(trip: Trip) {}

    /** From a trip back to the list. */
    fun backToTrips() {}

    /** Earlier trips, or later ones with [later]. */
    fun moreTrips(later: Boolean) {}

    fun send() {}

    /** The answer to [Sending.Away]: to the chosen start first, or straight to the destination. */
    fun sendFromHere(viaStart: Boolean) {}

    fun cancelSending() {}

    /** On the way to the chosen start: sends the route from there now. */
    fun skipStart() {}

    fun saveRoute(route: SavedRoute) {}

    fun removeRoute(route: SavedRoute) {}

    /** Opens the list of saved routes. */
    fun savedRoutes() {}

    fun cancel() {}

    fun reroute() {}

    fun stop() {}

    /** Starts a free ride, or a free walk, on the watch: a recording without a route. */
    fun startFree() {}

    /** The place shared during a walk replaces it. */
    fun replaceWalk() {}

    /** The walk goes on; the shared place is dropped. */
    fun keepWalk() {}

    fun settings() {}

    /** Import GPX: pick a file with a track. */
    fun importTrack() {}

    /** Opens History: every walk, ride and trip. */
    fun history() {}

    /** The walk that just ended on the watch was sent as a ride: count it as a walk. */
    fun changeToWalk() {}

    /** The walk that just ended, [journey] in History, was a run. */
    fun changeToRun(journey: Journey) {}

    /** Saves a favourite; a new Home or Work replaces the old one. */
    fun saveFavourite(favourite: Favourite) {}

    fun removeFavourite(favourite: Favourite) {}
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
    // Add home or Add work: the place chosen next in the search is saved as it.
    var savingAs by remember { mutableStateOf<FavouriteKind?>(null) }
    // The search looks for the start of the route on the screen, or a tap on the map sets it.
    var choosingStart by remember { mutableStateOf(false) }
    var startOnMap by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    var topHeight by remember { mutableIntStateOf(0) }
    var sheetHeight by remember { mutableIntStateOf(0) }
    val phase = ui.nav.phase
    // A plan that failed keeps its destination on the screen.
    val failed = phase == Phase.IDLE && ui.nav.place != null
    val planned = phase == Phase.PLANNING || phase == Phase.TRIPS || phase == Phase.PREVIEW || failed
    val onTheWay = phase == Phase.NAVIGATING || phase == Phase.ARRIVED
    // Back from a trip shows the other trips again.
    val toTrips = phase == Phase.PREVIEW && ui.nav.trips != null

    // A destination from a share, a suggestion or the map shows its name in the search bar.
    LaunchedEffect(ui.nav.place) {
        val name = ui.nav.place?.name
        if (name != null && !searching) query = name
        startOnMap = false
    }
    // Typed coordinates start there at once: the search is done.
    LaunchedEffect(ui.nav.from) { if (choosingStart) focus.clearFocus() }
    val cancel: () -> Unit = {
        query = ""
        actions.cancel()
    }
    val back: () -> Unit = {
        when {
            startOnMap -> startOnMap = false
            toTrips -> actions.backToTrips()
            planned -> cancel()
        }
    }
    val changeStart: () -> Unit = {
        choosingStart = true
        startOnMap = false
        query = ""
        actions.query("", start = true)
        searchFocus.requestFocus()
    }
    BackHandler(enabled = searching) { focus.clearFocus() }
    BackHandler(enabled = !searching && planned) { back() }

    Box(Modifier.fillMaxSize()) {
        val padding = with(density) {
            PaddingValues(top = topHeight.toDp(), bottom = if (searching) 0.dp else sheetHeight.toDp())
        }
        // A tap picks the destination, but never during a walk; while typing it only closes the keyboard.
        val onPick: ((LatLon) -> Unit)? = when {
            searching -> { _ -> focus.clearFocus() }
            onTheWay -> null
            startOnMap -> { point ->
                startOnMap = false
                actions.pickStart(point)
            }
            else -> { point -> actions.pick(point) }
        }
        map(remember(ui) { ui.mapModel() }, padding, onPick)

        Column(
            Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)
                .onSizeChanged { topHeight = it.height },
        ) {
            if (!onTheWay) {
                SearchField(
                    query = query,
                    hint = stringResource(
                        when {
                            choosingStart -> R.string.start_search_hint
                            savingAs == FavouriteKind.HOME -> R.string.fav_search_home
                            savingAs == FavouriteKind.WORK -> R.string.fav_search_work
                            else -> R.string.search_hint
                        },
                    ),
                    focusRequester = searchFocus,
                    showBack = planned || searching,
                    onQuery = {
                        query = it
                        actions.query(it, choosingStart)
                    },
                    onSearch = {
                        if (query.isNotBlank()) {
                            if (choosingStart) actions.searchStart(query) else actions.search(query)
                        }
                    },
                    onBack = {
                        // From the search for a start, back to the route.
                        val toRoute = choosingStart
                        focus.clearFocus()
                        if (!toRoute) back()
                    },
                    onClear = {
                        query = ""
                        actions.query("", choosingStart)
                    },
                    onFocus = {
                        searching = it
                        if (it) {
                            startOnMap = false
                        } else {
                            savingAs = null
                            if (choosingStart) query = ui.nav.place?.name.orEmpty()
                            choosingStart = false
                        }
                    },
                    onImport = actions::importTrack,
                    onSettings = actions::settings,
                )
            }
            // What the walker saved answers at once, before any server.
            val home = stringResource(R.string.fav_home)
            val work = stringResource(R.string.fav_work)
            val savedHits = ui.saved.matching(query) {
                when (it.kind) {
                    FavouriteKind.HOME -> home
                    FavouriteKind.WORK -> work
                    FavouriteKind.OTHER -> it.name
                }
            }
            val visible = searching &&
                (choosingStart || query.trim().length >= 2 || ui.search.suggestions.isNotEmpty() || savedHits.isNotEmpty())
            val startRows: StartRows? = if (choosingStart) {
                StartRows(
                    onHere = {
                        focus.clearFocus()
                        actions.startFrom(null)
                    },
                    onMap = {
                        focus.clearFocus()
                        startOnMap = true
                    },
                )
            } else {
                null
            }
            AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
                Suggestions(ui.search, savedHits, query.isBlank(), ui.here, startRows) { place ->
                    if (choosingStart) {
                        focus.clearFocus()
                        actions.startFrom(place)
                        return@Suggestions
                    }
                    val kind = savingAs
                    savingAs = null
                    query = place.name
                    focus.clearFocus()
                    if (kind != null) actions.saveFavourite(Favourite(kind, place))
                    actions.choose(place)
                }
            }
        }

        if (!searching) {
            Sheet(Modifier.align(Alignment.BottomCenter).onSizeChanged { sheetHeight = it.height }) {
                when {
                    startOnMap -> StartOnMap { startOnMap = false }
                    failed && !ui.search.busy -> NotPlanned(ui, actions, changeStart, cancel)
                    phase == Phase.IDLE -> Start(ui, actions) { kind ->
                        savingAs = kind
                        query = ""
                        actions.query("")
                        searchFocus.requestFocus()
                    }
                    phase == Phase.PLANNING -> Planning(ui, actions, changeStart)
                    phase == Phase.TRIPS -> Trips(ui, actions, changeStart, cancel)
                    phase == Phase.PREVIEW && ui.nav.trip != null -> TripPreview(ui, actions, cancel)
                    phase == Phase.PREVIEW -> Preview(ui, actions, changeStart, cancel)
                    phase == Phase.NAVIGATING -> Navigating(ui, actions::reroute, actions::skipStart, actions::stop)
                    phase == Phase.FREE -> FreeRide(ui, actions::stop)
                    else -> Arrived(ui.nav, ui.lastJourney, actions, cancel)
                }
            }
        }
    }

    if (ui.shareDuringWalk && phase == Phase.NAVIGATING) {
        ShareDuringWalk(ui.nav.place?.name.orEmpty(), actions::replaceWalk, actions::keepWalk)
    }
    (ui.sending as? Sending.Away)?.let { away ->
        AwayFromStart(away.metres, ui.nav.from?.name.orEmpty(), actions::sendFromHere, actions::cancelSending)
    }
}

/**
 * Send to watch, away from the start the walker chose: the watch would be
 * off route at once, so they say where to go. Back or a tap outside sends
 * nothing.
 */
@Composable
private fun AwayFromStart(metres: Double, start: String, onSend: (Boolean) -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.away_title, Units.distance(metres), start)) },
        confirmButton = { TextButton(onClick = { onSend(true) }) { Text(stringResource(R.string.away_start_first)) } },
        dismissButton = { TextButton(onClick = { onSend(false) }) { Text(stringResource(R.string.away_straight)) } },
    )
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
    hint: String,
    focusRequester: FocusRequester,
    showBack: Boolean,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
    onClear: () -> Unit,
    onFocus: (Boolean) -> Unit,
    onImport: () -> Unit,
    onSettings: () -> Unit,
) {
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
                            Text(hint, style = textStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        inner()
                    }
                },
            )
            if (query.isNotEmpty()) {
                IconButton(onClick = onClear) { Icon(Icons.Default.Close, stringResource(R.string.clear)) }
            } else {
                MoreMenu(onImport, onSettings)
            }
        }
    }
}

/** The search bar's menu: Import GPX track, which picks a file, and Settings. */
@Composable
private fun MoreMenu(onImport: () -> Unit, onSettings: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.more_options), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.import_gpx)) },
                leadingIcon = { Icon(AppIcons.Route, null) },
                onClick = {
                    open = false
                    onImport()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.settings)) },
                leadingIcon = { Icon(Icons.Default.Settings, null) },
                onClick = {
                    open = false
                    onSettings()
                },
            )
        }
    }
}

/** The first rows of an empty search for a start: where the phone is, or a point on the map. */
private class StartRows(val onHere: () -> Unit, val onMap: () -> Unit)

/**
 * The places for what is typed: the walker's favourites and recent
 * destinations first, at once, then the servers' answers that are not among
 * them. With nothing typed, the saved places alone, after [start]'s rows.
 */
@Composable
private fun Suggestions(
    search: SearchState,
    saved: List<SavedHit>,
    empty: Boolean,
    here: LatLon?,
    start: StartRows?,
    onChoose: (Place) -> Unit,
) {
    val found = if (empty) emptyList() else search.suggestions.filterNot { place -> saved.any { SavedPlaces.samePlace(it.place, place) } }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = Modifier.padding(top = 8.dp).fillMaxWidth().imePadding(),
    ) {
        Column {
            if (!empty && (search.suggesting || search.busy)) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            } else {
                Spacer(Modifier.height(2.dp))
            }
            fun metresTo(place: Place) = here?.let { Geometry.metres(it, place.position) }
            LazyColumn(Modifier.heightIn(max = 440.dp)) {
                if (start != null && empty) {
                    item { SuggestionRow(AppIcons.MyLocation, stringResource(R.string.my_location), null, null, start.onHere) }
                    item { SuggestionRow(Icons.Default.Place, stringResource(R.string.start_on_map), null, null, start.onMap) }
                }
                items(saved) { hit ->
                    val favourite = hit.favourite
                    val title = favourite?.let { favouriteLabel(it) } ?: hit.place.name
                    // Home and Work show the place under their own word.
                    val detail = listOfNotNull(hit.place.name.takeIf { it != title }, hit.place.address).joinToString(", ").ifEmpty { null }
                    SuggestionRow(favourite?.let { favouriteIcon(it.kind) } ?: AppIcons.History, title, detail, metresTo(hit.place)) { onChoose(hit.place) }
                }
                items(found) { place ->
                    SuggestionRow(Icons.Default.Place, place.name, place.address, metresTo(place)) { onChoose(place) }
                }
            }
            if (!empty && saved.isEmpty() && found.isEmpty()) {
                val problem = search.problem
                Text(
                    if (problem != null) searchProblemText(problem) else stringResource(R.string.searching),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
    }
}

@Composable
private fun SuggestionRow(icon: ImageVector, title: String, detail: String?, metres: Double?, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            detail?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (metres != null) {
            Text(
                Units.distance(metres),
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
                    .background(MaterialTheme.colorScheme.divider),
            )
            Spacer(Modifier.height(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
        }
    }
}

/**
 * Nothing chosen yet: the favourites, how to travel and how to start, the
 * watch, and what went wrong last. [onSet] searches for Home or Work to save.
 */
@Composable
private fun Start(ui: MainUi, actions: MainActions, onSet: (FavouriteKind) -> Unit) {
    when {
        ui.search.busy -> Busy(stringResource(R.string.finding_place))
        else -> {
            Text(stringResource(R.string.start_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            FavouriteChips(ui.saved, actions::choose, onSet, actions::removeFavourite)
            ModeSwitch(ui.mode, emptyMap(), actions::mode)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Share, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.share_tip),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (ui.saved.routes.isNotEmpty()) {
                PanelRow(AppIcons.Bookmark, stringResource(R.string.routes_saved), actions::savedRoutes) {
                    Text(
                        ui.saved.routes.joinToString(" · ") { it.name },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            FreeRow(ui.mode, actions::startFree)
            HistoryRow(ui.lastJourney, actions::history)
        }
    }
    ui.search.problem?.takeIf { it != SearchProblem.NOT_FOUND || ui.search.suggestions.isEmpty() }
        ?.let { ProblemCard(searchProblemText(it)) }
    ui.nav.problem?.let { ProblemCard(problemText(it)) }
    WatchStatus(ui.watch)
}

/**
 * Starts a free ride on the watch, or a free walk outside cycle mode
 * (docs/navigation.md, "Free ride").
 */
@Composable
private fun FreeRow(mode: TravelMode, onStart: () -> Unit) {
    val ride = mode == TravelMode.CYCLE
    PanelRow(modeIcon(if (ride) TravelMode.CYCLE else TravelMode.WALK), stringResource(if (ride) R.string.free_ride else R.string.free_walk), onStart) {
        Text(
            stringResource(R.string.free_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A free ride the phone started: the watch records it, and the phone tells
 * it the street, the area and a walk's landmarks until Stop, which ends
 * only the phone's part.
 */
@Composable
private fun FreeRide(ui: MainUi, onStop: () -> Unit) {
    val ride = ui.nav.mode == TravelMode.CYCLE
    Text(
        stringResource(R.string.on_watch_label),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
    Text(
        stringResource(if (ride) R.string.free_ride else R.string.free_walk),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
    )
    Text(
        stringResource(if (ride) R.string.free_running_ride else R.string.free_running_walk),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    WatchStatus(ui.watch)
    PowerSavingCard(ui.powerSaving)
    Button(
        onClick = onStop,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) {
        Icon(Icons.Default.Close, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.stop_navigation))
    }
}

/**
 * The way into History on the start panel: the last walk, ride or trip
 * with its mode, so one sent in the wrong mode shows, or History alone
 * before the first.
 */
@Composable
private fun HistoryRow(last: Journey?, onOpen: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    PanelRow(AppIcons.History, stringResource(R.string.history), onOpen) {
        if (last != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(modeIcon(last.mode), null, tint = muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    last.destination.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val metres = last.recorded?.distanceMetres ?: last.plannedMetres
                Text(" · " + Units.distance(metres), style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1)
            }
        }
    }
}

/** A row of the start panel that opens another screen, with what it holds as [detail]. */
@Composable
private fun PanelRow(icon: ImageVector, title: String, onOpen: () -> Unit, detail: @Composable () -> Unit) {
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                detail()
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Choose on the map: the next tap there is the start. */
@Composable
private fun StartOnMap(onCancel: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.start_tap_map), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
}

/**
 * Where the route starts, to tap and change, with [save] beside it: Save
 * route, or Saved, which a tap takes back. A GPX track starts where it is
 * drawn, so it has neither.
 */
@Composable
private fun RouteStart(ui: MainUi, actions: MainActions, save: Boolean, onChange: () -> Unit) {
    val nav = ui.nav
    val place = nav.place ?: return
    if (nav.isTrack) return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                .clickable(onClickLabel = stringResource(R.string.start_change), role = Role.Button, onClick = onChange)
                .padding(vertical = 8.dp),
        ) {
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            Icon(if (nav.from == null) AppIcons.MyLocation else Icons.Default.Place, null, tint = muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.route_from, nav.from?.name ?: stringResource(R.string.my_location)),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Default.Edit, null, tint = muted, modifier = Modifier.size(16.dp))
        }
        if (save) {
            val route = SavedRoute(nav.from, place, nav.mode)
            val saved = ui.saved.savedRoute(route)
            TextButton(onClick = { if (saved == null) actions.saveRoute(route) else actions.removeRoute(saved) }) {
                Icon(if (saved == null) AppIcons.BookmarkOutline else AppIcons.Bookmark, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (saved == null) R.string.route_save else R.string.route_saved))
            }
        }
    }
}

/**
 * No way was found, or the phone does not know where it is: the
 * destination stays, to change the start or the mode, which plans again.
 */
@Composable
private fun NotPlanned(ui: MainUi, actions: MainActions, onStart: () -> Unit, onCancel: () -> Unit) {
    PlaceTitle(ui.nav.place, onClose = onCancel)
    RouteStart(ui, actions, save = false, onStart)
    ModeSwitch(ui.mode, ui.modeTimes, actions::mode)
    ui.search.problem?.let { ProblemCard(searchProblemText(it)) }
    ui.nav.problem?.let { ProblemCard(problemText(it)) }
    WatchStatus(ui.watch)
}

@Composable
private fun Planning(ui: MainUi, actions: MainActions, onStart: () -> Unit) {
    PlaceTitle(ui.nav.place, onClose = null)
    RouteStart(ui, actions, save = false, onStart)
    ModeSwitch(ui.mode, ui.modeTimes, actions::mode)
    Busy(stringResource(if (ui.mode == TravelMode.TRANSIT) R.string.planning_trips else R.string.planning))
}

/** Public transport: the trips to choose from, with when and how to travel. */
@Composable
private fun Trips(ui: MainUi, actions: MainActions, onStart: () -> Unit, onCancel: () -> Unit) {
    val page = ui.nav.trips ?: return
    PlaceTitle(ui.nav.place, onClose = onCancel) { FavouriteStar(it, ui.saved, actions::saveFavourite, actions::removeFavourite) }
    RouteStart(ui, actions, save = true, onStart)
    ModeSwitch(ui.nav.mode, ui.modeTimes, actions::mode)
    TransitBar(ui.transit, actions::transitOptions)
    TripList(page, ui.nav.loadingMore, actions::chooseTrip, actions::moreTrips)
}

/** One trip on the map: its times, its steps, and Send to watch. */
@Composable
private fun TripPreview(ui: MainUi, actions: MainActions, onCancel: () -> Unit) {
    val trip = ui.nav.trip ?: return
    // The list of trips showed the address; here the map needs the room.
    PlaceTitle(ui.nav.place, onClose = onCancel, address = false) { FavouriteStar(it, ui.saved, actions::saveFavourite, actions::removeFavourite) }
    TextButton(onClick = actions::backToTrips, contentPadding = PaddingValues(0.dp)) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.trips_all))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TripTitle(trip)
        HorizontalDivider(color = MaterialTheme.colorScheme.divider)
        TripSteps(trip, ui.nav.place?.name.orEmpty())
    }
    Attribution()
    StreetsProblem(ui.nav.streets)
    ui.nav.problem?.let { ProblemCard(problemText(it)) }
    WatchStatus(ui.watch)
    PowerSavingCard(ui.powerSaving)
    SendButton(TravelMode.TRANSIT, ui.sending == Sending.Busy, actions::send)
}

@Composable
private fun Preview(ui: MainUi, actions: MainActions, onStart: () -> Unit, onCancel: () -> Unit) {
    val route = ui.nav.route ?: return
    // A GPX track's end is no place to save.
    PlaceTitle(ui.nav.place, onClose = onCancel) { place ->
        if (!ui.nav.isTrack) FavouriteStar(place, ui.saved, actions::saveFavourite, actions::removeFavourite)
    }
    RouteStart(ui, actions, save = true, onStart)
    ModeSwitch(ui.nav.mode, ui.modeTimes, actions::mode)
    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        Stat(Units.distance(route.distanceMetres), stringResource(R.string.stat_distance))
        Stat(Units.duration(route.durationSeconds), stringResource(timeLabel(ui.nav.mode)))
        Stat(route.turnCount.toString(), pluralStringResource(R.plurals.stat_turns, route.turnCount))
    }
    StreetsProblem(ui.nav.streets)
    ui.nav.problem?.let { ProblemCard(problemText(it)) }
    WatchStatus(ui.watch)
    PowerSavingCard(ui.powerSaving)
    SendButton(ui.nav.mode, ui.sending == Sending.Busy, actions::send)
}

/**
 * Send walk, ride or trip to watch: the last thing tapped names the mode the
 * watch records. [busy] while the phone finds where the walker is, or the
 * way from there to a chosen start.
 */
@Composable
private fun SendButton(mode: TravelMode, busy: Boolean, onSend: () -> Unit) {
    Button(
        onClick = onSend,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        contentPadding = PaddingValues(horizontal = 24.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(AppIcons.Watch, null, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(10.dp))
        val label = when (mode) {
            TravelMode.WALK -> R.string.send_walk_to_watch
            TravelMode.CYCLE -> R.string.send_ride_to_watch
            TravelMode.TRANSIT -> R.string.send_trip_to_watch
        }
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Navigating(ui: MainUi, onReroute: () -> Unit, onSkipStart: () -> Unit, onStop: () -> Unit) {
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
    nav.next?.let { next ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.next_route, next.place.name),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSkipStart) { Text(stringResource(R.string.skip_start)) }
        }
    }
    nav.trip?.let { TripRow(it) }
    nav.route?.takeIf { nav.trip == null }?.let { route ->
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Stat(Units.distance(route.distanceMetres), stringResource(if (nav.reroutes > 0) R.string.stat_new_route else R.string.stat_distance))
            Stat(Units.duration(route.durationSeconds), stringResource(timeLabel(nav.mode)))
            if (nav.reroutes > 0) Stat(nav.reroutes.toString(), pluralStringResource(R.plurals.stat_reroutes, nav.reroutes))
        }
    }
    StreetsProblem(nav.streets)
    DeliveryLine(nav.delivery)
    nav.problem?.let { ProblemCard(problemText(it)) }
    WatchStatus(ui.watch)
    PowerSavingCard(ui.powerSaving)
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

/**
 * At the destination. Once the walker ends the walk on the watch, its
 * numbers show, with a way into History.
 */
@Composable
private fun Arrived(nav: NavState, last: Journey?, actions: MainActions, onDone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            Text(stringResource(R.string.arrived_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(nav.place?.name.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val ended = nav.ended
    if (ended == null) {
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.done)) }
        return
    }
    EndedNumbers(ended, trip = nav.mode == TravelMode.TRANSIT)
    if (ended.ride && Journey.slowForARide(ended.distanceMetres, ended.timerSeconds)) {
        var confirm by remember { mutableStateOf(false) }
        SlowRideNote(ended.distanceMetres, ended.timerSeconds) { if (ended.keptOnGarmin) confirm = true else actions.changeToWalk() }
        if (confirm) {
            ChangeModeDialog(TravelMode.WALK, { confirm = false }) {
                confirm = false
                actions.changeToWalk()
            }
        }
    }
    // The walk once History has it, with its time moving.
    val run = last?.takeIf { it.looksLikeARun && ended.start in it.recorded?.recordings.orEmpty() }
    if (run != null) {
        var confirm by remember { mutableStateOf(false) }
        RunNote(run) { if (ended.keptOnGarmin) confirm = true else actions.changeToRun(run) }
        if (confirm) {
            ChangeToRunDialog({ confirm = false }) {
                confirm = false
                actions.changeToRun(run)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = actions::history, modifier = Modifier.weight(1f).height(52.dp)) {
            Icon(AppIcons.History, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.history))
        }
        Button(onClick = onDone, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.done)) }
    }
}

/**
 * Walk, cycle or public transport, each its icon over its name, so the
 * longest name has the whole segment; a change plans the route on the
 * screen again. With a place on the screen, the time each takes there
 * ([times]) stands beside its icon, where it changes no height.
 */
@Composable
private fun ModeSwitch(mode: TravelMode, times: Map<TravelMode, ModeTime>, onMode: (TravelMode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).border(1.dp, colors.outline, shape).selectableGroup(),
    ) {
        TravelMode.entries.forEachIndexed { index, option ->
            if (index > 0) VerticalDivider(color = colors.outline)
            val selected = option == mode
            val ink = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.weight(1f).fillMaxHeight()
                    .background(if (selected) colors.secondaryContainer else Color.Transparent)
                    .selectable(selected, role = Role.RadioButton) { onMode(option) }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(modeIcon(option), null, tint = ink, modifier = Modifier.size(22.dp))
                    times[option]?.let { ModeTimeText(it, if (selected) colors.onSecondaryContainer else colors.onSurface) }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(modeName(option)),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

/** "12 min", "…" while it is asked for, or a dash when there is none. */
@Composable
private fun ModeTimeText(time: ModeTime, color: Color) {
    val unknown = stringResource(R.string.mode_time_unknown)
    Text(
        when (time) {
            ModeTime.Asking -> "…"
            is ModeTime.Takes -> Units.duration(time.seconds)
            ModeTime.Unknown -> "–"
        },
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp),
        modifier = Modifier.padding(start = 4.dp).semantics { if (time == ModeTime.Unknown) contentDescription = unknown },
    )
}

internal fun modeIcon(mode: TravelMode) = when (mode) {
    TravelMode.WALK -> AppIcons.Walk
    TravelMode.CYCLE -> AppIcons.Bike
    TravelMode.TRANSIT -> AppIcons.Bus
}

/** A journey's icon: its mode's, or a runner for a walk that was a run. */
internal fun journeyIcon(journey: Journey) = if (journey.run) AppIcons.Run else modeIcon(journey.mode)

internal fun modeName(mode: TravelMode) = when (mode) {
    TravelMode.WALK -> R.string.mode_walk
    TravelMode.CYCLE -> R.string.mode_cycle
    TravelMode.TRANSIT -> R.string.mode_transit
}

private fun timeLabel(mode: TravelMode) = when (mode) {
    TravelMode.WALK -> R.string.stat_walk
    TravelMode.CYCLE -> R.string.stat_ride
    TravelMode.TRANSIT -> R.string.stat_trip
}

/** The place's name and address, with [actions] for it (the favourite star) before Close. */
@Composable
private fun PlaceTitle(place: Place?, onClose: (() -> Unit)?, address: Boolean = true, actions: @Composable (Place) -> Unit = {}) {
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(
                place?.name.orEmpty(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            place?.address?.takeIf { address }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (place != null) actions(place)
        if (onClose != null) {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) }
        }
    }
}

@Composable
internal fun Stat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Said only when the streets around the route failed to download: the
 * watch then shows the route alone until a retry brings them.
 */
@Composable
private fun StreetsProblem(status: StreetsStatus) {
    if (status != StreetsStatus.FAILED) return
    Text(stringResource(R.string.streets_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What has reached the watch: the route, then the street map, with a bar while the map's parts go over. */
@Composable
private fun DeliveryLine(delivery: Delivery) {
    val sendingMap = delivery.route && delivery.chunks < delivery.of
    val text = when {
        !delivery.route -> stringResource(R.string.delivery_sending)
        sendingMap -> stringResource(R.string.delivery_map)
        delivery.of > 0 -> stringResource(R.string.delivery_done)
        else -> stringResource(R.string.delivery_route)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (delivery.route && !sendingMap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (sendingMap) {
            LinearProgressIndicator(progress = { delivery.chunks.toFloat() / delivery.of }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * The watch, only when it needs the walker: a quiet line while it is out of
 * reach, a red card when Garmin Connect or the pairing must be fixed first.
 * A connected watch, the usual case, takes no room, and neither do the first
 * moments while the Connect IQ SDK starts.
 */
@Composable
private fun WatchStatus(watch: WatchLink.State) {
    val name = watch.deviceName ?: stringResource(R.string.your_watch)
    when (watch.status) {
        WatchLink.Status.CONNECTED, WatchLink.Status.STARTING -> {}
        WatchLink.Status.DISCONNECTED -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Watch, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.watch_disconnected, name),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        WatchLink.Status.NO_GARMIN_CONNECT -> ProblemCard(stringResource(R.string.watch_no_garmin_connect), AppIcons.Watch)
        WatchLink.Status.UPDATE_GARMIN_CONNECT -> ProblemCard(stringResource(R.string.watch_update_garmin_connect), AppIcons.Watch)
        WatchLink.Status.SDK_ERROR -> ProblemCard(stringResource(R.string.watch_sdk_error), AppIcons.Watch)
        WatchLink.Status.NO_WATCH -> ProblemCard(stringResource(R.string.watch_none), AppIcons.Watch)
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

/** Before and during a walk, since the watch may need this phone's GPS at any time. */
@Composable
private fun PowerSavingCard(on: Boolean) {
    if (on) ProblemCard(stringResource(R.string.power_saving_stops_gps))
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
