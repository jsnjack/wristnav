package io.github.jsnjack.wristnav

import android.app.Application
import android.net.http.HttpResponseCache
import android.util.Log
import java.io.File
import kotlin.concurrent.thread

class WristnavApplication : Application() {
    val navigator: Navigator by lazy { Navigator(this) }

    override fun onCreate() {
        super.onCreate()
        // Map tiles and the tile list come from disk when OpenFreeMap allows
        // it, so a walk in a known area downloads no tiles (docs/streets.md).
        // Opening the cache reads its journal, so off the main thread.
        thread(name = "http-cache") {
            try {
                HttpResponseCache.install(File(cacheDir, "http"), HTTP_CACHE_BYTES)
            } catch (e: Exception) {
                Log.w(WatchLink.TAG, "no HTTP cache: ${e.message}")
            }
        }
    }

    private companion object {
        const val HTTP_CACHE_BYTES = 100L * 1024 * 1024
    }
}

val Application.navigator: Navigator
    get() = (this as WristnavApplication).navigator
