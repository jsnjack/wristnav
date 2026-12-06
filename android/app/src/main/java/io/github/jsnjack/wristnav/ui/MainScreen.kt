package io.github.jsnjack.wristnav.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jsnjack.wristnav.Navigator
import io.github.jsnjack.wristnav.R
import io.github.jsnjack.wristnav.SearchProblem
import io.github.jsnjack.wristnav.SearchState
import io.github.jsnjack.wristnav.WatchLink
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.nav.Problem
import io.github.jsnjack.wristnav.nav.StreetsStatus
import io.github.jsnjack.wristnav.nav.Units
import io.github.jsnjack.wristnav.route.Provider

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    navigator: Navigator,
    onFind: (String) -> Unit,
    onChoose: (Place) -> Unit,
    onSend: () -> Unit,
) {
    val state by navigator.state.collectAsStateWithLifecycle()
    val search by navigator.search.collectAsStateWithLifecycle()
    val watch by navigator.watch.state.collectAsStateWithLifecycle()
    val settings by navigator.settings.values.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    if (showSettings) {
        BackHandler { showSettings = false }
        SettingsScreen(navigator.settings, onBack = { showSettings = false })
        return
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = { TextButton(onClick = { showSettings = true }) { Text(stringResource(R.string.settings)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WatchStatus(watch)
            if (!settings.hasRouting) {
                Notice(stringResource(R.string.keys_missing)) {
                    TextButton(onClick = { showSettings = true }) { Text(stringResource(R.string.open_settings)) }
                }
            }
            when (state.phase) {
                Phase.IDLE -> SearchPanel(search, state.problem, onFind, onChoose)
                Phase.PLANNING -> Busy(stringResource(R.string.planning, state.place?.name.orEmpty()))
                Phase.PREVIEW -> Preview(state, watch, onSend, navigator::cancel)
                Phase.NAVIGATING -> Navigating(state, navigator::rerouteNow, navigator::stop)
                Phase.ARRIVED -> Arrived(state, navigator::cancel)
            }
        }
    }
}

@Composable
private fun WatchStatus(watch: WatchLink.State) {
    val name = watch.deviceName ?: stringResource(R.string.your_watch)
    val text = when (watch.status) {
        WatchLink.Status.STARTING -> stringResource(R.string.watch_starting)
        WatchLink.Status.NO_GARMIN_CONNECT -> stringResource(R.string.watch_no_garmin_connect)
        WatchLink.Status.UPDATE_GARMIN_CONNECT -> stringResource(R.string.watch_update_garmin_connect)
        WatchLink.Status.SDK_ERROR -> stringResource(R.string.watch_sdk_error)
        WatchLink.Status.NO_WATCH -> stringResource(R.string.watch_none)
        WatchLink.Status.DISCONNECTED -> stringResource(R.string.watch_disconnected, name)
        WatchLink.Status.CONNECTED -> stringResource(R.string.watch_connected, name)
    }
    val color = if (watch.status == WatchLink.Status.CONNECTED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    Text(text, color = color, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun SearchPanel(search: SearchState, problem: Problem?, onFind: (String) -> Unit, onChoose: (Place) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        label = { Text(stringResource(R.string.search_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) onFind(query) }),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = { onFind(query) }, enabled = query.isNotBlank() && !search.busy) {
        Text(stringResource(R.string.search))
    }
    if (search.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    search.problem?.let { Problem(searchProblemText(it)) }
    problem?.let { Problem(problemText(it)) }
    for (place in search.results) {
        Card(Modifier.fillMaxWidth().clickable { onChoose(place) }) {
            Column(Modifier.padding(12.dp)) {
                Text(place.name, style = MaterialTheme.typography.titleMedium)
                place.address?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
    if (search.results.isEmpty() && !search.busy) {
        Text(stringResource(R.string.share_tip), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Preview(state: NavState, watch: WatchLink.State, onSend: () -> Unit, onCancel: () -> Unit) {
    val route = state.route ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(state.place?.name.orEmpty(), style = MaterialTheme.typography.titleLarge)
            state.place?.address?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Text(
                stringResource(
                    R.string.route_summary,
                    Units.distance(route.distanceMetres),
                    Units.duration(route.durationSeconds),
                    pluralStringResource(R.plurals.turns, route.turnCount, route.turnCount),
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(R.string.route_by, providerName(route.provider)), style = MaterialTheme.typography.bodyMedium)
            Text(streetsText(state.streets), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (watch.status != WatchLink.Status.CONNECTED) {
        Text(stringResource(R.string.send_later), style = MaterialTheme.typography.bodyMedium)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onSend) { Text(stringResource(R.string.send_to_watch)) }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
private fun Navigating(state: NavState, onReroute: () -> Unit, onStop: () -> Unit) {
    Text(stringResource(R.string.on_watch_title), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(R.string.on_watch_text), style = MaterialTheme.typography.bodyLarge)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.navigating_to, state.place?.name.orEmpty()), style = MaterialTheme.typography.titleMedium)
            state.route?.let { route ->
                val left = Units.distance(route.distanceMetres)
                Text(
                    if (state.reroutes > 0) {
                        pluralStringResource(R.plurals.rerouted, state.reroutes, state.reroutes, left)
                    } else {
                        stringResource(R.string.route_length, left)
                    },
                )
                Text(stringResource(R.string.route_by, providerName(route.provider)), style = MaterialTheme.typography.bodyMedium)
            }
            Text(streetsText(state.streets), style = MaterialTheme.typography.bodyMedium)
        }
    }
    state.problem?.let { Problem(problemText(it)) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onReroute) { Text(stringResource(R.string.action_reroute_now)) }
        Button(onClick = onStop) { Text(stringResource(R.string.stop_navigation)) }
    }
}

@Composable
private fun Arrived(state: NavState, onDone: () -> Unit) {
    Text(stringResource(R.string.arrived, state.place?.name.orEmpty()), style = MaterialTheme.typography.headlineSmall)
    Button(onClick = onDone) { Text(stringResource(R.string.done)) }
}

@Composable
private fun Busy(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge)
    LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
private fun Problem(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Notice(text: String, action: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(12.dp)) {
            Text(text, color = MaterialTheme.colorScheme.onErrorContainer)
            action()
        }
    }
}

@Composable
private fun providerName(provider: Provider) = when (provider) {
    Provider.MAPBOX -> stringResource(R.string.provider_mapbox)
    Provider.OPENROUTESERVICE -> stringResource(R.string.provider_ors)
}

@Composable
private fun streetsText(status: StreetsStatus) = when (status) {
    StreetsStatus.NONE, StreetsStatus.LOADING -> stringResource(R.string.streets_loading)
    StreetsStatus.READY -> stringResource(R.string.streets_ready)
    StreetsStatus.FAILED -> stringResource(R.string.streets_failed)
}

@Composable
private fun searchProblemText(problem: SearchProblem) = when (problem) {
    SearchProblem.NOT_FOUND -> stringResource(R.string.problem_not_found)
    SearchProblem.NO_LOCATION -> stringResource(R.string.problem_no_location)
    SearchProblem.NO_GEOCODER -> stringResource(R.string.problem_no_geocoder)
    SearchProblem.LINK_FAILED -> stringResource(R.string.problem_link_failed)
}

@Composable
private fun problemText(problem: Problem) = when (problem) {
    Problem.NO_KEYS -> stringResource(R.string.keys_missing)
    Problem.NO_NETWORK -> stringResource(R.string.problem_no_network)
    Problem.NO_ROUTE -> stringResource(R.string.problem_no_route)
    Problem.KEY_REJECTED -> stringResource(R.string.problem_key_rejected)
    Problem.LIMIT_REACHED -> stringResource(R.string.problem_limit)
    Problem.SERVICE_DOWN -> stringResource(R.string.problem_service_down)
    Problem.TOO_FAR -> stringResource(R.string.problem_too_far)
    Problem.REROUTE_FAILED -> stringResource(R.string.problem_reroute_failed)
}
