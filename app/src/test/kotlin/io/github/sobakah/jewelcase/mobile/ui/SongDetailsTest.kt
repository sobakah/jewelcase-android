package io.github.sobakah.jewelcase.mobile.ui

import androidx.compose.runtime.saveable.SaverScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which details a song's ⋮ shows, and the song kept while Details is open. */
class SongDetailsTest {
    private val stream = SongDetails.Stream(
        "Song",
        listOf("Artist"),
        "Album",
        60_000,
        null,
        "spotify:track:s",
        emptyList(),
        emptyList()
    )

    @Test
    fun aFileThatIsGoneShowsTheSpotifySong() = runBlocking {
        // A search found the file, a rescan removed it since: the Spotify song's details.
        val song = SongRef("Song", trackId = 7, spotifyUri = "spotify:track:s")
        assertEquals(stream, loadSongDetails(song, file = { null }, stream = { stream }))
        // Neither: nothing.
        assertNull(loadSongDetails(SongRef("Song", trackId = 7), file = { null }, stream = { stream }))
    }

    @Test
    fun theSongSurvivesTheActivitysRestart() {
        val song = SongRef("Song", 7, "spotify:track:s", "Artist", "al", "ar", "Album", 60_000)
        val scope = SaverScope { true }
        val saved = with(SongRefSaver) { scope.save(song) }!!
        assertEquals(song, SongRefSaver.restore(saved))
        // Details closed: nothing is kept, so it stays closed.
        assertNull(with(SongRefSaver) { scope.save(null) })
    }
}
