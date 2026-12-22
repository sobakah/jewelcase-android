package io.github.sobakah.jewelcase.mobile

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.settings.NasSettings
import io.github.sobakah.jewelcase.mobile.settings.PopularTap
import io.github.sobakah.jewelcase.mobile.settings.Settings
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A setting's flow emits its own changes only: the playback service reshuffles the queue when
 * *Shuffle Whole Albums* emits, and leaving the app writes the desktop sync's time (seen on the
 * phone: the queue reshuffled each time the app was left).
 */
@RunWith(AndroidJUnit4::class)
class SettingsFlowTest {
    @Test
    fun anotherSettingsWriteDoesntRepeatThisOne() = runBlocking {
        val settings = freshSettings()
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
    }

    /** Settings on a fresh store of their own (not the app's). */
    private fun freshSettings(): Settings {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "settings-test-${System.nanoTime()}.preferences_pb")
        val store = PreferenceDataStoreFactory.create(produceFile = { file })
        return Settings(store)
    }

    @Test
    fun theSyncIsReadyWithAFolderOrThroughTheNas() = runBlocking {
        val settings = freshSettings()
        assertEquals(false, settings.syncReady.first())
        settings.setNas(NasSettings("https://nas.example", "me"))
        assertEquals(false, settings.syncReady.first())
        settings.setSyncThroughNas(true)
        assertEquals(true, settings.syncReady.first())
        settings.setNas(null)
        assertEquals(false, settings.syncReady.first())
        settings.setSyncFolder("content://folder")
        assertEquals(true, settings.syncReady.first())
    }

    @Test
    fun aDeviceIsSyncedOnceItIsSwitchedOn() = runBlocking {
        val settings = freshSettings()
        assertEquals(emptySet<String>(), settings.syncOn.first())
        settings.setSyncOn("desk", true)
        settings.setSyncOn("new", true)
        assertEquals(setOf("desk", "new"), settings.syncOn.first())
        settings.setSyncOn("new", false)
        assertEquals(setOf("desk"), settings.syncOn.first())
    }

    @Test
    fun aPopularSongKeepsTheQueueUnlessChosenOtherwise() = runBlocking {
        val settings = freshSettings()
        assertEquals(PopularTap.KeepQueue, settings.popularTap.first())
        settings.setPopularTap(PopularTap.NewQueue)
        assertEquals(PopularTap.NewQueue, settings.popularTap.first())
    }
}
