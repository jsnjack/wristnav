package io.github.jsnjack.wristnav

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.util.Log
import io.github.jsnjack.wristnav.nav.GpsLog
import io.github.jsnjack.wristnav.nav.PhoneLog
import java.io.File
import java.time.Instant

/**
 * The app's log: every line goes to Android's (make logs) and to the phone's
 * own file (make phone-log, [PhoneLog]). Never a name of a place, and a
 * position only through [position].
 */
object AppLog {
    private const val TAG = "Wristnav"

    @Volatile
    private var file: PhoneLog? = null

    /** Starts the file, and says which version runs and why the app ended before. */
    fun start(context: Context) {
        val log = PhoneLog({ context.getExternalFilesDir(null)?.let { File(it, PhoneLog.NAME) } })
        file = log
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            log.crash(e)
            before?.uncaughtException(thread, e)
        }
        i("app: start ${GpsLog.PHONE_BUILD}")
        val ended = runCatching {
            context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
        }.getOrNull() ?: return
        i("app: ended before at ${Instant.ofEpochMilli(ended.timestamp)}, ${reason(ended.reason)}")
    }

    fun i(text: String) {
        Log.i(TAG, text)
        file?.line('I', text)
    }

    fun w(text: String) {
        Log.w(TAG, text)
        file?.line('W', text)
    }

    /** Adds a line with a position, which happened [at] (null for now), only to the file: Android's log is shared. */
    fun position(at: Instant? = null, text: () -> String) {
        val log = file ?: return
        if (at == null) log.line(PhoneLog.POSITION, text()) else log.line(PhoneLog.POSITION, text(), at)
    }

    /** A line of the watch's own log, which it wrote [at]. */
    fun watch(at: Instant, text: String) {
        file?.line(PhoneLog.WATCH, text, at)
    }

    private fun reason(code: Int): String = when (code) {
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "crashed"
        ApplicationExitInfo.REASON_ANR -> "did not respond"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by the user"
        ApplicationExitInfo.REASON_USER_STOPPED -> "the user stopped"
        ApplicationExitInfo.REASON_FREEZER -> "frozen by Android"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "updated"
        ApplicationExitInfo.REASON_SIGNALED -> "killed by Android"
        else -> "reason $code"
    }
}
