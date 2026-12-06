package io.github.jsnjack.wristnav

import android.app.Application

class WristnavApplication : Application() {
    val navigator: Navigator by lazy { Navigator(this) }
}

val Application.navigator: Navigator
    get() = (this as WristnavApplication).navigator
