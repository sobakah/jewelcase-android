package io.github.sobakah.jewelcase.mobile.playback

import androidx.media3.common.MediaItem
import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import io.github.sobakah.jewelcase.mobile.library.db.libraryTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

/** Jewelcase's rule for a play: half of the song, or 30 s, whichever comes first. */
class PlayLogTest {
    @Test
    fun aSongCountsAfterHalfOfItOrThirtySeconds() {
        // A 3-minute song: 30 s.
        assertEquals(false, PlayLog.counts(29_999, 180_000))
        assertEquals(true, PlayLog.counts(30_000, 180_000))
        // A 40-second song: half of it.
        assertEquals(true, PlayLog.counts(20_000, 40_000))
        assertEquals(false, PlayLog.counts(19_000, 40_000))
        // Length unknown: any time played; nothing played: no.
        assertEquals(true, PlayLog.counts(1, 0))
        assertEquals(false, PlayLog.counts(0, 0))
        // Never more than the song's length.
        assertEquals(180_000L, PlayLog.msPlayed(181_500, 180_000))
        assertEquals(5_000L, PlayLog.msPlayed(5_000, 0))
    }

    private fun track(id: Long, title: String?, durationMs: Long) = libraryTrack(id, title = title).copy(
        artist = "RM, Youjeen",
        artists = listOf("RM", "Youjeen"),
        album = "Indigo",
        albumArtist = "RM",
        genres = listOf("K-Pop", "Hip-Hop"),
        durationMs = durationMs
    )

    /** Recently Played is the queue's, not the statistics': it goes on with them off. */
    @Test
    fun aSongPlayedLongEnoughIsRememberedWithoutTheStatistics() {
        val saved = mutableListOf<PlayLogEntity>()
        val remembered = mutableListOf<Long?>()
        val log = PlayLog(
            CoroutineScope(Dispatchers.Unconfined),
            enabled = { false },
            track = { track(it, "Wild Flower", 180_000) },
            save = { saved += it },
            remember = { remembered += it.localTrackId }
        )
        log.left(MediaItem.Builder().setMediaId(MediaIds.track(5, null)).build(), 30_000)
        log.left(MediaItem.Builder().setMediaId(MediaIds.track(6, null)).build(), 29_000)
        assertEquals(listOf(5L), remembered)
        assertEquals(emptyList<PlayLogEntity>(), saved)
    }

    @Test
    fun aLibrarySongIsLoggedWithItsTagsAndOnlyWhenOn() {
        val saved = mutableListOf<PlayLogEntity>()
        var on = true
        val log = PlayLog(
            CoroutineScope(Dispatchers.Unconfined),
            enabled = { on },
            track = { if (it == 5L) track(5, "Wild Flower", 180_000) else null },
            save = { saved += it },
            clock = { 1_700_000_000_000 }
        )
        val item = MediaItem.Builder().setMediaId(MediaIds.track(5, "album:x")).build()
        log.left(item, 200_000)
        log.left(item, 10_000)
        on = false
        log.left(item, 100_000)
        val entry = saved.single()
        assertEquals("Wild Flower", entry.title)
        assertEquals(180_000L, entry.msPlayed)
        assertEquals(1_700_000_000L, entry.played)
        assertEquals("K-Pop", entry.genre)
        assertEquals("RM", entry.albumArtist)
        assertEquals(5L, entry.trackId)
        assertEquals(listOf("RM", "Youjeen"), entry.artists)
    }
}
