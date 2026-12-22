package io.github.sobakah.jewelcase.mobile

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.OwnArtistPictures
import io.github.sobakah.jewelcase.mobile.library.PlaylistCovers
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A playlist's own cover: a picked picture scaled down into the app's folder; old ones pruned. */
@RunWith(AndroidJUnit4::class)
class PlaylistCoversTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "covers-test").apply { deleteRecursively() }
    private val covers = PlaylistCovers(dir, context.contentResolver)

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    private fun picture(width: Int, height: Int): Uri {
        val file = File(context.cacheDir, "picture-${width}x$height.png")
        file.outputStream().use {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        return Uri.fromFile(file)
    }

    @Test
    fun aLargePictureIsScaledToAtMost640AndOldCoversArePruned() = runBlocking {
        val first = covers.make(3, picture(2000, 1000), at = 10)
        assertEquals("3-10.jpg", first)
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(File(dir, first).path, size)
        assertEquals(640 to 320, size.outWidth to size.outHeight)

        val second = covers.make(3, picture(100, 100), at = 20)
        // Later: the first is old enough to go.
        covers.prune(listOf(second), now = System.currentTimeMillis() + PlaylistCovers.FRESH_MS + 1)
        assertFalse(File(dir, first).exists())
        assertTrue(File(dir, second).exists())
        assertEquals(Uri.fromFile(File(dir, second)).toString(), covers.uri(second))
    }

    @Test
    fun aCoverJustMadeIsKeptByAPruneBeforeItsPlaylistHasIt() = runBlocking {
        // The sync's prune can come between making the cover and saving it with the playlist.
        val made = covers.make(4, picture(100, 100), at = 30)
        covers.prune(emptyList())
        assertTrue(File(dir, made).exists())
    }

    @Test
    fun aLongThinPictureGivesACoverAtLeastAPixelHigh() = runBlocking {
        val made = covers.make(5, picture(3000, 2), at = 40)
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(File(dir, made).path, size)
        assertEquals(640 to 1, size.outWidth to size.outHeight)
        assertTrue(covers.forSpotify(picture(1, 3000)).isNotEmpty())
    }

    @Test
    fun aLongThinPhotoBecomesAnArtistsPicture() = runBlocking {
        // Its shorter side came out as 0, which Android refuses with a crash.
        val own = OwnArtistPictures(object : ContextWrapper(context) {
            override fun getFilesDir() = dir
        })
        val kept = own.save("name:x", picture(3000, 2)).toUri()
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(kept.path, size)
        assertEquals(1200 to 1, size.outWidth to size.outHeight)
        own.delete("name:x")
        assertFalse(File(kept.path!!).exists())
    }
}
