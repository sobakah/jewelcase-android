package io.github.sobakah.jewelcase.mobile.matching

import io.github.sobakah.jewelcase.mobile.library.db.MatchDecisionEntity
import io.github.sobakah.jewelcase.mobile.library.db.MatchSongRow
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemRow
import io.github.sobakah.jewelcase.mobile.library.db.RemoteSongRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyMatchEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Matching with the real Rust index (the host build, through JNA), and where songs play from. */
class MatcherTest {
    private class MemoryStore(val locals: List<MatchSongRow>, val remotes: List<RemoteSongRow>) : MatchStore {
        var matches: List<SpotifyMatchEntity>? = null

        override suspend fun matchSongs() = locals

        override suspend fun remoteSongs() = remotes

        override suspend fun replaceMatches(matches: List<SpotifyMatchEntity>) {
            this.matches = matches
        }
    }

    private fun local(
        id: Long,
        title: String,
        isrcs: List<String> = emptyList(),
        format: String = "FLAC",
        seconds: Long = 200
    ) = MatchSongRow(
        id,
        title,
        "TOMORROW X TOGETHER",
        "TOMORROW X TOGETHER",
        "The Album",
        seconds * 1000,
        isrcs,
        format
    )

    private fun remote(uri: String, title: String, artist: String = "TOMORROW X TOGETHER", isrc: String? = null) =
        RemoteSongRow("spotify:track:$uri", title, listOf(artist), "The Album", 201_000, isrc)

    @Test
    fun isrcsTitlesAndTheBetterCopy() = runBlocking {
        val store = MemoryStore(
            listOf(
                local(1, "0X1=LOVESONG (I Know I Love You)", format = "MPEG-4"),
                local(2, "0X1=LOVESONG (I Know I Love You)", format = "FLAC"),
                // Two ISRCs, Spotify's copy has the second; a title Spotify spells differently.
                local(3, "Sugar Rush Ride", isrcs = listOf("USA2P2200009", "USA2P2300001")),
                local(4, "Deja Vu")
            ),
            listOf(
                remote("a", "0X1=LOVESONG (I Know I Love You) (feat. Seori)"),
                remote("b", "Sugar Rush Ride - Remix", isrc = "usa2p2300001"),
                // "TXT" for "TOMORROW X TOGETHER": no aliases on the phone, so only Likely.
                remote("c", "Deja Vu", artist = "TXT"),
                remote("d", "Deja Vu (Inst.)"),
                remote("e", "Something Else")
            )
        )
        assertEquals(Matcher.Result(songs = 5, sure = 2, likely = 1), Matcher(store).run())
        assertEquals(
            listOf(
                SpotifyMatchEntity("spotify:track:a", 2, sure = true),
                SpotifyMatchEntity("spotify:track:b", 3, sure = true),
                SpotifyMatchEntity("spotify:track:c", 4, sure = false)
            ),
            store.matches
        )
    }

    @Test
    fun noSpotifySongsClearsTheMatches() = runBlocking {
        val store = MemoryStore(listOf(local(1, "Song")), emptyList())
        Matcher(store).run()
        assertEquals(emptyList<SpotifyMatchEntity>(), store.matches)
    }

    private fun row(
        decision: String? = null,
        sure: Boolean? = null,
        trackId: Long? = null,
        isLocal: Boolean = false,
        playable: Boolean = true
    ) = PlaylistItemRow(
        position = 0, uri = "spotify:track:x", title = "T", artists = listOf("A"), album = null, durationMs = 1,
        imageUrl = null, isLocal = isLocal, isPlayable = playable, decision = decision, matchSure = sure,
        trackId = trackId, trackTitle = null, trackArtist = null, trackAlbum = null, trackDurationMs = null,
        trackCoverKey = null, trackFormat = null, albumKey = null
    )

    @Test
    fun whereASongPlaysFrom() {
        assertEquals(Source.Library(5, chosen = false), Source.of(row(sure = true, trackId = 5)))
        assertEquals(Source.Likely(5), Source.of(row(sure = false, trackId = 5)))
        assertEquals(Source.Spotify(pinned = false), Source.of(row()))
        // The user's word wins over the match, both ways.
        assertEquals(
            Source.Library(7, chosen = true),
            Source.of(row(decision = MatchDecisionEntity.LIBRARY, sure = false, trackId = 7))
        )
        assertEquals(Source.Spotify(pinned = true), Source.of(row(decision = MatchDecisionEntity.SPOTIFY, sure = true)))
        // A chosen file that's gone (the query finds no track): it streams.
        assertEquals(Source.Spotify(pinned = false), Source.of(row(decision = MatchDecisionEntity.LIBRARY)))
        // Can't stream: a local file in the Spotify app, or not in the country.
        assertEquals(Source.Unavailable(pinned = false), Source.of(row(isLocal = true)))
        assertEquals(Source.Unavailable(pinned = false), Source.of(row(playable = false)))
        assertEquals(Source.Library(5, chosen = false), Source.of(row(sure = true, trackId = 5, isLocal = true)))
    }
}
