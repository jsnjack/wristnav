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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jsnjack.wristnav.BuildConfig
import io.github.jsnjack.wristnav.R
import io.github.jsnjack.wristnav.SearchProblem
import io.github.jsnjack.wristnav.SearchState
import io.github.jsnjack.wristnav.WatchLink
import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.history.Journey
import io.github.jsnjack.wristnav.nav.Delivery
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
    /** Favourites and recent destinations, kept on the phone. */
    val saved: SavedPlaces = SavedPlaces(),
    /** The newest walk, ride or trip in History, which the start panel's History row shows. */
    val lastJourney: Journey? = null,
)

/**
 * The main screen's map: the route, or once the walk ended on the watch the
 * whole way walked, since after a reroute the route covers only the part
 * from there.
 */
fun MainUi.mapModel(): MapModel {
    val route = nav.route
    val walked = Journey.parts(nav.ended?.track.orEmpty())
    return MapModel(
        route = route?.points.takeIf { walked.isEmpty() },
        destination = search.pin ?: nav.place?.position,
        here = here,
        rides = route?.rides.orEmpty().map { MapRide(route!!.points.subList(it.board, it.alight + 1), it.colour) },
        walked = walked,
        // A route keeps the mode it was planned for; a place alone shows the mode the next route takes.
        ride = (if (route != null) nav.mode else mode) == TravelMode.CYCLE,
    )
}

/** What the main screen's controls do; the defaults do nothing, for previews and tests. */
interface MainActions {
    fun query(text: String) {}

    fun search(text: String) {}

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

    /** Opens History: every walk, ride and trip. */
    fun history() {}

    /** The walk that just ended on the watch was sent as a ride: count it as a walk. */
    fun changeToWalk() {}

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
    val searchFocus = remember { FocusRequester() }
    var topHeight by remember { mutableIntStateOf(0) }
    var sheetHeight by remember { mutableIntStateOf(0) }
    val phase = ui.nav.phase
    val planned = phase == Phase.PLANNING || phase == Phase.TRIPS || phase == Phase.PREVIEW
    val onTheWay = phase == Phase.NAVIGATING || phase == Phase.ARRIVED
    // Back from a trip shows the other trips again.
    val toTrips = phase == Phase.PREVIEW && ui.nav.trips != null

    // A destination from a share, a suggestion or the map shows its name in the search bar.
    LaunchedEffect(ui.nav.place) {
        val name = ui.nav.place?.name
        if (name != null && !searching) query = name
    }
    BackHandler(enabled = searching) { focus.clearFocus() }
    BackHandler(enabled = !searching && planned) {
        if (toTrips) {
            actions.backToTrips()
        } else {
            query = ""
            actions.cancel()
        }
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
        map(remember(ui) { ui.mapModel() }, padding, onPick)

        Column(
            Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)
                .onSizeChanged { topHeight = it.height },
        ) {
            if (!onTheWay) {
                SearchField(
                    query = query,
                    hint = stringResource(
                        when (savingAs) {
                            FavouriteKind.HOME -> R.string.fav_search_home
                            FavouriteKind.WORK -> R.string.fav_search_work
                            else -> R.string.search_hint
                        },
                    ),
                    focusRequester = searchFocus,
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
                        if (toTrips) {
                            actions.backToTrips()
                        } else if (planned) {
                            query = ""
                            actions.cancel()
                        }
                    },
                    onClear = {
                        query = ""
                        actions.query("")
                    },
                    onFocus = {
                        searching = it
                        if (!it) savingAs = null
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
            val visible = searching && (query.trim().length >= 2 || ui.search.suggestions.isNotEmpty() || savedHits.isNotEmpty())
            AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
                Suggestions(ui.search, savedHits, query.isBlank(), ui.here) { place ->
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
                when (phase) {
                    Phase.IDLE -> Start(ui, actions) { kind ->
                        savingAs = kind
                        query = ""
                        actions.query("")
                        searchFocus.requestFocus()
                    }
                    Phase.PLANNING -> Planning(ui, actions::mode)
                    Phase.TRIPS -> Trips(ui, actions) {
                        query = ""
                        actions.cancel()
                    }
                    Phase.PREVIEW -> if (ui.nav.trip != null) {
                        TripPreview(ui, actions) {
                            query = ""
                            actions.cancel()
                        }
                    } else {
                        Preview(ui, actions) {
                            query = ""
                            actions.cancel()
                        }
                    }
                    Phase.NAVIGATING -> Navigating(ui, actions::reroute, actions::stop)
                    Phase.ARRIVED -> Arrived(ui.nav, actions::history, actions::changeToWalk) {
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

/**
 * The places for what is typed: the walker's favourites and recent
 * destinations first, at once, then the servers' answers that are not among
 * them. With nothing typed, the saved places alone.
 */
@Composable
private fun Suggestions(search: SearchState, saved: List<SavedHit>, empty: Boolean, here: LatLon?, onChoose: (Place) -> Unit) {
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
            LazyColumn(Modifier.heightIn(max = 440.dp)) {
                items(saved) { hit ->
                    val favourite = hit.favourite
                    val title = favourite?.let { favouriteLabel(it) } ?: hit.place.name
                    // Home and Work show the place under their own word.
                    val detail = listOfNotNull(hit.place.name.takeIf { it != title }, hit.place.address).joinToString(", ").ifEmpty { null }
                    SuggestionRow(favourite?.let { favouriteIcon(it.kind) } ?: AppIcons.History, title, detail, hit.place, here, onChoose)
                }
                items(found) { place ->
                    SuggestionRow(Icons.Default.Place, place.name, place.address, place, here, onChoose)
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
private fun SuggestionRow(icon: ImageVector, title: String, detail: String?, place: Place, here: LatLon?, onChoose: (Place) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onChoose(place) }.padding(horizontal = 16.dp, vertical = 10.dp),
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
            ModeSwitch(ui.mode, actions::mode)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Share, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.share_tip),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HistoryRow(ui.lastJourney, actions::history)
        }
    }
    ui.search.problem?.takeIf { it != SearchProblem.NOT_FOUND || ui.search.suggestions.isEmpty() }
        ?.let { ProblemCard(searchProblemText(it)) }
    ui.nav.problem?.let { ProblemCard(problemText(it)) }
    WatchStatus(ui.watch)
}

/**
 * The way into History on the start panel: the last walk, ride or trip
 * with its mode, so one sent in the wrong mode shows, or History alone
 * before the first.
 */
@Composable
private fun HistoryRow(last: Journey?, onOpen: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Icon(AppIcons.History, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.history), style = MaterialTheme.typography.titleMedium)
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
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = muted)
        }
    }
}

@Composable
private fun Planning(ui: MainUi, onMode: (TravelMode) -> Unit) {
    PlaceTitle(ui.nav.place, onClose = null)
    ModeSwitch(ui.mode, onMode)
    Busy(stringResource(if (ui.mode == TravelMode.TRANSIT) R.string.planning_trips else R.string.planning))
}

/** Public transport: the trips to choose from, with when and how to travel. */
@Composable
private fun Trips(ui: MainUi, actions: MainActions, onCancel: () -> Unit) {
    val page = ui.nav.trips ?: return
    PlaceTitle(ui.nav.place, onClose = onCancel) { FavouriteStar(it, ui.saved, actions::saveFavourite, actions::removeFavourite) }
    ModeSwitch(ui.nav.mode, actions::mode)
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
    WatchStatus(ui.watch)
    SendButton(TravelMode.TRANSIT, actions::send)
}

@Composable
private fun Preview(ui: MainUi, actions: MainActions, onCancel: () -> Unit) {
    val route = ui.nav.route ?: return
    // A GPX track's end is no place to save.
    PlaceTitle(ui.nav.place, onClose = onCancel) { place ->
        if (!ui.nav.isTrack) FavouriteStar(place, ui.saved, actions::saveFavourite, actions::removeFavourite)
    }
    ModeSwitch(ui.nav.mode, actions::mode)
    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        Stat(Units.distance(route.distanceMetres), stringResource(R.string.stat_distance))
        Stat(Units.duration(route.durationSeconds), stringResource(timeLabel(ui.nav.mode)))
        Stat(route.turnCount.toString(), pluralStringResource(R.plurals.stat_turns, route.turnCount))
    }
    StreetsProblem(ui.nav.streets)
    WatchStatus(ui.watch)
    SendButton(ui.nav.mode, actions::send)
}

/** Send walk, ride or trip to watch: the last thing tapped names the mode the watch records. */
@Composable
private fun SendButton(mode: TravelMode, onSend: () -> Unit) {
    Button(
        onClick = onSend,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        contentPadding = PaddingValues(horizontal = 24.dp),
    ) {
        Icon(AppIcons.Watch, null, modifier = Modifier.size(20.dp))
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
private fun Arrived(nav: NavState, onHistory: () -> Unit, onChangeToWalk: () -> Unit, onDone: () -> Unit) {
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
        SlowRideNote(ended.distanceMetres, ended.timerSeconds) { if (ended.keptOnGarmin) confirm = true else onChangeToWalk() }
        if (confirm) {
            ChangeModeDialog(TravelMode.WALK, { confirm = false }) {
                confirm = false
                onChangeToWalk()
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onHistory, modifier = Modifier.weight(1f).height(52.dp)) {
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
 * screen again.
 */
@Composable
private fun ModeSwitch(mode: TravelMode, onMode: (TravelMode) -> Unit) {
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
                Icon(modeIcon(option), null, tint = ink, modifier = Modifier.size(22.dp))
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

internal fun modeIcon(mode: TravelMode) = when (mode) {
    TravelMode.WALK -> AppIcons.Walk
    TravelMode.CYCLE -> AppIcons.Bike
    TravelMode.TRANSIT -> AppIcons.Bus
}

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
