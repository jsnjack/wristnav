package io.github.jsnjack.wristnav

import android.content.Context
import androidx.core.content.edit
import io.github.jsnjack.wristnav.nav.SessionConfig
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.watch.WatchConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class SettingsValues(
    val autoReroute: Boolean = true,
    val offRouteMetres: Int = 30,
    val offRouteSeconds: Int = 10,
    val alertMetres: Int = 50,
    val streetRadius: Int = 150,
    /** The routing services, in the order they are tried. */
    val routeOrder: List<Provider> = Provider.DEFAULT_ORDER,
) {
    fun session() = SessionConfig(WatchConfig(offRouteMetres, offRouteSeconds, alertMetres, autoReroute), streetRadius)
}

/** The settings and the id counter, in app-private preferences. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutableValues = MutableStateFlow(read())

    val values: StateFlow<SettingsValues> = mutableValues

    init {
        // Versions before 0.2 kept routing keys here; routing needs none now.
        if (OLD_KEYS.any(prefs::contains)) prefs.edit { OLD_KEYS.forEach(::remove) }
    }

    fun update(change: (SettingsValues) -> SettingsValues) {
        val next = change(mutableValues.value)
        prefs.edit {
            putBoolean(AUTO_REROUTE, next.autoReroute)
            putInt(OFF_ROUTE_METRES, next.offRouteMetres)
            putInt(OFF_ROUTE_SECONDS, next.offRouteSeconds)
            putInt(ALERT_METRES, next.alertMetres)
            putInt(STREET_RADIUS, next.streetRadius)
            putString(ROUTE_ORDER, Provider.formatOrder(next.routeOrder))
        }
        mutableValues.value = next
    }

    /** A new id for a route or street set; unique across walks, so the watch never mixes them up. */
    fun nextId(): Int {
        val id = prefs.getInt(NEXT_ID, 1)
        prefs.edit { putInt(NEXT_ID, if (id >= MAX_ID) 1 else id + 1) }
        return id
    }

    private fun read() = SettingsValues(
        autoReroute = prefs.getBoolean(AUTO_REROUTE, true),
        offRouteMetres = prefs.getInt(OFF_ROUTE_METRES, 30),
        offRouteSeconds = prefs.getInt(OFF_ROUTE_SECONDS, 10),
        alertMetres = prefs.getInt(ALERT_METRES, 50),
        streetRadius = prefs.getInt(STREET_RADIUS, 150),
        routeOrder = Provider.parseOrder(prefs.getString(ROUTE_ORDER, null)),
    )

    private companion object {
        const val AUTO_REROUTE = "auto_reroute"
        const val OFF_ROUTE_METRES = "off_route_metres"
        const val OFF_ROUTE_SECONDS = "off_route_seconds"
        const val ALERT_METRES = "alert_metres"
        const val STREET_RADIUS = "street_radius"
        const val ROUTE_ORDER = "route_order"
        const val NEXT_ID = "next_id"
        const val MAX_ID = 1_000_000_000
        val OLD_KEYS = listOf("mapbox_token", "ors_key", "mapbox_month", "mapbox_requests")
    }
}
