package io.github.sobakah.jewelcase.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.settings.Settings
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A setting's flow emits its own changes only: the playback service reshuffles the queue when
 * *Shuffle Whole Albums* emits, and leaving the app writes the desktop sync's time (seen on the
 * phone: the queue reshuffled each time the app was left).
 */
@RunWith(AndroidJUnit4::class)
class SettingsFlowTest {
    private val settings = Settings(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test
    fun anotherSettingsWriteDoesntRepeatThisOne() = runBlocking {
        settings.setShuffleAlbums(false)
        val again = async { withTimeoutOrNull(2_000) { settings.shuffleAlbums.drop(1).first() } }
        delay(300)
        settings.setLastSync(1L)
        settings.setLastSync(2L)
        assertNull("emitted again without a change", again.await())

        // Its own change still comes.
        val changed = async { withTimeoutOrNull(2_000) { settings.shuffleAlbums.drop(1).first() } }
        delay(300)
        settings.setShuffleAlbums(true)
        assertEquals(true, changed.await())
        settings.setShuffleAlbums(false)
    }

    @Test
    fun syncingWithADeviceIsOptIn() = runBlocking {
        settings.startSyncOptIn(setOf("desk"))
        // A device that turns up later starts off.
        assertFalse("new" in settings.syncOn.first().orEmpty())
        settings.setSyncOn("new", true)
        assertTrue("new" in settings.syncOn.first().orEmpty())
        settings.setSyncOn("new", false)
        assertFalse("new" in settings.syncOn.first().orEmpty())
        // Begun once, starting again doesn't switch devices on.
        settings.startSyncOptIn(setOf("other"))
        assertFalse("other" in settings.syncOn.first().orEmpty())
    }
}
