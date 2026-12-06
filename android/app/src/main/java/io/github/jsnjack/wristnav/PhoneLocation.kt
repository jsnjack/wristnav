package io.github.jsnjack.wristnav

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import io.github.jsnjack.wristnav.geo.LatLon
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** The phone's position, for the start of a walk. Navigation itself uses the watch's GPS. */
class PhoneLocation(private val context: Context) {
    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** A fresh fix, or null without permission, with location off, or after 20 s without one. */
    @SuppressLint("MissingPermission")
    suspend fun current(): LatLon? {
        if (!hasPermission()) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = PROVIDERS.firstOrNull { manager.isProviderEnabled(it) } ?: return null
        manager.getLastKnownLocation(provider)?.takeIf(::isFresh)?.let { return it.toLatLon() }
        val fix = withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                manager.getCurrentLocation(provider, signal, context.mainExecutor) { location ->
                    if (continuation.isActive) continuation.resume(location)
                }
            }
        }
        return (fix ?: manager.getLastKnownLocation(provider))?.toLatLon()
    }

    /** The newest position any provider kept, however old; null without permission. */
    @SuppressLint("MissingPermission")
    fun lastKnown(): LatLon? {
        if (!hasPermission()) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        return PROVIDERS.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }?.toLatLon()
    }

    private fun isFresh(location: Location): Boolean =
        SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos < MAX_AGE_NANOS &&
            location.accuracy <= MAX_ACCURACY_METRES

    private fun Location.toLatLon() = LatLon(latitude, longitude)

    private companion object {
        val PROVIDERS = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        const val TIMEOUT_MS = 20_000L
        const val MAX_AGE_NANOS = 60_000_000_000L
        const val MAX_ACCURACY_METRES = 50f
    }
}
