package io.github.sobakah.jewelcase.mobile

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.settings.Settings
import io.github.sobakah.jewelcase.mobile.sync.SyncController
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The sync's failures end in its state, never in a crash. */
@RunWith(AndroidJUnit4::class)
class SyncControllerTest {
    @Test
    fun whateverTheFolderThrowsTheSyncFails() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        val file = File(context.cacheDir, "sync-test-${System.nanoTime()}.preferences_pb")
        val settings = Settings(PreferenceDataStoreFactory.create(produceFile = { file }))
        settings.setSyncThroughNas(true)
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        val sync = SyncController(context, scope, settings, db, nasFolder = { error("the provider's") })
        val ended = CompletableDeferred<SyncController.State>()
        sync.syncNow { ended.complete(it) }
        assertEquals(SyncController.State.Failed("the provider's"), withTimeout(10_000) { ended.await() })
        scope.cancel()
        db.close()
        file.delete()
        Unit
    }
}
