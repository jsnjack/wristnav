package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.nav.PhoneLog
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppLogTest {
    @Test
    fun theAppKeepsItsLogInItsOwnFileFromTheStart() {
        // Robolectric has started WristnavApplication by now.
        AppLog.w("link: gave up route 414 after 3 attempts")
        val file = File(RuntimeEnvironment.getApplication().getExternalFilesDir(null), PhoneLog.NAME)
        // Another thread writes it.
        val until = System.nanoTime() + 5_000_000_000
        var text = ""
        while ("gave up" !in text && System.nanoTime() < until) {
            Thread.sleep(20)
            if (file.exists()) text = file.readText()
        }
        assertTrue(text, Regex("""(?s).* I app: start \S+/\S+\n.* W link: gave up route 414 after 3 attempts\n""").matches(text))
    }
}
