package io.github.sobakah.jewelcase.mobile.updates

import io.github.sobakah.jewelcase.mobile.plainMessage
import io.github.sobakah.jewelcase.mobile.updates.Updates.State
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When GitHub is asked, what is offered, and installing it, with a stand-in for GitHub and Android. */
class UpdatesTest {
    private class Memory : UpdateMemory {
        override val checks = MutableStateFlow(true)

        @Volatile
        var kept: Pair<Long, String?> = 0L to null
        override val skipped = MutableStateFlow<String?>(null)

        override suspend fun answer() = kept

        override suspend fun keep(at: Long, answer: String?) {
            kept = at to (answer ?: kept.second)
        }

        override suspend fun skip(version: String) {
            skipped.value = version
        }
    }

    /** Android: takes the APK, then answers as [answer] does. */
    private class Phone : Installer {
        val written = ByteArrayOutputStream()

        @Volatile
        var answer = CompletableDeferred<Unit>()

        /** Thrown while the APK is written: a mistake in the app's own download. */
        @Volatile
        var writing: RuntimeException? = null

        override suspend fun install(size: Long, write: (OutputStream) -> Unit, ready: () -> Unit) {
            val out = object : OutputStream() {
                override fun write(b: Int) = writing?.let { throw it } ?: written.write(b)

                override fun write(b: ByteArray, off: Int, len: Int) =
                    writing?.let { throw it } ?: written.write(b, off, len)
            }
            withContext(Dispatchers.IO) { write(out) }
            ready()
            answer.await()
        }
    }

    private val server = GitHubStandIn()
    private val memory = Memory()
    private val phone = Phone()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)

    @Volatile
    private var now = 1_000_000_000L

    private fun updates(installed: String = "1.3.0", supported: Boolean = true) = Updates(
        scope,
        GitHubReleases("test", server.base),
        memory,
        phone,
        Version.parse(installed),
        supported,
        words = ::plainMessage,
        now = { now }
    )

    @After
    fun stop() {
        scope.cancel()
        main.close()
        server.close()
    }

    /** On the one thread the app's main thread stands for. */
    private fun on(block: () -> Unit) = runBlocking { withContext(main) { block() } }

    private inline fun <reified T : State> Updates.await(): T =
        runBlocking { withTimeout(10_000) { state.first { it is T } as T } }

    private fun Updates.offeredNow() = runBlocking { offered.first() }

    /** What was started on the main thread has run, the request included. */
    private fun settle() = runBlocking {
        withTimeout(10_000) { scope.coroutineContext.job.children.forEach { it.join() } }
    }

    private fun questions() = synchronized(server.asked) { server.asked.count { it.endsWith("/latest") } }

    @Test
    fun aNewerReleaseIsOffered() {
        val updates = updates()
        on(updates::checkIfDue)
        val found = updates.await<State.Available>()
        assertEquals(Version(1, 4, 0), found.release.version)
        assertEquals(found.release, updates.offeredNow())
    }

    @Test
    fun theSameAndAnOlderReleaseAreNot() {
        for (installed in listOf("1.4.0", "1.10.0")) {
            val updates = updates(installed)
            on(updates::check)
            updates.await<State.UpToDate>()
            assertNull(updates.offeredNow())
        }
    }

    @Test
    fun gitHubIsAskedTwiceADayAndTheAnswerIsKeptBetweenStarts() {
        on(updates()::checkIfDue)
        settle()
        assertEquals(1, questions())
        now += Updates.CHECK_EVERY_MS - 1
        val restarted = updates()
        on(restarted::checkIfDue)
        restarted.await<State.Available>()
        settle()
        assertEquals(1, questions())
        now += 1
        on(restarted::checkIfDue)
        settle()
        assertEquals(2, questions())
    }

    @Test
    fun whatWasKeptIsNotOfferedOnceItIsInstalled() {
        memory.kept = now to server.latest()
        val updates = updates("1.4.0")
        on(updates::checkIfDue)
        settle()
        assertEquals(State.Idle, updates.state.value)
    }

    @Test
    fun switchedOffOrInADebugBuildNothingIsAsked() {
        memory.checks.value = false
        on(updates()::checkIfDue)
        settle()
        memory.checks.value = true
        val debug = updates(supported = false)
        on(debug::checkIfDue)
        on(debug::check)
        settle()
        assertEquals(0, questions())
        assertEquals(State.Idle, debug.state.value)
    }

    @Test
    fun switchedOffAReleaseKnownIsNotOfferedButStaysInSettings() {
        val updates = updates()
        on(updates::check)
        updates.await<State.Available>()
        memory.checks.value = false
        assertNull(updates.offeredNow())
        assertTrue(updates.state.value is State.Available)
        memory.checks.value = true
        assertEquals(Version(1, 4, 0), updates.offeredNow()?.version)
    }

    @Test
    fun afterARefusalGitHubIsNotAskedAgainAtOnce() {
        server.answer = 404 to "{}"
        val updates = updates()
        on(updates::checkIfDue)
        updates.await<State.Failed>()
        on(updates::checkIfDue)
        settle()
        assertEquals(1, questions())
    }

    @Test
    fun aFailedCheckKeepsTheReleaseKnown() {
        val updates = updates()
        on(updates::check)
        updates.await<State.Available>()
        server.answer = 500 to ""
        now += Updates.CHECK_EVERY_MS
        on(updates::checkIfDue)
        settle()
        assertEquals(2, questions())
        assertTrue(updates.state.value is State.Available)
    }

    @Test
    fun anAnswerThatIsNotJsonIsAFailureNotACrash() {
        server.answer = 200 to "<html>"
        val updates = updates()
        on(updates::check)
        updates.await<State.Failed>()
    }

    @Test
    fun laterHoldsUntilTheNextStartAndSkippingForGood() {
        val updates = updates()
        on(updates::check)
        updates.await<State.Available>()
        on(updates::later)
        assertNull(updates.offeredNow())

        val restarted = updates()
        on(restarted::checkIfDue)
        restarted.await<State.Available>()
        assertEquals(Version(1, 4, 0), restarted.offeredNow()?.version)
        on(restarted::skip)
        settle()

        val again = updates()
        on(again::checkIfDue)
        again.await<State.Available>()
        assertNull(again.offeredNow())
        // The one after it is offered.
        server.version = "1.5.0"
        on(again::check)
        runBlocking { withTimeout(10_000) { again.offered.first { it?.version == Version(1, 5, 0) } } }
    }

    private fun installing(): Updates = updates().also {
        on(it::check)
        it.await<State.Available>()
        on(it::install)
    }

    @Test
    fun theApkGoesToAndroidAndANoIsNoProblem() {
        val updates = installing()
        updates.await<State.Installing>()
        assertArrayEquals(server.apk, phone.written.toByteArray())
        phone.answer.completeExceptionally(Installer.Declined())
        assertNull(updates.await<State.Available>().problem)
    }

    @Test
    fun whyItFailedIsSaid() {
        val updates = installing()
        updates.await<State.Installing>()
        phone.answer.completeExceptionally(IOException("no room"))
        assertEquals("no room", updates.await<State.Available>().problem)
    }

    /** Android's installer also throws what isn't an IOException: that ended the app. */
    @Test
    fun androidRefusingInItsOwnWayIsSaidToo() {
        for (refusal in listOf(IllegalStateException("too many sessions"), SecurityException("not allowed"))) {
            phone.answer = CompletableDeferred()
            val updates = installing()
            updates.await<State.Installing>()
            phone.answer.completeExceptionally(
                runCatching {
                    Installer.android<Unit> { throw refusal }
                }.exceptionOrNull()!!
            )
            assertEquals(
                "Android didn't install the update: ${refusal.message}",
                updates.await<State.Available>().problem
            )
        }
    }

    /** A mistake of the app's own while downloading isn't put on Android. */
    @Test
    fun aFailureOfTheAppsOwnIsNotCalledAndroidsRefusal() {
        phone.writing = IllegalArgumentException("bad size")
        val updates = installing()
        val state =
            runBlocking { withTimeout(10_000) { updates.state.first { (it as? State.Available)?.problem != null } } }
        assertEquals("The update failed: bad size", (state as State.Available).problem)
    }

    @Test
    fun aDamagedApkIsNotInstalled() {
        server.sha256 = "0".repeat(64)
        val updates = installing()
        val state =
            runBlocking { withTimeout(10_000) { updates.state.first { (it as? State.Available)?.problem != null } } }
        assertTrue((state as State.Available).problem!!.startsWith("The APK isn't the one"))
    }

    /** Cancel ends a download at once, also while the network is silent. */
    @Test
    fun cancelBreaksOffADownloadThatStalls() {
        server.stallMs = 5_000
        val updates = installing()
        runBlocking {
            withTimeout(10_000) {
                updates.state.first {
                    (it as? State.Downloading)?.let { d -> d.done > 0 } ==
                        true
                }
            }
        }
        val before = System.nanoTime()
        on(updates::cancel)
        assertNull(updates.await<State.Available>().problem)
        assertTrue((System.nanoTime() - before) / 1_000_000 < 2_000)
    }

    @Test
    fun aCheckDuringTheDownloadLeavesItAlone() {
        server.stallMs = 2_000
        val updates = installing()
        now += Updates.CHECK_EVERY_MS
        on(updates::checkIfDue)
        on(updates::check)
        // The check that was due is answered by then; the download, stalled, isn't over.
        Thread.sleep(300)
        assertEquals(2, questions())
        assertTrue(updates.state.value is State.Downloading)
    }
}
