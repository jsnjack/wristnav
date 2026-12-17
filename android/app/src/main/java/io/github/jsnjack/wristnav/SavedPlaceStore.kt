package io.github.jsnjack.wristnav

import android.content.Context
import androidx.core.content.edit
import io.github.jsnjack.wristnav.search.SavedPlaces
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Favourites, recent destinations and saved routes, as JSON in app-private preferences.
 * They hold positions, so they stay on the phone: never in a log, never sent.
 */
class SavedPlaceStore(context: Context) {
    private val prefs = context.getSharedPreferences("places", Context.MODE_PRIVATE)
    private val mutableSaved = MutableStateFlow(SavedPlaces.fromJson(prefs.getString(KEY, null)))

    val saved: StateFlow<SavedPlaces> = mutableSaved

    fun update(change: (SavedPlaces) -> SavedPlaces) {
        val next = change(mutableSaved.value)
        if (next == mutableSaved.value) return
        prefs.edit { putString(KEY, next.toJson()) }
        mutableSaved.value = next
    }

    private companion object {
        const val KEY = "saved"
    }
}
