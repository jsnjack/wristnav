package io.github.jsnjack.wristnav

import android.content.Context
import androidx.core.content.edit
import io.github.jsnjack.wristnav.nav.SessionConfig
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.UploadedProfile
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.transit.TransitPreference
import io.github.jsnjack.wristnav.watch.WatchColours
import io.github.jsnjack.wristnav.watch.WatchConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class SettingsValues(
    val autoReroute: Boolean = true,
    val offRouteMetres: Int = 30,
    val offRouteSeconds: Int = 10,
    val alertMetres: Int = 50,
    /**
     * A bike at 25 km/h covers 7 m a second, five times a walker's pace, so a
     * ride alerts earlier (17 s before the turn) and notices a wrong way sooner.
     */
    val rideAlertMetres: Int = 120,
    val rideOffRouteSeconds: Int = 5,
    val streetRadius: Int = 150,
    /**
     * A ride covers more ground for the same 32 KB of streets, and a rider
     * needs the streets at the route more than those a block away.
     */
    val rideStreetRadius: Int = 100,
    /** The routing services, in the order they are tried. */
    val routeOrder: List<Provider> = Provider.DEFAULT_ORDER,
    /** Walk or cycle, chosen on the main screen, for the next route. */
    val travelMode: TravelMode = TravelMode.WALK,
    val watchColours: WatchColours = WatchColours.AUTO,
    /** Public transport: what to ride, which trips first, and step-free trips; the time is chosen per search. */
    val transitKinds: Set<TransitKind> = TransitOptions.CHOOSABLE,
    val transitPreference: TransitPreference = TransitPreference.BEST,
    val wheelchair: Boolean = false,
    /** Stops and floors the watch feels move its pages: on trial until enough rides show they are right. */
    val feelTrial: Boolean = false,
) {
    /** The settings for a walk or ride in [mode], timed at [speed] in metres per second (history.Estimate). */
    fun session(mode: TravelMode, speed: Double = mode.speed): SessionConfig {
        val ride = mode == TravelMode.CYCLE
        val watch = WatchConfig(
            offRouteMetres = offRouteMetres,
            offRouteSeconds = if (ride) rideOffRouteSeconds else offRouteSeconds,
            alertMetres = if (ride) rideAlertMetres else alertMetres,
            autoReroute = autoReroute,
            mode = mode,
            colours = watchColours,
            speed = speed,
            feel = feelTrial,
        )
        return SessionConfig(watch, if (ride) rideStreetRadius else streetRadius)
    }
}

/** The settings and the id counter, in app-private preferences. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutableValues = MutableStateFlow(read())

    val values: StateFlow<SettingsValues> = mutableValues

    init {
        // Drop obsolete routing and satellite preferences on upgrade.
        if (OLD_KEYS.any(prefs::contains)) prefs.edit { OLD_KEYS.forEach(::remove) }
    }

    fun update(change: (SettingsValues) -> SettingsValues) {
        val next = change(mutableValues.value)
        prefs.edit {
            putBoolean(AUTO_REROUTE, next.autoReroute)
            putInt(OFF_ROUTE_METRES, next.offRouteMetres)
            putInt(OFF_ROUTE_SECONDS, next.offRouteSeconds)
            putInt(ALERT_METRES, next.alertMetres)
            putInt(RIDE_ALERT_METRES, next.rideAlertMetres)
            putInt(RIDE_OFF_ROUTE_SECONDS, next.rideOffRouteSeconds)
            putString(TRAVEL_MODE, next.travelMode.name)
            putInt(STREET_RADIUS, next.streetRadius)
            putInt(RIDE_STREET_RADIUS, next.rideStreetRadius)
            putString(ROUTE_ORDER, Provider.formatOrder(next.routeOrder))
            putString(WATCH_COLOURS, next.watchColours.name)
            putStringSet(TRANSIT_KINDS, next.transitKinds.map { it.name }.toSet())
            putString(TRANSIT_PREFERENCE, next.transitPreference.name)
            putBoolean(WHEELCHAIR, next.wheelchair)
            putBoolean(FEEL_TRIAL, next.feelTrial)
        }
        mutableValues.value = next
    }

    /** The ride profile on brouter.de. Older apps kept only its id, which counts as another version. */
    var brouterProfile: UploadedProfile?
        get() = prefs.getString(BROUTER_PROFILE, null)?.let { UploadedProfile(it, prefs.getString(BROUTER_PROFILE_VERSION, null).orEmpty()) }
        set(value) = prefs.edit {
            putString(BROUTER_PROFILE, value?.id)
            putString(BROUTER_PROFILE_VERSION, value?.version)
        }

    /**
     * After a reinstall or a restore from backup, which leaves the settings
     * behind, ids continue after [id], the highest route id History holds,
     * so a new walk never takes a restored walk's id.
     */
    fun continueIdsAfter(id: Int) {
        if (prefs.contains(NEXT_ID) || id < 1 || id >= MAX_ID) return
        prefs.edit { putInt(NEXT_ID, id + 1) }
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
        rideAlertMetres = prefs.getInt(RIDE_ALERT_METRES, 120),
        rideOffRouteSeconds = prefs.getInt(RIDE_OFF_ROUTE_SECONDS, 5),
        travelMode = TravelMode.parse(prefs.getString(TRAVEL_MODE, null)),
        streetRadius = prefs.getInt(STREET_RADIUS, 150),
        rideStreetRadius = prefs.getInt(RIDE_STREET_RADIUS, 100),
        routeOrder = Provider.parseOrder(prefs.getString(ROUTE_ORDER, null)),
        watchColours = WatchColours.parse(prefs.getString(WATCH_COLOURS, null)),
        transitKinds = prefs.getStringSet(TRANSIT_KINDS, null)
            ?.mapNotNull { name -> TransitKind.entries.firstOrNull { it.name == name } }?.toSet()
            ?.takeIf { it.isNotEmpty() } ?: TransitOptions.CHOOSABLE,
        transitPreference = TransitPreference.entries.firstOrNull { it.name == prefs.getString(TRANSIT_PREFERENCE, null) }
            ?: TransitPreference.BEST,
        wheelchair = prefs.getBoolean(WHEELCHAIR, false),
        feelTrial = prefs.getBoolean(FEEL_TRIAL, false),
    )

    private companion object {
        const val AUTO_REROUTE = "auto_reroute"
        const val OFF_ROUTE_METRES = "off_route_metres"
        const val OFF_ROUTE_SECONDS = "off_route_seconds"
        const val ALERT_METRES = "alert_metres"
        const val RIDE_ALERT_METRES = "ride_alert_metres"
        const val RIDE_OFF_ROUTE_SECONDS = "ride_off_route_seconds"
        const val TRAVEL_MODE = "travel_mode"
        const val STREET_RADIUS = "street_radius"
        const val RIDE_STREET_RADIUS = "ride_street_radius"
        const val ROUTE_ORDER = "route_order"
        const val WATCH_COLOURS = "watch_colours"
        const val TRANSIT_KINDS = "transit_kinds"
        const val TRANSIT_PREFERENCE = "transit_preference"
        const val WHEELCHAIR = "wheelchair"
        const val FEEL_TRIAL = "feel_trial"
        const val NEXT_ID = "next_id"
        const val BROUTER_PROFILE = "brouter_profile"
        const val BROUTER_PROFILE_VERSION = "brouter_profile_version"
        const val MAX_ID = 1_000_000_000
        val OLD_KEYS = listOf("mapbox_token", "ors_key", "mapbox_month", "mapbox_requests", "gps_only")
    }
}
