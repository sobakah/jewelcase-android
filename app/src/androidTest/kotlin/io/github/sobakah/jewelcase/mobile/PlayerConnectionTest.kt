package io.github.sobakah.jewelcase.mobile

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.playback.PlaybackStatus
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import org.junit.After
import org.junit.Assert.assertEquals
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

    private fun stream(id: String) = QueueSong.Stream("spotify:track:$id", id, listOf("A"), null, 200_000, null)

    /** Waits for the queue's titles (Next Up songs with a +) and the current one. */
    private fun assertQueue(current: String, vararg titles: String) {
        fun now() = connection.state.value.let { s ->
            s.current?.title to s.queue.map { if (it.nextUp) "+${it.title}" else it.title }
        }
        val end = SystemClock.elapsedRealtime() + 5_000
        while (now() != current to titles.toList() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(20)
        assertEquals(current to titles.toList(), now())
    }

    private fun connect() {
        onMain { connection.connect() }
        val end = SystemClock.elapsedRealtime() + 5_000
        while (!connected() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(20)
        assertTrue("it didn't connect", connected())
    }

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

    /** Through the session, as a popular song tapped: only the current song changes. */
    @Test
    fun aSongPlayedInsteadKeepsTheQueue() {
        connect()
        onMain { connection.playSongs(listOf("a", "b", "c").map(::stream), 1, "test") }
        assertQueue("b", "a", "b", "c")
        onMain { connection.playNextSongs(listOf(stream("n")), "test") }
        assertQueue("b", "a", "b", "+n", "c")
        onMain { connection.playInstead(stream("x"), "test") }
        assertQueue("x", "a", "x", "+n", "c")
    }

    @Test
    fun songsFoundLaterFollowUntilAnotherQueueStarts() {
        connect()
        val found = Channel<QueueSong>(Channel.UNLIMITED)
        onMain { connection.playSongs(listOf(stream("a")), 0, "test", more = found.receiveAsFlow()) }
        assertQueue("a", "a")
        found.trySend(stream("b"))
        assertQueue("a", "a", "b")
        // The app is left meanwhile: the rest still comes, then it lets go.
        onMain { connection.disconnect() }
        found.trySend(stream("c"))
        assertQueue("a", "a", "b", "c")
        found.close()
        val end = SystemClock.elapsedRealtime() + 5_000
        while (connected() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(20)
        assertFalse("still connected", connected())

        connect()
        val late = Channel<QueueSong>(Channel.UNLIMITED)
        onMain {
            connection.playSongs(listOf(stream("a")), 0, "test", more = late.receiveAsFlow())
            connection.playSongs(listOf(stream("other")), 0, "test")
        }
        late.trySend(stream("b"))
        SystemClock.sleep(300)
        assertQueue("other", "other")
    }

    /** Its file is gone meanwhile: the current song stays. */
    @Test
    fun aSongThatIsGoneReplacesNothing() {
        connect()
        onMain { connection.playSongs(listOf("a", "b", "c").map(::stream), 0, "test") }
        assertQueue("a", "a", "b", "c")
        onMain { connection.playInstead(QueueSong.Library(-1), "test") }
        SystemClock.sleep(300)
        assertQueue("a", "a", "b", "c")
    }

    @Test
    fun songsFoundLaterDontComeIntoAQueueFilledAnew() {
        connect()
        val found = Channel<QueueSong>(Channel.UNLIMITED)
        onMain { connection.playSongs(listOf(stream("a")), 0, "test", more = found.receiveAsFlow()) }
        assertQueue("a", "a")
        onMain { connection.remove(0) }
        val end = SystemClock.elapsedRealtime() + 5_000
        while (connection.state.value.queue.isNotEmpty() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(20)
        onMain { connection.addSongsToQueue(listOf(stream("mine")), "test") }
        found.trySend(stream("b"))
        SystemClock.sleep(300)
        assertQueue("mine", "+mine")
    }
}
