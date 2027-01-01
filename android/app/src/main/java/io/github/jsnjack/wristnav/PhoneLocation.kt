package io.github.jsnjack.wristnav

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import android.os.SystemClock
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.watch.PhoneFix
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** The phone's position, for the start of a walk, and for the watch only while its own GPS has no fix. */
class PhoneLocation(private val context: Context) {
    /** Whether any provider used for backup is enabled. Never asks for a position. */
    fun providerEnabled(): Boolean {
        val manager = context.getSystemService(LocationManager::class.java) ?: return false
        return PROVIDERS.any { manager.isProviderEnabled(it) }
    }

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** A fresh fix, or null without permission, with location off, or after 20 s without one. */
    @SuppressLint("MissingPermission")
    suspend fun current(): LatLon? {
        if (!hasPermission()) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = PROVIDERS.firstOrNull { manager.isProviderEnabled(it) } ?: return null
        manager.getLastKnownLocation(provider)?.takeIf(::isFresh)?.let {
            AppLog.i("position: kept one, ${quality(it)}")
            return it.toLatLon()
        }
        val began = SystemClock.elapsedRealtime()
        val fix = withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                manager.getCurrentLocation(provider, signal, context.mainExecutor) { location ->
                    if (continuation.isActive) continuation.resume(location)
                }
            }
        }
        val found = fix ?: manager.getLastKnownLocation(provider)
        val how = if (fix != null) "new" else if (found != null) "only an old one" else "none"
        AppLog.i("position: $how after ${SystemClock.elapsedRealtime() - began} ms${found?.let { ", ${quality(it)}" }.orEmpty()}")
        return found?.toLatLon()
    }

    /** The newest position any provider kept, however old; null without permission. */
    @SuppressLint("MissingPermission")
    fun lastKnown(): LatLon? {
        if (!hasPermission()) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        return PROVIDERS.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }?.toLatLon()
    }

    /** Whether the exact position may be used: the approximate one is up to 3 km off, no help to the watch. */
    fun hasExactPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** "Allow all the time": the position may be used with the app not on the screen. */
    fun hasBackgroundPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Positions about once a second while collected, leaving out rough ones; for a watch without GPS (nav.PhoneGps). */
    @SuppressLint("MissingPermission")
    fun fixes(): Flow<PhoneFix> = callbackFlow {
        val manager = context.getSystemService(LocationManager::class.java)
        val provider = PROVIDERS.firstOrNull { manager != null && manager.isProviderEnabled(it) }
        val listener = LocationListener { location ->
            AppLog.i("phone gps: fix, ${quality(location)}")
            AppLog.position { "phone gps: ${location.latitude},${location.longitude}" }
            if (location.hasAccuracy() && location.accuracy <= MAX_ACCURACY_METRES) trySend(location.toFix())
        }
        if (manager != null && provider != null && hasExactPermission()) {
            val request = LocationRequest.Builder(FIX_INTERVAL_MS).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
            manager.requestLocationUpdates(provider, request, context.mainExecutor, listener)
        }
        awaitClose { manager?.removeUpdates(listener) }
    }

    private fun Location.toFix() = PhoneFix(
        position = toLatLon(),
        speed = if (hasSpeed()) speed.toDouble() else 0.0,
        course = if (hasBearing() && hasSpeed() && speed >= MIN_COURSE_SPEED) bearing.roundToInt() % 360 else null,
        at = Instant.now().minusNanos(SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos),
    )

    private fun isFresh(location: Location): Boolean =
        SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos < MAX_AGE_NANOS &&
            location.accuracy <= MAX_ACCURACY_METRES

    /** How good a position is, without the position. */
    private fun quality(location: Location): String {
        val age = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000_000
        val accuracy = if (location.hasAccuracy()) "${location.accuracy.roundToInt()} m" else "unknown"
        return "${location.provider}, accuracy $accuracy, $age s old" + if (location.hasSpeed()) ", %.1f m/s".format(Locale.ROOT, location.speed) else ""
    }

    private fun Location.toLatLon() = LatLon(latitude, longitude)

    private companion object {
        val PROVIDERS = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        const val TIMEOUT_MS = 20_000L
        const val MAX_AGE_NANOS = 60_000_000_000L
        const val MAX_ACCURACY_METRES = 50f
        const val FIX_INTERVAL_MS = 1_000L
        const val MIN_COURSE_SPEED = 0.8f
    }
}
