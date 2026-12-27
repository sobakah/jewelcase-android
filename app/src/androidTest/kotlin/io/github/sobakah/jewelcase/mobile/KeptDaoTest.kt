package io.github.sobakah.jewelcase.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.RoomPlayPictureStore
import io.github.sobakah.jewelcase.mobile.library.db.ArtistAboutEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistPictureEntity
import io.github.sobakah.jewelcase.mobile.library.db.AutoRomanizedEntity
import io.github.sobakah.jewelcase.mobile.library.db.DeezerArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.DeezerPopularEntity
import io.github.sobakah.jewelcase.mobile.library.db.DeezerSpotifyMatchEntity
import io.github.sobakah.jewelcase.mobile.library.db.KeptRows
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.OnlineLyricsEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlayArtistFoundEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlaySongFoundEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumSongsEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyTrackLinksEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyVersionEntity
import io.github.sobakah.jewelcase.mobile.ui.covers.shrinkPicture
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Settings → *Kept on This Phone* on a real (in-memory) SQLite: what's cleared, and what stays. */
@RunWith(AndroidJUnit4::class)
class KeptDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        LibraryDatabase::class.java
    ).build()
    private val kept = db.keptDao()
    private val shelf = db.shelfDao()

    @After
    fun close() = db.close()

    private fun album(id: String, saved: Int?) = SpotifyAlbumEntity(
        id = id, name = "Album $id", artists = listOf("X"), artistIds = listOf("x"), year = 2024, albumType = "album",
        trackCount = 10, imageUrl = null, largeImageUrl = null, upc = null, savedPosition = saved, inLibrary = false
    )

    private val all = Long.MAX_VALUE

    @Test
    fun clearingSpotifyKeepsSavedAlbumsAndFollowedArtists() = runBlocking {
        shelf.replaceSaved(listOf(album("s", 0)))
        shelf.upsertAlbums(listOf(album("r", null)))
        shelf.upsertArtists(
            listOf(SpotifyArtistEntity("x", "IVE", null, emptyList(), 0, releasesReadAt = 5, releasesTotal = 1))
        )
        shelf.insertReleases(listOf(SpotifyArtistReleaseEntity("x", 0, "r")))
        shelf.saveAlbumSongs(SpotifyAlbumSongsEntity("r", "[]", 5))
        shelf.saveTrackLinks(SpotifyTrackLinksEntity("t", "r", "[]", keptAt = 5))
        db.statsDao().saveFound(PlaySongFoundEntity("u", "i", 1, keptAt = 5))
        db.statsDao().saveFound(PlayArtistFoundEntity("A", null, keptAt = 50))
        assertEquals(KeptRows(2, 3), kept.playPictures(all))
        assertEquals(KeptRows(1, 2), kept.playPictures(50))
        assertEquals(
            listOf(1, 1, 1),
            listOf(kept.albumSongs(all), kept.trackLinks(all), kept.releases(all)).map {
                it.count
            }
        )
        // The text's bytes: "r" + "[]", "t" + "r" + "[]", "x" + "r" + 4.
        assertEquals(
            listOf(3L, 4L, 6L),
            listOf(kept.albumSongs(all), kept.trackLinks(all), kept.releases(all)).map {
                it.bytes
            }
        )

        kept.clearSpotify(all)
        assertEquals(
            listOf(0, 0, 0),
            listOf(kept.albumSongs(all), kept.trackLinks(all), kept.releases(all)).map {
                it.count
            }
        )
        assertEquals(KeptRows(0, 0), kept.playPictures(all))
        assertNull(shelf.albumSongs("r"))
        assertNull(shelf.trackLinks("t"))
        assertEquals(listOf("s"), shelf.savedAlbums().first().map { it.id })
        val artist = shelf.followedArtists().first().single()
        // Followed still; its releases are read again when its page opens.
        assertEquals("x" to null, artist.id to artist.releasesReadAt)
    }

    @Test
    fun onlyWhatWasKeptBeforeTheTimeIsCleared() = runBlocking {
        shelf.upsertAlbums(listOf(album("old", null), album("new", null)))
        shelf.upsertArtists(
            listOf(
                SpotifyArtistEntity("o", "Old", null, emptyList(), null, releasesReadAt = 10, releasesTotal = 1),
                SpotifyArtistEntity("n", "New", null, emptyList(), null, releasesReadAt = 100, releasesTotal = 1)
            )
        )
        shelf.insertReleases(
            listOf(SpotifyArtistReleaseEntity("o", 0, "old"), SpotifyArtistReleaseEntity("n", 0, "new"))
        )
        shelf.saveAlbumSongs(SpotifyAlbumSongsEntity("old", "[]", 10))
        shelf.saveAlbumSongs(SpotifyAlbumSongsEntity("new", "[]", 100))
        shelf.saveTrackLinks(SpotifyTrackLinksEntity("before", null, "[]"))
        shelf.saveTrackLinks(SpotifyTrackLinksEntity("t", null, "[]", keptAt = 100))
        val library = db.dao()
        library.savePicture(ArtistPictureEntity("name:old", null, null, 10))
        library.savePicture(ArtistPictureEntity("name:new", null, null, 100))
        db.spotifyDao().saveOnlineLyrics(OnlineLyricsEntity("spotify:track:old", 10, false, null, null, false))
        db.spotifyDao().saveOnlineLyrics(OnlineLyricsEntity("spotify:track:new", 100, false, null, null, false))
        library.saveAbout(ArtistAboutEntity("name:old", null, null, null, null, null, null, "en", 10))
        library.saveAbout(ArtistAboutEntity("name:new", null, null, null, null, null, null, "en", 100))
        kept.saveRomanized(AutoRomanizedEntity("old", null, 10))
        kept.saveRomanized(AutoRomanizedEntity("new", null, 100))

        assertEquals(1, kept.releases(50).count)
        kept.clearSpotify(50)
        kept.clearPictures(50)
        kept.clearLyrics(50)
        kept.clearAbout(50)
        kept.clearRomanized(50)

        assertEquals(listOf("new"), shelf.releases("n").first().map { it.id })
        assertEquals(0, shelf.releaseCount("o"))
        assertNull(shelf.artistNow("o")?.releasesReadAt)
        assertEquals(100L, shelf.artistNow("n")?.releasesReadAt)
        assertNull(shelf.albumSongs("old"))
        assertEquals(100L, shelf.albumSongs("new")?.readAt)
        // Kept before version 21: no time, so older than any.
        assertNull(shelf.trackLinks("before"))
        assertEquals(100L, shelf.trackLinks("t")?.keptAt)
        for (rows in listOf(kept.pictures(all), kept.lyrics(all), kept.about(all), kept.romanizedRows(all))) {
            assertEquals(1, rows.count)
        }
        assertEquals("new", kept.romanized("new")?.key)
    }

    @Test
    fun clearingPicturesKeepsTheChosenOnesAndTheOtherKindsClearAll() = runBlocking {
        val library = db.dao()
        library.savePicture(ArtistPictureEntity("name:a", "https://deezer/a", "deezer", 1))
        library.savePicture(ArtistPictureEntity("name:b", null, null, 1))
        library.savePicture(ArtistPictureEntity("name:c", "content://photo", "own", 1, pinned = true))
        assertEquals(2, kept.pictures(all).count)
        kept.clearPictures(all)
        assertEquals(0, kept.pictures(all).count)
        assertEquals("content://photo", library.pictureEntryNow("name:c")?.url)

        db.spotifyDao().saveOnlineLyrics(OnlineLyricsEntity("spotify:track:t", 1, false, null, null, false))
        library.saveAbout(ArtistAboutEntity("name:a", null, null, null, null, null, null, "en", 1))
        kept.saveRomanized(AutoRomanizedEntity("k", "[\"a\"]", 1))
        assertEquals(
            listOf(1, 1, 1),
            listOf(kept.lyrics(all), kept.about(all), kept.romanizedRows(all)).map {
                it.count
            }
        )
        assertEquals("[\"a\"]", kept.romanized("k")?.lines)
        kept.clearLyrics(all)
        kept.clearAbout(all)
        kept.clearRomanized(all)
        assertEquals(
            listOf(0, 0, 0),
            listOf(kept.lyrics(all), kept.about(all), kept.romanizedRows(all)).map {
                it.count
            }
        )
    }

    @Test
    fun aLargeCoverIsShrunkToTheCopysSizeAndASmallOneLeftAsItIs() {
        fun png(width: Int, height: Int) = ByteArrayOutputStream().use { out ->
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        val small = shrinkPicture(png(2000, 1500), 600)!!
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(small, 0, small.size, bounds)
        assertEquals(600 to 450, bounds.outWidth to bounds.outHeight)
        assertEquals("image/jpeg", bounds.outMimeType)

        val tiny = png(32, 32)
        assertSame(tiny, shrinkPicture(tiny, 600))
        assertNull(shrinkPicture(byteArrayOf(1, 2, 3), 600))
    }

    @Test
    fun albumsNothingLeadsToGoAndOfSuchArtistsOnlyTheNameStays() = runBlocking {
        shelf.replaceSaved(listOf(album("saved", 0)))
        shelf.upsertAlbums(listOf(album("release", null), album("opened", null), album("old", null)))
        val followed = SpotifyArtistEntity("followed", "F", "f.jpg", listOf("pop"), 0)
        val new = SpotifyArtistEntity("n", "New", "n.jpg", listOf("pop"), null, releasesReadAt = 100, releasesTotal = 1)
        val joint = "Earth, Wind & Fire"
        shelf.replaceFollowed(listOf(followed))
        shelf.upsertArtists(
            listOf(
                new,
                SpotifyArtistEntity("o", joint, "o.jpg", listOf("funk", "soul"), null, 10, releasesTotal = 1)
            )
        )
        shelf.insertReleases(
            listOf(SpotifyArtistReleaseEntity("n", 0, "release"), SpotifyArtistReleaseEntity("o", 0, "old"))
        )
        shelf.saveAlbumSongs(SpotifyAlbumSongsEntity("opened", "[]", 100))
        kept.clearSpotify(50)
        assertEquals(
            listOf("opened", "release", "saved"),
            listOf("saved", "release", "opened", "old").filter { shelf.albumNow(it) != null }.sorted()
        )
        assertEquals(listOf(followed, new), listOf("followed", "n").map { shelf.artistNow(it) })
        assertEquals(SpotifyArtistEntity("o", joint, null, emptyList(), null), shelf.artistNow("o"))
        // The statistics keep the joint name whole by it.
        assertTrue(joint in db.statsDao().artistNames())
    }

    /** The statistics took an artist known by name for one with a picture, and never looked for it. */
    @Test
    fun aClearedPictureIsLookedForAgainAndItsReturnIsNoticed() = runBlocking {
        val store = RoomPlayPictureStore(db.statsDao(), shelf)
        val artist = SpotifyArtistEntity("o", "Old", "o.jpg", listOf("pop"), null)
        shelf.upsertArtists(listOf(artist))
        assertFalse(store.withoutPicture("Old"))
        kept.clearSpotify(all)
        assertTrue(store.withoutPicture("Old"))
        val before = db.statsDao().pictures().first()
        shelf.upsertArtists(listOf(artist))
        assertEquals(before + 1, db.statsDao().pictures().first())
    }

    @Test
    fun songsSpotifyVersionsAreClearedByAge() = runBlocking {
        val spotify = db.spotifyDao()
        fun version(id: Long, at: Long) =
            SpotifyVersionEntity(id, "spotify:track:$id", true, "t", listOf("a"), null, 1000, null, at)
        spotify.saveVersion(version(1, 10))
        spotify.saveVersion(version(2, 100))
        assertEquals(1, kept.versions(50).count)
        kept.clearSpotify(50)
        assertEquals(listOf(2L), listOf(1L, 2L).filter { spotify.version(it) != null })
    }

    @Test
    fun popularSongsAreKeptOncePerArtistAndClearedByAge() = runBlocking {
        val popular = db.popularDao()
        fun match(id: Long, title: String, at: Long) =
            DeezerSpotifyMatchEntity(id, "u$id", title, listOf("A"), null, 1_000, null, keptAt = at)
        popular.saveDeezerArtist(DeezerArtistEntity("name:a", null, 1))
        popular.saveDeezerArtist(DeezerArtistEntity("name:a", 7, 5))
        popular.saveTop(DeezerPopularEntity(7, "[]", 5))
        popular.saveTop(DeezerPopularEntity(8, "[1]", 50))
        listOf(match(1, "Old", 5), match(1, "Yun", 5), match(2, "New", 50)).forEach { popular.saveMatch(it) }
        assertEquals(7L, popular.deezerArtist("name:a")?.deezerId)
        assertEquals(listOf("Yun"), popular.matches(listOf(1, 3)).map { it.title })
        assertEquals(listOf(2, 1), listOf(all, 50L).map { kept.popular(it).count })
        assertEquals(listOf(2, 1), listOf(all, 50L).map { kept.popularMatches(it).count })

        kept.clearPopular(50)
        kept.deletePopularMatches(50)
        assertNull(popular.deezerArtist("name:a"))
        assertEquals(listOf(null, "[1]"), listOf(popular.top(7), popular.top(8)).map { it?.songs })
        assertEquals(listOf(2L), popular.matches(listOf(1, 2)).map { it.deezerSongId })
    }
}
