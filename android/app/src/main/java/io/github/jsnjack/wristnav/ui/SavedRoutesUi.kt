package io.github.jsnjack.wristnav.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jsnjack.wristnav.R
import io.github.jsnjack.wristnav.search.SavedRoute

/** What the saved routes' controls do; the defaults do nothing, for previews and tests. */
interface SavedRoutesActions {
    fun back() {}

    /** Plans the route again, on the map. */
    fun open(route: SavedRoute) {}

    fun rename(route: SavedRoute, name: String) {}

    fun remove(route: SavedRoute) {}
}

/** The saved routes, newest first: a tap plans one again; its ⋮ holds Rename and Remove. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedRoutesScreen(routes: List<SavedRoute>, actions: SavedRoutesActions) {
    var renaming by remember { mutableStateOf<SavedRoute?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.routes_saved)) },
                navigationIcon = {
                    IconButton(onClick = actions::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        if (routes.isEmpty()) {
            Text(
                stringResource(R.string.routes_none),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(padding).padding(20.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(routes) { route -> RouteRow(route, actions) { renaming = route } }
        }
    }
    renaming?.let { route ->
        RenameDialog(route.name, { renaming = null }) { name ->
            renaming = null
            actions.rename(route, name)
        }
    }
}

@Composable
private fun RouteRow(route: SavedRoute, actions: SavedRoutesActions, onRename: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var menu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { actions.open(route) }.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Icon(modeIcon(route.mode), stringResource(modeName(route.mode)), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(route.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val from = route.from?.name ?: stringResource(R.string.my_location)
            Text(
                // A route with a name of its own says where it goes too.
                if (route.name == route.to.name) stringResource(R.string.route_from, from) else stringResource(R.string.route_ends, from, route.to.name),
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more_options), tint = muted) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.history_rename)) },
                    onClick = {
                        menu = false
                        onRename()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.fav_remove)) },
                    onClick = {
                        menu = false
                        actions.remove(route)
                    },
                )
            }
        }
    }
}
