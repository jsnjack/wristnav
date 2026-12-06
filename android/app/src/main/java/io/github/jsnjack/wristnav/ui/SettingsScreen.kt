package io.github.jsnjack.wristnav.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jsnjack.wristnav.R
import io.github.jsnjack.wristnav.Settings
import java.text.NumberFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(settings: Settings, onBack: () -> Unit) {
    val values by settings.values.collectAsStateWithLifecycle()
    val requests by settings.mapboxRequests.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { TextButton(onClick = onBack) { Text(stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.section_routing), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = values.mapboxToken,
                onValueChange = { token -> settings.update { it.copy(mapboxToken = token) } },
                label = { Text(stringResource(R.string.mapbox_token)) },
                supportingText = { Text(stringResource(R.string.mapbox_token_help)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.mapbox_requests, NumberFormat.getIntegerInstance().format(requests)),
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = values.orsKey,
                onValueChange = { key -> settings.update { it.copy(orsKey = key) } },
                label = { Text(stringResource(R.string.ors_key)) },
                supportingText = { Text(stringResource(R.string.ors_key_help)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            HorizontalDivider()
            Text(stringResource(R.string.section_watch), style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.auto_reroute), Modifier.weight(1f))
                Switch(checked = values.autoReroute, onCheckedChange = { on -> settings.update { it.copy(autoReroute = on) } })
            }
            Choice(stringResource(R.string.off_route_distance), listOf(20, 30, 50), values.offRouteMetres, "m") { v ->
                settings.update { it.copy(offRouteMetres = v) }
            }
            Choice(stringResource(R.string.off_route_time), listOf(5, 10, 20), values.offRouteSeconds, "s") { v ->
                settings.update { it.copy(offRouteSeconds = v) }
            }
            Choice(stringResource(R.string.turn_alert), listOf(30, 50, 100), values.alertMetres, "m") { v ->
                settings.update { it.copy(alertMetres = v) }
            }
            Choice(stringResource(R.string.street_radius), listOf(100, 150, 250), values.streetRadius, "m") { v ->
                settings.update { it.copy(streetRadius = v) }
            }
            Text(stringResource(R.string.settings_apply), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Choice(title: String, options: List<Int>, selected: Int, unit: String, onSelect: (Int) -> Unit) {
    Column {
        Text(title)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in options) {
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text("$option $unit") })
            }
        }
    }
}
