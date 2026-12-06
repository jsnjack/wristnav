package io.github.jsnjack.wristnav

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import io.github.jsnjack.wristnav.share.SharedText
import io.github.jsnjack.wristnav.ui.MainScreen
import io.github.jsnjack.wristnav.ui.WristnavTheme

/**
 * The only screen. Google Maps shares land here (SEND text/plain), and so do
 * geo: links; both go straight to planning (docs/sharing.md).
 */
class MainActivity : ComponentActivity() {
    private val navigator by lazy { application.navigator }
    private var afterLocationPermission: (() -> Unit)? = null

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val action = afterLocationPermission
        afterLocationPermission = null
        // Without permission the navigator reports that it has no start position.
        action?.invoke()
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        navigator.sendToWatch()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent {
            WristnavTheme {
                MainScreen(
                    navigator = navigator,
                    onFind = { text -> withLocation { navigator.find(text, pickFirst = false) } },
                    onChoose = { place -> withLocation { navigator.choose(place) } },
                    onSend = ::send,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        navigator.watch.refresh()
    }

    private fun handle(intent: Intent?) {
        val text = when (intent?.action) {
            // Google Maps shares formatted text, which getStringExtra drops.
            Intent.ACTION_SEND -> SharedText.fromShare(
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT),
                intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT),
            )
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        if (text.isNullOrBlank()) return
        withLocation { navigator.find(text, pickFirst = true) }
    }

    private fun withLocation(action: () -> Unit) {
        if (navigator.hasLocationPermission()) {
            action()
            return
        }
        afterLocationPermission = action
        locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    /** The ongoing notification needs permission; navigation works without it. */
    private fun send() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            navigator.sendToWatch()
        } else {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
