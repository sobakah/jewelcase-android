package io.github.sobakah.jewelcase.mobile

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The play log's queries on a real (in-memory) SQLite (CONCEPT.md §6.3). */
@RunWith(AndroidJUnit4::class)
class StatsDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        LibraryDatabase::class.java
    ).build()
    private val stats = db.statsDao()

    @After
    fun close() = db.close()

    private fun play(at: Long, title: String) = PlayLogEntity(
        played = at, msPlayed = 30_000, durationMs = 180_000, trackId = null, spotifyUri = "spotify:track:$title",
        title = title, artist = "A", album = null, albumArtist = null, genre = null, imageUrl = null
    )

    @Test
    fun playsByPeriodOldestFirstAndDeleted() = runBlocking {
        assertNull(stats.firstPlay())
        stats.log(play(300, "c"))
        stats.log(play(100, "a"))
        stats.log(play(200, "b"))
        assertEquals(100L, stats.firstPlay())
        // From inclusive, to exclusive.
        assertEquals(listOf("a", "b"), stats.plays(100, 300).map { it.title })
        assertEquals(3, stats.count().first())
        stats.deleteAll()
        assertEquals(0, stats.count().first())
    }
}
