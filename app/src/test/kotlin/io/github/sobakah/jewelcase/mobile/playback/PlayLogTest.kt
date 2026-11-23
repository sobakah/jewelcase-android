package io.github.sobakah.jewelcase.mobile.playback

import androidx.media3.common.MediaItem
import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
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

    private fun track(id: Long, title: String?, durationMs: Long) = TrackEntity(
        id = id, relativePath = "A/B/01 One.flac", documentUri = "doc:$id", lastModified = 1, size = 1, added = 1,
        coverKey = null, title = title, artist = "RM (feat. Youjeen)", album = "Indigo", albumArtist = "RM",
        albumArtists = emptyList(), albumArtistSort = null, disc = 1, number = 1, year = 2022,
        genres = listOf("K-Pop", "Hip-Hop"), mbAlbumId = null, mbReleaseGroupId = null, mbAlbumArtistIds = emptyList(),
        releaseComment = null, releaseType = null, compilation = false, isrc = null, barcode = null,
        gainTrackDb = null, gainAlbumDb = null, peakTrack = null, peakAlbum = null, hasLyrics = false,
        lyricsSynced = false, hasCover = false, durationMs = durationMs, format = "FLAC", bitrate = null,
        sampleRate = null, bitDepth = null, channels = null
    )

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
    }
}
