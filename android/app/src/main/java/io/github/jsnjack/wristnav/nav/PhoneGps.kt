package io.github.jsnjack.wristnav.nav

import io.github.jsnjack.wristnav.watch.NoPosition
import io.github.jsnjack.wristnav.watch.PhoneFix
import io.github.jsnjack.wristnav.watch.Protocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The phone's GPS as the watch's last resort (docs/navigation.md, "The
 * phone's GPS"). It runs only while the watch asks: the watch repeats its
 * request, so without one for [LEASE_MS] the phone stops by itself.
 *
 * Android gives an app its position in the background only through a service
 * that began while the app was on the screen, or that the walker's settings
 * let begin at any time (WatchCompanion and "Allow all the time"). Otherwise
 * the watch hears that the app must be opened, and [appShown] then starts.
 *
 * Power saving is the other obstacle: Android then keeps the GPS off while
 * the screen is off, service or not, and only rough positions come. No app
 * can change that, so the watch hears of it and tells the walker.
 */
class PhoneGps(
    private val watch: WatchChannel,
    private val scope: CoroutineScope,
    /** Whether Android gives this app a position now: on the screen, by its location service, or by the walker's settings. */
    private val allowed: () -> Boolean,
    /** The phone's positions while collected. */
    private val fixes: () -> Flow<PhoneFix>,
    private val lease: suspend () -> Unit = { delay(LEASE_MS) },
    /** Whether power saving keeps the phone's GPS off while the screen is off. */
    private val powerSaving: () -> Boolean = { false },
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val log: (String) -> Unit = {},
) {
    private val mutableRunning = MutableStateFlow(false)

    /** The phone's GPS runs for the watch, which needs the service. */
    val running: StateFlow<Boolean> = mutableRunning

    private var wanted = false
    private var leaseJob: Job? = null
    private var fixJob: Job? = null

    /** Only the newest send may release the next fix, even across a stop or a timeout. */
    private var underWay: Any? = null
    private var sentAt = 0L
    private var sentAny = false

    /** The watch was told that power saving stops the GPS. */
    private var toldSaving = false

    /** The watch asks for positions, again or for the first time, or no longer. */
    fun asked(wants: Boolean) {
        leaseJob?.cancel()
        if (!wants) {
            stop("the watch needs it no more")
            return
        }
        wanted = true
        leaseJob = scope.launch {
            lease()
            stop("the watch asked no more")
        }
        start()
        // An answer each time, so the watch knows this app runs also while no position comes.
        if (!sentAny || clock() - sentAt > STUCK_MS || (running.value && powerSaving() != toldSaving)) sendStatus()
    }

    /** Power saving was switched on or off, at once told to a watch that needs positions. */
    fun powerSavingChanged() {
        if (running.value && powerSaving() != toldSaving) sendStatus()
    }

    private fun sendStatus() {
        val why = when {
            !running.value -> NoPosition.NEEDS_APP
            powerSaving() -> NoPosition.POWER_SAVING
            else -> NoPosition.SEARCHING
        }
        if ((why == NoPosition.POWER_SAVING) != toldSaving) {
            toldSaving = !toldSaving
            log(if (toldSaving) "phone gps: power saving stops it while the screen is off" else "phone gps: power saving stops it no more")
        }
        watch.send(Protocol.noPosition(why))
    }

    /** The app is on the screen: positions the watch waits for can start. */
    fun appShown() {
        if (wanted && !running.value) start()
    }

    /** Android refused the service after all: tells the watch, and [appShown] starts again. */
    fun refused() {
        if (!running.value) return
        log("phone gps: off, Android refused the service")
        halt()
        sendStatus()
    }

    private fun start() {
        if (running.value) return
        if (!allowed()) {
            log("phone gps: the watch asks, but the app must be opened")
            return
        }
        log("phone gps: on for the watch")
        mutableRunning.value = true
        fixJob = scope.launch { fixes().collect(::send) }
    }

    private fun stop(why: String) {
        wanted = false
        if (running.value) log("phone gps: off, $why")
        halt()
    }

    private fun halt() {
        sentAny = false
        underWay = null
        toldSaving = false
        fixJob?.cancel()
        mutableRunning.value = false
    }

    /**
     * One position at a time, so street chunks and answers get their turn on
     * the slow link; after [STUCK_MS] a newer one replaces it in the queue.
     */
    private fun send(fix: PhoneFix) {
        val now = clock()
        if (sentAny && now - sentAt < if (underWay != null) STUCK_MS else GAP_MS) return
        if (!sentAny) log("phone gps: first position")
        sentAny = true
        val token = Any()
        underWay = token
        sentAt = now
        val finished = { if (underWay === token) underWay = null }
        watch.send(Protocol.position(fix), onDropped = finished, onDelivered = finished)
    }

    companion object {
        /** Three of the watch's requests, one every 20 s. */
        const val LEASE_MS = 60_000L
        const val GAP_MS = 2_000L
        const val STUCK_MS = 10_000L
    }
}
