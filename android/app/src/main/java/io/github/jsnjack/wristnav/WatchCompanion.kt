package io.github.jsnjack.wristnav

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.util.Locale

/**
 * The watch as Android's companion device of this app (docs/navigation.md,
 * "The phone's GPS"). Android then starts [WatchCompanionService] whenever
 * the watch connects, and lets the app start its foreground service from the
 * background, so a ride started on the watch finds the phone app running.
 */
class WatchCompanion(private val context: Context) {
    /** A paired Bluetooth device. Its address is never logged. */
    data class Paired(val name: String, val address: String) {
        override fun toString() = "Paired"
    }

    private val manager: CompanionDeviceManager? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)) {
            context.getSystemService(CompanionDeviceManager::class.java)
        } else {
            null
        }

    /** The walker linked a watch, in Settings. */
    val linked: Boolean get() = manager?.myAssociations.orEmpty().isNotEmpty()

    fun canSeePaired(): Boolean =
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** The phone's paired devices; empty without the permission or with Bluetooth off. */
    @SuppressLint("MissingPermission")
    fun paired(): List<Paired> {
        if (!canSeePaired()) return emptyList()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        return adapter.bondedDevices.orEmpty().map { Paired(it.name ?: it.address, it.address) }.sortedBy { it.name }
    }

    /**
     * Links the watch at [address]. Android asks the walker, through the
     * dialog [onAsk] must show; [onDone] says whether the link stands.
     */
    fun link(address: String, onAsk: (IntentSender) -> Unit, onDone: (Boolean) -> Unit) {
        val manager = manager ?: return onDone(false)
        // One device by its address: Android then looks among the paired ones
        // too. A connected watch does not advertise, so a scan misses it.
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
            .setSingleDevice(true)
            .build()
        val callback = object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) = onAsk(intentSender)

            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                Log.i(WatchLink.TAG, "companion: linked")
                observe()
                onDone(true)
            }

            override fun onFailure(error: CharSequence?) {
                Log.w(WatchLink.TAG, "companion: not linked: $error")
                onDone(false)
            }
        }
        manager.associate(request, context.mainExecutor, callback)
    }

    /** Has Android start [WatchCompanionService] when the linked watch connects; asking again does no harm. */
    fun observe() {
        val manager = manager ?: return
        for (link in manager.myAssociations) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                    manager.startObservingDevicePresence(ObservingDevicePresenceRequest.Builder().setAssociationId(link.id).build())
                } else {
                    val address = link.deviceMacAddress?.toString()?.uppercase(Locale.ROOT) ?: continue
                    @Suppress("DEPRECATION")
                    manager.startObservingDevicePresence(address)
                }
            } catch (e: RuntimeException) {
                Log.w(WatchLink.TAG, "companion: cannot follow the watch: ${e.javaClass.simpleName}")
            }
        }
    }

    companion object {
        /**
         * The watch among the [paired] devices: the only one with the name
         * Garmin Connect gives it, or else the only one with a Forerunner's.
         * Null when the walker has to say which.
         */
        fun watchAmong(paired: List<Paired>, name: String?): Paired? =
            paired.filter { name != null && it.name.equals(name, ignoreCase = true) }.singleOrNull()
                ?: paired.filter { it.name.contains("Forerunner", ignoreCase = true) }.singleOrNull()
    }
}
