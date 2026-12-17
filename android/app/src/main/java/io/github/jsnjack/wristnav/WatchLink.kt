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
import io.github.jsnjack.wristnav.watch.Backoff
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.SendQueue
import io.github.jsnjack.wristnav.watch.WatchMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * The link to the watch app through Garmin Connect and the Connect IQ SDK
 * (docs/protocol.md). Messages go one at a time, guidance before street
 * chunks ([SendQueue]); a failed one is retried a few times and then
 * dropped. The watch's hello asks for whatever it is missing, and the
 * session sends a dropped street chunk again later.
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

    private val iq = ConnectIQ.getInstance(context, ConnectIQ.IQConnectType.WIRELESS)
    private val app = IQApp(WATCH_APP_ID)
    private val main = Handler(Looper.getMainLooper())
    private val queue = SendQueue()
    private val registered = HashSet<Long>()
    private var sending: SendQueue.Item? = null
    private var device: IQDevice? = null
    private var starting = false
    private var ready = false
    private val restartWait = Backoff(FIRST_RESTART_MS, MAX_RESTART_MS)
    private val restart = Runnable { if (!ready) start() }
    private val mutableState = MutableStateFlow(State())

    val state: StateFlow<State> = mutableState

    /** Receives every message from the watch app, on the main thread. */
    var onMessage: (WatchMessage) -> Unit = {}

    /**
     * True during a walk: an SDK that fails or shuts down, as when Garmin
     * Connect restarts, is started again on its own after 5 s, 10 s, 20 s …
     * up to 2 minutes, so the watch's reroute requests get answers again
     * with the phone in a pocket. Otherwise it starts again only when the
     * app comes to the front ([refresh]).
     */
    var keepConnected = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                main.removeCallbacks(restart)
                restartWait.reset()
            } else if (!ready) {
                scheduleRestart()
            }
        }

    fun start() {
        if (ready || starting) return
        starting = true
        iq.initialize(context, false, object : ConnectIQ.ConnectIQListener {
            override fun onSdkReady() {
                main.post {
                    starting = false
                    ready = true
                    restartWait.reset()
                    main.removeCallbacks(restart)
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
                    // Garmin Connect missing or too old needs the user; anything else may pass.
                    if (status != ConnectIQ.IQSdkErrorStatus.GCM_NOT_INSTALLED &&
                        status != ConnectIQ.IQSdkErrorStatus.GCM_UPGRADE_NEEDED
                    ) {
                        scheduleRestart()
                    }
                }
            }

            override fun onSdkShutDown() {
                main.post {
                    ready = false
                    registered.clear()
                    scheduleRestart()
                }
            }
        })
    }

    private fun scheduleRestart() {
        if (!keepConnected) return
        main.removeCallbacks(restart)
        val wait = restartWait.next()
        Log.i(TAG, "Connect IQ: starting again in ${wait / 1000} s")
        main.postDelayed(restart, wait)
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

    override fun send(message: Map<String, Any>, onDropped: () -> Unit, onDelivered: () -> Unit) {
        queue.add(message, sending?.message, onDropped, onDelivered)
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
        val outgoing = queue.next() ?: return
        sending = outgoing
        outgoing.attempts++
        outgoing.sentAtMs = SendQueue.nowMs()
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

    private fun sent(outgoing: SendQueue.Item, status: ConnectIQ.IQMessageStatus) {
        if (sending !== outgoing) return
        sending = null
        val type = outgoing.message["t"]
        val took = seconds(SendQueue.nowMs() - outgoing.sentAtMs)
        if (status == ConnectIQ.IQMessageStatus.SUCCESS) {
            logDelivery(outgoing, took)
            outgoing.onDelivered()
            next()
            return
        }
        Log.w(TAG, "sending '$type' failed after $took s (attempt ${outgoing.attempts}): $status")
        if (status == ConnectIQ.IQMessageStatus.FAILURE_MESSAGE_TOO_LARGE) {
            next()
        } else if (outgoing.attempts < MAX_ATTEMPTS) {
            queue.retry(outgoing)
            main.postDelayed({ next() }, RETRY_MS)
        } else {
            outgoing.onDropped()
            next()
        }
    }

    /**
     * Logs how long a message took over the link and how long it waited in
     * the queue before that, with its size, to measure seconds per KB.
     * Street chunks and routes differ in size, so the times show both the
     * cost of each message and the cost of each KB.
     */
    private fun logDelivery(item: SendQueue.Item, took: String) {
        val message = item.message
        val what = when (message["t"]) {
            "streets" -> "streets ${message["sid"]} chunk ${message["seq"]} of ${message["of"]}"
            "route" -> "route ${message["id"]}"
            else -> message["t"]
        }
        val kb = "%.1f".format(Locale.ROOT, Protocol.approximateBytes(message) / 1024.0)
        val waited = seconds(item.sentAtMs - item.queuedAtMs)
        Log.i(TAG, "link: $what, $kb KB, delivered in $took s after $waited s in the queue (attempt ${item.attempts})")
    }

    private fun seconds(ms: Long): String = "%.1f".format(Locale.ROOT, ms / 1000.0)

    private fun fail(e: Exception) {
        Log.w(TAG, "Connect IQ: ${e.message}")
        ready = false
        registered.clear()
        mutableState.value = State(Status.SDK_ERROR)
        scheduleRestart()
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
        private const val FIRST_RESTART_MS = 5_000L
        private const val MAX_RESTART_MS = 120_000L
    }
}
