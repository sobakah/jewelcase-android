package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.NamedSong
import io.github.sobakah.jewelcase.mobile.library.db.creditedTo
import io.github.sobakah.jewelcase.mobile.library.db.loggedArtists
import io.github.sobakah.jewelcase.mobile.library.db.songsAgain
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyException
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySong
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pictures missing where plays are shown, and plays whose song got a new ID. */
class PlayPicturesTest {
    /** The log's Spotify songs and their images; [known]: what the phone has elsewhere. */
    private class Store(vararg uris: String) : PlayPictureStore {
        val images = uris.associateWith { null as String? }.toMutableMap()
        val known = mutableMapOf<String, String>()

        override suspend fun fillKnownImages() = images.keys.forEach { uri -> images[uri] = images[uri] ?: known[uri] }

        val misses = mutableSetOf<String>()
        val artists = mutableMapOf<String, String?>()

        override suspend fun withoutImage(uris: List<String>) = uris.filter { images[it] == null && it !in misses }

        override suspend fun withoutPicture(artist: String) = artist !in artists

        override suspend fun setArtist(name: String, imageUrl: String?) {
            artists[name] = imageUrl
        }

        override suspend fun setSong(uri: String, imageUrl: String?, durationMs: Long) {
            images[uri] = imageUrl
            if (imageUrl == null) misses += uri
        }
    }

    private fun track(id: String) = "spotify:track:$id"

    private fun song(id: String, image: String?) =
        SpotifySong(track(id), id, listOf("A"), null, 1000, null, image, isLocal = false, isPlayable = true)

    private val askedSongs = mutableListOf<String>()
    private val askedArtists = mutableListOf<String>()
    private var connected = true
    private var online = true
    private var failure: IOException? = null

    private fun pictures(store: Store) = PlayPictures(
        store,
        connected = { connected },
        song = {
            askedSongs += it
            failure?.let { e -> throw e }
            song(it, if (it == "bare") null else "image-$it")
        },
        artist = {
            failure?.let { e -> throw e }
            askedArtists += it
            if (it == "Nobody") null else "picture-$it"
        },
        online = { online }
    )

    @Test
    fun whatThePhoneKnowsComesFirstAndSpotifyIsAskedOnceForTheRest() = runBlocking {
        val store = Store(track("a"), track("b"), track("bare"))
        store.known[track("a")] = "kept"
        val pictures = pictures(store)
        val shown = listOf(track("a"), track("b"), track("bare"), track("b"), "spotify:local:x")
        pictures.songs(shown)
        assertEquals("kept", store.images[track("a")])
        assertEquals("image-b", store.images[track("b")])
        pictures.songs(shown)
        assertEquals(listOf("b", "bare"), askedSongs)
        pictures(store).songs(shown)
        assertEquals("a miss holds after a restart too", listOf("b", "bare"), askedSongs)
    }

    @Test
    fun withoutAConnectionItIsAskedNextTimeButNotForASongThatsGone() = runBlocking {
        val store = Store(track("a"), track("b"))
        val pictures = pictures(store)
        failure = IOException("offline")
        pictures.songs(listOf(track("a"), track("b")))
        assertEquals("the others wouldn't work either", listOf("a"), askedSongs)

        failure = SpotifyException.Status(404, null)
        pictures.songs(listOf(track("a"), track("b")))
        assertEquals(listOf("a", "a", "b"), askedSongs)
        failure = null
        pictures(store).songs(listOf(track("a"), track("b")))
        assertEquals(listOf("a", "a", "b"), askedSongs)
    }

    @Test
    fun whatSpotifyRefusesIsNotAskedAgainWhileTheAppRuns() = runBlocking {
        val store = Store(track("a"))
        val pictures = pictures(store)
        failure = SpotifyException.Status(403, null)
        pictures.songs(listOf(track("a")))
        pictures.songs(listOf(track("a")))
        assertEquals(listOf("a"), askedSongs)
        assertEquals("not kept as a song without an image", emptySet<String>(), store.misses)
    }

    @Test
    fun artistsAreSearchedOnceAlsoThoseWithoutAPicture() = runBlocking {
        val store = Store()
        pictures(store).artists(listOf("Arca", "Nobody"))
        assertEquals(mapOf("Arca" to "picture-Arca", "Nobody" to null), store.artists)
        pictures(store).artists(listOf("Arca", "Nobody"))
        assertEquals(listOf("Arca", "Nobody"), askedArtists)
    }

    @Test
    fun nothingIsAskedWithoutSpotifyOrOnceThePageIsLeftAndArtistsOnlyOnline() = runBlocking {
        val pictures = pictures(Store(track("a")))
        pictures.songs(listOf(track("a")), shown = { false })
        connected = false
        pictures.songs(listOf(track("a")))
        pictures.artists(listOf("Arca"))
        connected = true
        online = false
        pictures.artists(listOf("Arca"))
        assertEquals(emptyList<String>(), askedSongs + askedArtists)
        online = true
        pictures.artists(listOf("Arca", "Arca"))
        assertEquals(listOf("Arca"), askedArtists)
    }

    @Test
    fun playsFollowASongThatCameBackOnItsOwnAlbumFirst() {
        val library = listOf(
            NamedSong(10, "Élan", "Adele", "C"),
            NamedSong(11, "Élan", "Adele", "B"),
            NamedSong(12, "Élan", "Someone Else", "B")
        )
        val lost = listOf(
            NamedSong(1, "ÉLAN", "adele", "b"),
            NamedSong(2, "Hello", "Adele", null),
            NamedSong(3, "Hello", "Adele", "B"),
            // Without an album, and two of that name: neither.
            NamedSong(4, "Élan", "Adele", null)
        )
        val hello = NamedSong(13, "Hello", "Adele", "25")
        assertEquals(mapOf(11L to listOf(1L), 13L to listOf(2L)), songsAgain(lost, library + hello))
    }

    /** A gone song's plays went to the first song of that title and artist on any album. */
    @Test
    fun playsDontGoToAnotherAlbumsSongOfThatName() {
        val library = listOf(NamedSong(10, "Intro", "Adele", "C"))
        val lost = listOf(NamedSong(1, "Intro", "Adele", "B"))
        assertEquals(emptyMap<Long, List<Long>>(), songsAgain(lost, library))
    }

    @Test
    fun anAlbumsCreditStartsWithTheWholeArtist() {
        assertTrue(creditedTo("Björk\u001fArca", "björk"))
        assertTrue(creditedTo("Björk, Arca", "Björk, Arca"))
        assertFalse("a part of a name", creditedTo("Björk", "Bj"))
        assertFalse("the guest", creditedTo("Björk, Arca", "Arca"))
    }

    @Test
    fun aLoggedSongsFirstArtistStaysWhole() {
        assertEquals(listOf("Tyler, The Creator"), loggedArtists("Tyler, The Creator", "Tyler, The Creator"))
        assertEquals(
            listOf("Tyler, The Creator", "Kali Uchis"),
            loggedArtists("Tyler, The Creator, Kali Uchis", "Tyler, The Creator")
        )
        // Another device's play may name the album's artist.
        assertEquals(listOf("RM", "Youjeen"), loggedArtists("RM, Youjeen", "Various Artists"))
        assertEquals(listOf("RM", "Youjeen"), loggedArtists("RM, Youjeen", null))
        assertEquals(emptyList<String>(), loggedArtists(null, "RM"))
    }
}
