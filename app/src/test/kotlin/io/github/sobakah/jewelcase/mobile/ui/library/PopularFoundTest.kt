package io.github.sobakah.jewelcase.mobile.ui.library

import io.github.sobakah.jewelcase.mobile.library.DeezerSong
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import java.io.IOException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** *Play All Popular Songs*: Deezer's songs that follow the one tapped. */
class PopularFoundTest {
    private fun entry(id: Long, trackId: Long? = null) =
        PopularState.DeezerEntry(DeezerSong(id, "Song $id", "Artist", null, 60_000, null), trackId, null)

    private fun stream(id: Long) = QueueSong.Stream("spotify:track:$id", "Song $id", emptyList(), null, 60_000, null)

    @Test
    fun songsFollowInOrderWithoutThoseNotFound() = runBlocking {
        val songs = found(listOf(entry(1), entry(2, trackId = 20), entry(3), entry(4))) {
            if (it.song.id == 3L) null else stream(it.song.id)
        }
        assertEquals(listOf(stream(1), QueueSong.Library(20), stream(4)), songs.toList())
    }

    @Test
    fun onceSpotifyCantBeAskedOnlyKnownSongsFollow() = runBlocking {
        val asked = mutableListOf<Long>()
        val songs = found(listOf(entry(1), entry(2), entry(3), entry(4, trackId = 40), entry(5))) {
            asked += it.song.id
            if (it.song.id == 2L) throw IOException("wait")
            stream(it.song.id)
        }
        assertEquals(listOf(stream(1), QueueSong.Library(40)), songs.toList())
        assertEquals(listOf(1L, 2L), asked)
    }
}
