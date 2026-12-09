package io.github.jsnjack.wristnav

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice
import com.garmin.android.connectiq.exception.InvalidStateException
import com.garmin.android.connectiq.exception.ServiceUnavailableException
import io.github.jsnjack.wristnav.nav.WatchChannel
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.WatchMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The link to the watch app through Garmin Connect and the Connect IQ SDK
 * (docs/protocol.md). Messages go one at a time; a failed one is retried a
 * few times and then dropped, because the watch's hello asks for whatever it
 * is missing.
 */
class WatchLink(private val context: Context) : WatchChannel {
    enum class Status { STARTING, NO_GARMIN_CONNECT, UPDATE_GARMIN_CONNECT, SDK_ERROR, NO_WATCH, DISCONNECTED, CONNECTED }

    data class State(
        val status: Status = Status.STARTING,
        val deviceName: String? = null,
        /** The watch app as its last hello described it; null until one arrives. */
        val app: WatchApp? = null,
    ) {
        /**
         * True when the watch app comes from another release than the phone
         * app ([phoneVersion]): the phone updates from the install page, but
         * the watch app only by a USB copy, so the two can drift apart.
         */
        fun appMismatch(phoneVersion: String): Boolean = app != null && app.version != phoneVersion
    }

    /** The watch app's release; [version] is null for a watch app before 0.6, which sends none. */
    data class WatchApp(val version: String?)

    private class Outgoing(val message: Map<String, Any>, var attempts: Int = 0)

    private val iq = ConnectIQ.getInstance(context, ConnectIQ.IQConnectType.WIRELESS)
    private val app = IQApp(WATCH_APP_ID)
    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<Outgoing>()
    private val registered = HashSet<Long>()
    private var sending: Outgoing? = null
    private var device: IQDevice? = null
    private var starting = false
    private var ready = false
    private val mutableState = MutableStateFlow(State())

    val state: StateFlow<State> = mutableState

    /** Receives every message from the watch app, on the main thread. */
    var onMessage: (WatchMessage) -> Unit = {}

    fun start() {
        if (ready || starting) return
        starting = true
        iq.initialize(context, false, object : ConnectIQ.ConnectIQListener {
            override fun onSdkReady() {
                main.post {
                    starting = false
                    ready = true
                    refresh()
                }
            }

            override fun onInitializeError(status: ConnectIQ.IQSdkErrorStatus) {
                main.post {
                    starting = false
                    mutableState.value = State(
                        when (status) {
                            ConnectIQ.IQSdkErrorStatus.GCM_NOT_INSTALLED -> Status.NO_GARMIN_CONNECT
                            ConnectIQ.IQSdkErrorStatus.GCM_UPGRADE_NEEDED -> Status.UPDATE_GARMIN_CONNECT
                            else -> Status.SDK_ERROR
                        },
                    )
                }
            }

            override fun onSdkShutDown() {
                main.post {
                    ready = false
                    registered.clear()
                }
            }
        })
    }

    /** Looks for the watch again, for example when the app comes to the front. */
    fun refresh() {
        if (!ready) {
            start()
            return
        }
        try {
            val devices = iq.knownDevices.orEmpty()
            if (devices.isEmpty()) {
                device = null
                mutableState.value = State(Status.NO_WATCH)
                return
            }
            for (known in devices) {
                if (!registered.add(known.deviceIdentifier)) continue
                iq.registerForDeviceEvents(known) { _, _ -> main.post { refresh() } }
                iq.registerForAppEvents(known, app) { _, _, messages, status ->
                    main.post { receive(messages.orEmpty(), status) }
                }
            }
            val connected = devices.firstOrNull { iq.getDeviceStatus(it) == IQDevice.IQDeviceStatus.CONNECTED }
            device = connected ?: devices.first()
            mutableState.value = mutableState.value.copy(
                status = if (connected != null) Status.CONNECTED else Status.DISCONNECTED,
                deviceName = device?.friendlyName,
            )
            if (connected != null) next()
        } catch (e: InvalidStateException) {
            fail(e)
        } catch (e: ServiceUnavailableException) {
            fail(e)
        }
    }

    override fun send(message: Map<String, Any>) {
        // A newer route or street set makes the queued older ones useless.
        when (message["t"]) {
            "route" -> queue.removeAll { it.message["t"] == "route" }
            "streets" -> queue.removeAll { it.message["t"] == "streets" && it.message["sid"] != message["sid"] }
        }
        queue.addLast(Outgoing(message))
        next()
    }

    override fun openApp() {
        val target = device ?: return
        try {
            iq.openApplication(target, app) { _, _, status -> Log.i(TAG, "open watch app: $status") }
        } catch (e: InvalidStateException) {
            fail(e)
        } catch (e: ServiceUnavailableException) {
            fail(e)
        }
    }

    private fun receive(messages: List<Any?>, status: ConnectIQ.IQMessageStatus) {
        if (status != ConnectIQ.IQMessageStatus.SUCCESS) {
            Log.w(TAG, "message from the watch failed: $status")
            return
        }
        for (raw in messages) {
            val message = Protocol.parse(raw)
            if (message == null) {
                Log.w(TAG, "ignored an unknown message from the watch")
                continue
            }
            if (message is WatchMessage.Hello) {
                if (message.version != BuildConfig.VERSION_NAME) {
                    Log.w(TAG, "watch app ${message.version ?: "before 0.6"}, phone app ${BuildConfig.VERSION_NAME}")
                }
                mutableState.value = mutableState.value.copy(app = WatchApp(message.version))
            }
            onMessage(message)
        }
    }

    private fun next() {
        if (sending != null) return
        val target = device ?: return
        val outgoing = queue.removeFirstOrNull() ?: return
        sending = outgoing
        outgoing.attempts++
        try {
            iq.sendMessage(target, app, toJava(outgoing.message)) { _, _, status -> main.post { sent(outgoing, status) } }
        } catch (e: InvalidStateException) {
            sending = null
            fail(e)
        } catch (e: ServiceUnavailableException) {
            sending = null
            fail(e)
        }
    }

    private fun sent(outgoing: Outgoing, status: ConnectIQ.IQMessageStatus) {
        if (sending !== outgoing) return
        sending = null
        val type = outgoing.message["t"]
        if (status == ConnectIQ.IQMessageStatus.SUCCESS) {
            next()
            return
        }
        Log.w(TAG, "sending '$type' failed (attempt ${outgoing.attempts}): $status")
        if (outgoing.attempts < MAX_ATTEMPTS && status != ConnectIQ.IQMessageStatus.FAILURE_MESSAGE_TOO_LARGE) {
            queue.addFirst(outgoing)
            main.postDelayed({ next() }, RETRY_MS)
        } else {
            next()
        }
    }

    private fun fail(e: Exception) {
        Log.w(TAG, "Connect IQ: ${e.message}")
        ready = false
        registered.clear()
        mutableState.value = State(Status.SDK_ERROR)
    }

    /** The SDK serialises java.util maps and lists. */
    private fun toJava(value: Any): Any = when (value) {
        is Map<*, *> -> HashMap<Any, Any>().apply {
            value.forEach { (k, v) -> if (k != null && v != null) put(k, toJava(v)) }
        }
        is List<*> -> ArrayList<Any>().apply { value.forEach { if (it != null) add(toJava(it)) } }
        else -> value
    }

    companion object {
        /** The id in watch/manifest.xml. */
        const val WATCH_APP_ID = "04122e9a-6619-459b-aa75-bd48b4c9b5ff"
        const val TAG = "Wristnav"
        private const val MAX_ATTEMPTS = 3
        private const val RETRY_MS = 2_000L
    }
}
