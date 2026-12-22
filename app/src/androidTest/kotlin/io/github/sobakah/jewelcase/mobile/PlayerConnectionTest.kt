package io.github.sobakah.jewelcase.mobile

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.playback.PlaybackStatus
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The app's connection to its playback service. */
@RunWith(AndroidJUnit4::class)
class PlayerConnectionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val scope = CoroutineScope(Dispatchers.Main)
    private val connection =
        PlayerConnection(instrumentation.targetContext, scope, MutableStateFlow(PlaybackStatus()))

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun connected(): Boolean {
        var connected = false
        // A command says whether anyone took it.
        onMain { connected = connection.previous() != null }
        return connected
    }

    @After
    fun letGo() {
        onMain { connection.disconnect() }
        scope.cancel()
    }

    @Test
    fun lettingGoBeforeItConnectedStaysLetGo() {
        onMain { connection.connect() }
        val end = SystemClock.elapsedRealtime() + 5_000
        while (!connected() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(20)
        assertTrue("it didn't connect", connected())
        onMain { connection.disconnect() }

        onMain {
            connection.connect()
            connection.disconnect()
        }
        // Many times as long as it took above, the service running already.
        SystemClock.sleep(1_000)
        assertFalse("connected after letting go", connected())
        // And it can connect again.
        onMain { connection.connect() }
        while (!connected() && SystemClock.elapsedRealtime() < end + 2_000) SystemClock.sleep(20)
        assertTrue("it didn't connect again", connected())
    }
}
