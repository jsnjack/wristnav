package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.nav.PhoneLog
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppLogTest {
    @Test
    fun theAppKeepsItsLogInItsOwnFileFromTheStart() {
        // Robolectric has started WristnavApplication by now.
        AppLog.w("link: gave up route 414 after 3 attempts")
        val text = textWith("gave up")
        assertTrue(text, Regex("""(?s).* I app: start \S+/\S+\n.* W link: gave up route 414 after 3 attempts\n""").matches(text))
    }

    @Test
    fun aPositionGoesToTheFileAndNotToAndroidsLog() {
        AppLog.position { "walked: 52.37310,4.89260" }
        assertTrue(" P walked: 52.37310,4.89260\n" in textWith("P walked"))
        assertTrue(ShadowLog.getLogs().none { "52.37" in it.msg.orEmpty() })
    }

    /** The file once it holds [mark]: another thread writes it. */
    private fun textWith(mark: String): String {
        val file = File(RuntimeEnvironment.getApplication().getExternalFilesDir(null), PhoneLog.NAME)
        val until = System.nanoTime() + 5_000_000_000
        var text = ""
        while (mark !in text && System.nanoTime() < until) {
            Thread.sleep(20)
            if (file.exists()) text = file.readText()
        }
        return text
    }
}
