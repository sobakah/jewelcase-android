package io.github.sobakah.jewelcase.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.db.ArtistAboutEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistPictureEntity
import io.github.sobakah.jewelcase.mobile.library.db.AutoRomanizedEntity
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.OnlineLyricsEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumSongsEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyTrackLinksEntity
import io.github.sobakah.jewelcase.mobile.ui.covers.shrinkPicture
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

    @Test
    fun clearingSpotifyKeepsSavedAlbumsAndFollowedArtists() = runBlocking {
        shelf.replaceSaved(listOf(album("s", 0)))
        shelf.upsertAlbums(listOf(album("r", null)))
        shelf.upsertArtists(
            listOf(SpotifyArtistEntity("x", "IVE", null, emptyList(), 0, releasesReadAt = 5, releasesTotal = 1))
        )
        shelf.insertReleases(listOf(SpotifyArtistReleaseEntity("x", 0, "r")))
        shelf.saveAlbumSongs(SpotifyAlbumSongsEntity("r", "[]", 5))
        shelf.saveTrackLinks(SpotifyTrackLinksEntity("t", "r", "[]"))
        assertEquals(3, kept.spotifyCount())

        kept.clearSpotify()
        assertEquals(0, kept.spotifyCount())
        assertNull(shelf.albumSongs("r"))
        assertNull(shelf.trackLinks("t"))
        assertEquals(listOf("s"), shelf.savedAlbums().first().map { it.id })
        val artist = shelf.followedArtists().first().single()
        // Followed still; its releases are read again when its page opens.
        assertEquals("x" to null, artist.id to artist.releasesReadAt)
    }

    @Test
    fun clearingPicturesKeepsTheChosenOnesAndTheOtherKindsClearAll() = runBlocking {
        val library = db.dao()
        library.savePicture(ArtistPictureEntity("name:a", "https://deezer/a", "deezer", 1))
        library.savePicture(ArtistPictureEntity("name:b", null, null, 1))
        library.savePicture(ArtistPictureEntity("name:c", "content://photo", "own", 1, pinned = true))
        assertEquals(2, kept.pictureCount())
        kept.clearPictures()
        assertEquals(0, kept.pictureCount())
        assertEquals("content://photo", library.pictureEntryNow("name:c")?.url)

        db.spotifyDao().saveOnlineLyrics(OnlineLyricsEntity("spotify:track:t", 1, false, null, null, false))
        library.saveAbout(ArtistAboutEntity("name:a", null, null, null, null, null, null, "en", 1))
        kept.saveRomanized(AutoRomanizedEntity("k", "[\"a\"]", 1))
        assertEquals(listOf(1, 1, 1), listOf(kept.lyricsCount(), kept.aboutCount(), kept.romanizedCount()))
        assertEquals("[\"a\"]", kept.romanized("k")?.lines)
        kept.clearLyrics()
        kept.clearAbout()
        kept.clearRomanized()
        assertEquals(listOf(0, 0, 0), listOf(kept.lyricsCount(), kept.aboutCount(), kept.romanizedCount()))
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
}
