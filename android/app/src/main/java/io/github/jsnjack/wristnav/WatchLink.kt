package io.github.jsnjack.wristnav

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice
import com.garmin.android.connectiq.exception.InvalidStateException
import com.garmin.android.connectiq.exception.ServiceUnavailableException
import io.github.jsnjack.wristnav.nav.WatchChannel
import io.github.jsnjack.wristnav.watch.Backoff
import io.github.jsnjack.wristnav.watch.LinkLog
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
    private val timeout = Runnable { interrupted("timeout") }
    private var device: IQDevice? = null
    private var starting = false
    private var ready = false
    private val restartWait = Backoff(FIRST_RESTART_MS, MAX_RESTART_MS)
    private val restart = Runnable { if (!ready) start() }
    private val mutableState = MutableStateFlow(State())

    val state: StateFlow<State> = mutableState

    /** Receives every message from the watch app, on the main thread. */
    var onMessage: (WatchMessage) -> Unit = {}

    /** Only link transitions and timing counts, never device names or message contents. */
    var diagnostic: (String) -> Unit = {}
    private val timings = BackupTimings()

    /** Flush on the next backup request, stop or disconnect, never on every fix. */
    fun reportBackup() {
        timings.report()?.let(diagnostic)
    }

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
                    disconnected()
                }
            }
        })
    }

    private fun scheduleRestart() {
        if (!keepConnected) return
        main.removeCallbacks(restart)
        val wait = restartWait.next()
        diagnostic("link: SDK retry in ${wait / 1000} s")
        AppLog.i("Connect IQ: starting again in ${wait / 1000} s")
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
                interrupted("no watch")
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
            val changed = device?.deviceIdentifier != connected?.deviceIdentifier
            device = connected ?: devices.first()
            mutableState.value = mutableState.value.copy(
                status = if (connected != null) Status.CONNECTED else Status.DISCONNECTED,
                deviceName = device?.friendlyName,
            )
            if (changed) interrupted("watch disconnected")
            if (connected != null) next()
        } catch (e: InvalidStateException) {
            fail(e)
        } catch (e: ServiceUnavailableException) {
            fail(e)
        }
    }

    override fun send(message: Map<String, Any>, onDropped: () -> Unit, onDelivered: () -> Unit) {
        val dropped = if (message["t"] == "pos") {
            {
                timings.dropped++
                onDropped()
            }
        } else onDropped
        queue.add(message, queue.sending, dropped, onDelivered)
        // A position a second needs only the line of its delivery.
        if (message["t"] != "pos") {
            val busy = queue.sending?.let { ", ${LinkLog.describe(it)} on its way" }.orEmpty()
            AppLog.i("link: queued ${LinkLog.describe(message)}, ${queue.size} waiting$busy, ${state.value.status}")
        }
        next()
    }

    override fun openApp() {
        val target = device ?: return
        try {
            iq.openApplication(target, app) { _, _, status -> AppLog.i("open watch app: $status") }
        } catch (e: InvalidStateException) {
            fail(e)
        } catch (e: ServiceUnavailableException) {
            fail(e)
        }
    }

    private fun receive(messages: List<Any?>, status: ConnectIQ.IQMessageStatus) {
        if (status != ConnectIQ.IQMessageStatus.SUCCESS) {
            diagnostic("link: receive failed $status")
            AppLog.w("message from the watch failed: $status")
            return
        }
        for (raw in messages) {
            val message = Protocol.parse(raw)
            if (message == null) {
                AppLog.w("ignored an unknown message from the watch")
                continue
            }
            AppLog.i("watch says: ${LinkLog.describe(message)}")
            if (message is WatchMessage.Hello) {
                if (message.version != BuildConfig.VERSION_NAME) {
                    AppLog.w("watch app ${message.version ?: "before 0.6"}, phone app ${BuildConfig.VERSION_NAME}")
                }
                mutableState.value = mutableState.value.copy(app = WatchApp(message.version))
            }
            onMessage(message)
        }
    }

    private fun next() {
        if (!ready || state.value.status != Status.CONNECTED) return
        val target = device ?: return
        val attempt = queue.begin() ?: return
        main.postDelayed(timeout, SEND_TIMEOUT_MS)
        val message = attempt.item.message
        if (message["t"] != "pos") AppLog.i("link: sending ${LinkLog.describe(message)} (attempt ${attempt.item.attempts})")
        try {
            iq.sendMessage(target, app, toJava(attempt.item.message)) { _, _, status -> main.post { sent(attempt, status) } }
        } catch (e: InvalidStateException) {
            fail(e)
        } catch (e: ServiceUnavailableException) {
            fail(e)
        }
    }

    private fun interrupted(reason: String) {
        val outgoing = queue.retire() ?: return
        main.removeCallbacks(timeout)
        diagnostic("link: $reason after ${SendQueue.nowMs() - outgoing.sentAtMs} ms on " +
            if (outgoing.message["t"] == "pos") "backup" else "other send")
        AppLog.w("link: ${LinkLog.describe(outgoing.message)} interrupted: $reason")
        retry(outgoing)
    }

    private fun sent(attempt: SendQueue.Attempt, status: ConnectIQ.IQMessageStatus) {
        val outgoing = queue.retire(attempt) ?: return
        main.removeCallbacks(timeout)
        val type = outgoing.message["t"]
        val took = seconds(SendQueue.nowMs() - outgoing.sentAtMs)
        if (type == "pos") {
            timings.sent(outgoing.sentAtMs - outgoing.queuedAtMs, SendQueue.nowMs() - outgoing.sentAtMs,
                status == ConnectIQ.IQMessageStatus.SUCCESS)
        }
        if (status == ConnectIQ.IQMessageStatus.SUCCESS) {
            logDelivery(outgoing, took)
            outgoing.onDelivered()
            next()
            return
        }
        AppLog.w("link: ${LinkLog.describe(outgoing.message)} failed after $took s (attempt ${outgoing.attempts}): $status")
        if (status == ConnectIQ.IQMessageStatus.FAILURE_MESSAGE_TOO_LARGE) {
            outgoing.onDropped()
            next()
        } else {
            retry(outgoing)
        }
    }

    private fun retry(outgoing: SendQueue.Item) {
        if (outgoing.attempts < MAX_ATTEMPTS) {
            queue.retry(outgoing)
            main.postDelayed({ next() }, RETRY_MS)
        } else {
            AppLog.w("link: gave up ${LinkLog.describe(outgoing.message)} after ${outgoing.attempts} attempts")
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
        val kb = "%.1f".format(Locale.ROOT, Protocol.approximateBytes(message) / 1024.0)
        val waited = seconds(item.sentAtMs - item.queuedAtMs)
        AppLog.i("link: ${LinkLog.describe(message)}, $kb KB, delivered in $took s after $waited s in the queue (attempt ${item.attempts})")
    }

    private fun seconds(ms: Long): String = "%.1f".format(Locale.ROOT, ms / 1000.0)

    private fun fail(e: Exception) {
        AppLog.w("Connect IQ: ${e.javaClass.simpleName}")
        disconnected()
    }

    private fun disconnected() {
        reportBackup()
        diagnostic("link: SDK disconnected")
        ready = false
        starting = false
        device = null
        registered.clear()
        mutableState.value = State(Status.SDK_ERROR)
        interrupted("SDK disconnected")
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
        private const val MAX_ATTEMPTS = 3
        private const val SEND_TIMEOUT_MS = 15_000L
        private const val RETRY_MS = 2_000L
        private const val FIRST_RESTART_MS = 5_000L
        private const val MAX_RESTART_MS = 120_000L
    }
}

/** Maximum queue and send times between backup requests, including retries. */
internal class BackupTimings {
    private var sent = 0
    private var failed = 0
    private var wait = 0L
    private var send = 0L
    var dropped = 0

    /** Count a completed SDK attempt. */
    fun sent(queued: Long, elapsed: Long, success: Boolean) {
        if (success) sent++ else failed++
        wait = maxOf(wait, queued)
        send = maxOf(send, elapsed)
    }

    /** Return a single summary and start a fresh interval. */
    fun report(): String? {
        if (sent + failed + dropped == 0) return null
        val line = "link: backup $sent delivered, $failed failed, $dropped dropped, max queue $wait ms, send $send ms"
        sent = 0
        failed = 0
        dropped = 0
        wait = 0
        send = 0
        return line
    }
}
