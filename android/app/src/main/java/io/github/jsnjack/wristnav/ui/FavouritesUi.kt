package io.github.jsnjack.wristnav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jsnjack.wristnav.R
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.search.Favourite
import io.github.jsnjack.wristnav.search.FavouriteKind
import io.github.jsnjack.wristnav.search.SavedPlaces

/** Home's and Work's words in the phone's language, or the name the walker gave. */
@Composable
fun favouriteLabel(favourite: Favourite): String = when (favourite.kind) {
    FavouriteKind.HOME -> stringResource(R.string.fav_home)
    FavouriteKind.WORK -> stringResource(R.string.fav_work)
    FavouriteKind.OTHER -> favourite.name
}

fun favouriteIcon(kind: FavouriteKind): ImageVector = when (kind) {
    FavouriteKind.HOME -> Icons.Default.Home
    FavouriteKind.WORK -> AppIcons.Work
    FavouriteKind.OTHER -> Icons.Default.Star
}

/**
 * The start card's favourites in one row that scrolls sideways: the saved
 * ones (Home, Work, then the places the walker named), then "Add home" and
 * "Add work" while those are not saved. A tap goes there ([onGo]) or, to
 * add one, searches for it ([onSet]); a long press offers Change and Remove.
 */
@Composable
fun FavouriteChips(saved: SavedPlaces, onGo: (Place) -> Unit, onSet: (FavouriteKind) -> Unit, onRemove: (Favourite) -> Unit) {
    // Saved places first, Home and Work before the rest, so the ones in use are in sight; then what is still to add.
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        saved.favourites.forEach { SavedChip(it, onGo, onSet, onRemove) }
        for (kind in listOf(FavouriteKind.HOME, FavouriteKind.WORK)) {
            if (saved.favourites.none { it.kind == kind }) {
                val label = stringResource(if (kind == FavouriteKind.HOME) R.string.fav_add_home else R.string.fav_add_work)
                FavouriteChip(favouriteIcon(kind), label, saved = false, onClick = { onSet(kind) })
            }
        }
    }
}

@Composable
private fun SavedChip(favourite: Favourite, onGo: (Place) -> Unit, onSet: (FavouriteKind) -> Unit, onRemove: (Favourite) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        FavouriteChip(
            favouriteIcon(favourite.kind),
            favouriteLabel(favourite),
            saved = true,
            onClick = { onGo(favourite.place) },
            onLongClick = { menu = true },
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (favourite.kind != FavouriteKind.OTHER) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.fav_change)) },
                    onClick = {
                        menu = false
                        onSet(favourite.kind)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.fav_remove)) },
                onClick = {
                    menu = false
                    onRemove(favourite)
                },
            )
        }
    }
}

/** A chip: filled for a saved place, outlined for one still to add. */
@Composable
private fun FavouriteChip(icon: ImageVector, label: String, saved: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val surface = if (saved) Modifier.background(colors.secondaryContainer) else Modifier.border(1.dp, colors.outlineVariant, shape)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(shape).then(surface)
            .combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Icon(icon, null, tint = if (saved) colors.onSecondaryContainer else colors.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (saved) colors.onSecondaryContainer else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The star on a place's card: empty to save the place as a favourite,
 * filled once it is one, where it opens the same dialog with Remove.
 */
@Composable
fun FavouriteStar(place: Place, saved: SavedPlaces, onSave: (Favourite) -> Unit, onRemove: (Favourite) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val existing = saved.favouriteAt(place)
    IconButton(onClick = { open = true }) {
        if (existing != null) {
            Icon(Icons.Default.Star, stringResource(R.string.fav_saved), tint = MaterialTheme.colorScheme.primary)
        } else {
            Icon(AppIcons.StarOutline, stringResource(R.string.fav_save))
        }
    }
    if (open) {
        SaveDialog(
            place,
            existing,
            saved,
            onDismiss = { open = false },
            onSave = {
                onSave(it)
                open = false
            },
            onRemove = {
                onRemove(it)
                open = false
            },
        )
    }
}

/**
 * Home, Work, or a name the walker types, which starts as the place's own.
 * The first free one of Home and Work is chosen to begin with, and saving
 * over one names the place it replaces.
 */
@Composable
private fun SaveDialog(
    place: Place,
    existing: Favourite?,
    saved: SavedPlaces,
    onDismiss: () -> Unit,
    onSave: (Favourite) -> Unit,
    onRemove: (Favourite) -> Unit,
) {
    val first = existing?.kind ?: when {
        saved.home == null -> FavouriteKind.HOME
        saved.work == null -> FavouriteKind.WORK
        else -> FavouriteKind.OTHER
    }
    var kind by remember { mutableStateOf(first) }
    var name by remember { mutableStateOf(existing?.takeIf { it.kind == FavouriteKind.OTHER }?.name ?: place.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fav_save_title)) },
        text = {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (option in FavouriteKind.entries) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .selectable(option == kind, role = Role.RadioButton) { kind = option }
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(selected = option == kind, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        if (option == FavouriteKind.OTHER) {
                            OutlinedTextField(
                                value = name,
                                onValueChange = {
                                    name = it
                                    kind = FavouriteKind.OTHER
                                },
                                label = { Text(stringResource(R.string.fav_other)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(if (option == FavouriteKind.HOME) R.string.fav_home else R.string.fav_work))
                                val current = saved.favourites.firstOrNull { it.kind == option }
                                if (current != null && !SavedPlaces.samePlace(current.place, place)) {
                                    Text(
                                        stringResource(R.string.fav_replaces, current.place.name),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = kind != FavouriteKind.OTHER || name.isNotBlank(),
                onClick = { onSave(Favourite(kind, place, if (kind == FavouriteKind.OTHER) name.trim() else place.name)) },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            if (existing != null) {
                TextButton(onClick = { onRemove(existing) }) { Text(stringResource(R.string.fav_remove)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
