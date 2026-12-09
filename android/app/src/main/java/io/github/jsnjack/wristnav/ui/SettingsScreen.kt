package io.github.jsnjack.wristnav.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.jsnjack.wristnav.R
import io.github.jsnjack.wristnav.SettingsValues
import io.github.jsnjack.wristnav.WatchLink
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.watch.WatchColours

/** The watch's guidance settings, the order of the routing services, and the free services the app uses. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    values: SettingsValues,
    version: String,
    /** The watch app as its last hello described it; null before one arrived. */
    watchApp: WatchLink.WatchApp? = null,
    onChange: ((SettingsValues) -> SettingsValues) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section(stringResource(R.string.section_watch)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.auto_reroute), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.auto_reroute_help),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.padding(start = 12.dp))
                    Switch(checked = values.autoReroute, onCheckedChange = { on -> onChange { it.copy(autoReroute = on) } })
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.gps_only), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.gps_only_help),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.padding(start = 12.dp))
                    Switch(checked = values.gpsOnly, onCheckedChange = { on -> onChange { it.copy(gpsOnly = on) } })
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Segments(
                    stringResource(R.string.watch_colours),
                    listOf(R.string.colours_auto, R.string.colours_dark, R.string.colours_light).map { stringResource(it) },
                    WatchColours.entries.indexOf(values.watchColours),
                ) { i -> onChange { it.copy(watchColours = WatchColours.entries[i]) } }
                Choice(stringResource(R.string.off_route_distance), listOf(20, 30, 50), values.offRouteMetres, "m") { v ->
                    onChange { it.copy(offRouteMetres = v) }
                }
                Text(
                    stringResource(R.string.settings_apply),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Section(stringResource(R.string.section_walk)) {
                Choice(stringResource(R.string.off_route_time), listOf(5, 10, 20), values.offRouteSeconds, "s") { v ->
                    onChange { it.copy(offRouteSeconds = v) }
                }
                Choice(stringResource(R.string.turn_alert), listOf(30, 50, 100), values.alertMetres, "m") { v ->
                    onChange { it.copy(alertMetres = v) }
                }
                Choice(stringResource(R.string.street_radius), listOf(100, 150, 250), values.streetRadius, "m") { v ->
                    onChange { it.copy(streetRadius = v) }
                }
            }
            Section(stringResource(R.string.section_ride)) {
                Text(
                    stringResource(R.string.ride_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Choice(stringResource(R.string.off_route_time), listOf(3, 5, 10), values.rideOffRouteSeconds, "s") { v ->
                    onChange { it.copy(rideOffRouteSeconds = v) }
                }
                Choice(stringResource(R.string.turn_alert), listOf(80, 120, 200), values.rideAlertMetres, "m") { v ->
                    onChange { it.copy(rideAlertMetres = v) }
                }
                Choice(stringResource(R.string.street_radius), listOf(100, 150, 250), values.rideStreetRadius, "m") { v ->
                    onChange { it.copy(rideStreetRadius = v) }
                }
            }
            Section(stringResource(R.string.section_routes)) {
                Text(
                    stringResource(R.string.routes_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                values.routeOrder.forEachIndexed { i, provider ->
                    RouteServer(
                        position = i + 1,
                        provider = provider,
                        canMoveUp = i > 0,
                        canMoveDown = i < values.routeOrder.size - 1,
                    ) { by -> onChange { it.copy(routeOrder = Provider.move(it.routeOrder, provider, by)) } }
                }
            }
            Section(stringResource(R.string.section_services)) {
                Service(stringResource(R.string.service_routes), stringResource(R.string.service_routes_text))
                Service(stringResource(R.string.service_search), stringResource(R.string.service_search_text))
                Service(stringResource(R.string.service_map), stringResource(R.string.service_map_text))
                Service(stringResource(R.string.service_streets), stringResource(R.string.service_streets_text))
                Text(
                    stringResource(R.string.services_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                stringResource(R.string.version, version),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            // The watch app updates only by a USB copy, so it can lag behind (docs/protocol.md).
            Text(
                when {
                    watchApp == null -> stringResource(R.string.watch_version_unknown)
                    watchApp.version == null -> stringResource(R.string.watch_version_old)
                    else -> stringResource(R.string.watch_version, watchApp.version)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (watchApp != null && watchApp.version != version) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { content() }
        }
    }
}

@Composable
private fun Choice(title: String, options: List<Int>, selected: Int, unit: String, onSelect: (Int) -> Unit) {
    Segments(title, options.map { "$it $unit" }, options.indexOf(selected)) { i -> onSelect(options[i]) }
}

/** A titled row of buttons, one of which is chosen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Segments(title: String, labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, label ->
                SegmentedButton(
                    selected = i == selected,
                    onClick = { onSelect(i) },
                    shape = SegmentedButtonDefaults.itemShape(i, labels.size),
                ) { Text(label) }
            }
        }
    }
}

/** One routing service, with buttons that move it up or down the order. */
@Composable
private fun RouteServer(position: Int, provider: Provider, canMoveUp: Boolean, canMoveDown: Boolean, onMove: (Int) -> Unit) {
    val (name, about) = when (provider) {
        Provider.BROUTER -> R.string.route_brouter to R.string.route_brouter_text
        Provider.VALHALLA -> R.string.route_valhalla to R.string.route_valhalla_text
        Provider.OSRM -> R.string.route_osrm to R.string.route_osrm_text
    }
    val title = stringResource(name)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$position",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(28.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(stringResource(about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { onMove(-1) }, enabled = canMoveUp) {
            Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.move_up, title))
        }
        IconButton(onClick = { onMove(1) }, enabled = canMoveDown) {
            Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.move_down, title))
        }
    }
}

@Composable
private fun Service(title: String, text: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
