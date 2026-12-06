package io.github.jsnjack.wristnav

import android.content.Context
import androidx.core.content.edit
import io.github.jsnjack.wristnav.nav.SessionConfig
import io.github.jsnjack.wristnav.watch.WatchConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.YearMonth

data class SettingsValues(
    val mapboxToken: String = "",
    val orsKey: String = "",
    val autoReroute: Boolean = true,
    val offRouteMetres: Int = 30,
    val offRouteSeconds: Int = 10,
    val alertMetres: Int = 50,
    val streetRadius: Int = 150,
) {
    val hasRouting: Boolean get() = mapboxToken.isNotBlank() || orsKey.isNotBlank()

    fun session() = SessionConfig(WatchConfig(offRouteMetres, offRouteSeconds, alertMetres, autoReroute), streetRadius)
}

/**
 * The settings, the Mapbox request count and the id counter, in app-private
 * preferences. Backup is off in the manifest, so the keys stay on the phone.
 */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutableValues = MutableStateFlow(read())
    private val mutableMapboxRequests = MutableStateFlow(readMapboxRequests())

    val values: StateFlow<SettingsValues> = mutableValues

    /** Mapbox Directions requests this calendar month; 100,000 are free. */
    val mapboxRequests: StateFlow<Int> = mutableMapboxRequests

    fun update(change: (SettingsValues) -> SettingsValues) {
        val next = change(mutableValues.value)
        prefs.edit {
            putString(MAPBOX_TOKEN, next.mapboxToken.trim())
            putString(ORS_KEY, next.orsKey.trim())
            putBoolean(AUTO_REROUTE, next.autoReroute)
            putInt(OFF_ROUTE_METRES, next.offRouteMetres)
            putInt(OFF_ROUTE_SECONDS, next.offRouteSeconds)
            putInt(ALERT_METRES, next.alertMetres)
            putInt(STREET_RADIUS, next.streetRadius)
        }
        mutableValues.value = next
    }

    fun countMapboxRequest() {
        val count = readMapboxRequests() + 1
        prefs.edit {
            putString(REQUEST_MONTH, YearMonth.now().toString())
            putInt(REQUEST_COUNT, count)
        }
        mutableMapboxRequests.value = count
    }

    /** A new id for a route or street set; unique across walks, so the watch never mixes them up. */
    fun nextId(): Int {
        val id = prefs.getInt(NEXT_ID, 1)
        prefs.edit { putInt(NEXT_ID, if (id >= MAX_ID) 1 else id + 1) }
        return id
    }

    private fun read() = SettingsValues(
        mapboxToken = prefs.getString(MAPBOX_TOKEN, "").orEmpty(),
        orsKey = prefs.getString(ORS_KEY, "").orEmpty(),
        autoReroute = prefs.getBoolean(AUTO_REROUTE, true),
        offRouteMetres = prefs.getInt(OFF_ROUTE_METRES, 30),
        offRouteSeconds = prefs.getInt(OFF_ROUTE_SECONDS, 10),
        alertMetres = prefs.getInt(ALERT_METRES, 50),
        streetRadius = prefs.getInt(STREET_RADIUS, 150),
    )

    private fun readMapboxRequests(): Int =
        if (prefs.getString(REQUEST_MONTH, null) == YearMonth.now().toString()) prefs.getInt(REQUEST_COUNT, 0) else 0

    private companion object {
        const val MAPBOX_TOKEN = "mapbox_token"
        const val ORS_KEY = "ors_key"
        const val AUTO_REROUTE = "auto_reroute"
        const val OFF_ROUTE_METRES = "off_route_metres"
        const val OFF_ROUTE_SECONDS = "off_route_seconds"
        const val ALERT_METRES = "alert_metres"
        const val STREET_RADIUS = "street_radius"
        const val REQUEST_MONTH = "mapbox_month"
        const val REQUEST_COUNT = "mapbox_requests"
        const val NEXT_ID = "next_id"
        const val MAX_ID = 1_000_000_000
    }
}
