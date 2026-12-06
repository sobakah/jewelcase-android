package io.github.sobakah.jewelcase.mobile.ui.covers

import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The embedded covers' small copies (a stand-in shrink: the JVM has no BitmapFactory). */
class CoverThumbnailsTest {
    private val folder = Files.createTempDirectory("thumbnails").toFile().apply { deleteOnExit() }
    private val shrunk = mutableListOf<Int>()
    private val thumbnails = CoverThumbnails(folder) { picture, size ->
        shrunk += size
        if (picture.contentEquals(NOT_A_PICTURE)) null else "small ${picture.decodeToString()}".toByteArray()
    }

    @Test
    fun aCoverIsReadFromItsSongOnceAndThenFromItsCopy() {
        var reads = 0
        val song = {
            reads++
            "cover".toByteArray()
        }
        assertArrayEquals("small cover".toByteArray(), thumbnails.thumbnail("e:doc:a", song))
        // The next start: a new object on the same folder.
        val again = CoverThumbnails(folder) { _, _ -> error("not shrunk again") }
        assertArrayEquals("small cover".toByteArray(), again.thumbnail("e:doc:a", song))
        assertEquals(1, reads)
        assertEquals(listOf(CoverThumbnails.SIZE), shrunk)
        assertEquals(1, thumbnails.usage().first)
        assertTrue(folder.listFiles()!!.none { it.name.endsWith(".part") })
    }

    @Test
    fun forgottenAndClearedCopiesAreMadeAgain() {
        thumbnails.thumbnail("e:doc:a") { "a".toByteArray() }
        thumbnails.thumbnail("e:doc:b") { "b".toByteArray() }
        assertEquals(2 to "small a".length.toLong() + "small b".length, thumbnails.usage())
        thumbnails.forget(listOf("e:doc:a"))
        assertEquals(1, thumbnails.usage().first)
        assertArrayEquals("small a2".toByteArray(), thumbnails.thumbnail("e:doc:a") { "a2".toByteArray() })
        thumbnails.clear()
        assertEquals(0 to 0L, thumbnails.usage())
    }

    @Test
    fun whatCantBeShrunkIsShownAsItIsAndNotKept() {
        assertArrayEquals(NOT_A_PICTURE, thumbnails.thumbnail("e:doc:x") { NOT_A_PICTURE })
        assertNull(thumbnails.thumbnail("e:doc:none") { null })
        assertEquals(0, thumbnails.usage().first)
    }

    @Test
    fun onlyPicturesAskedForAtAThumbnailsSizeUseIt() {
        assertTrue(CoverThumbnails.fits(300, 300))
        assertTrue(CoverThumbnails.fits(CoverThumbnails.SIZE, CoverThumbnails.SIZE))
        assertFalse(CoverThumbnails.fits(1000, 1000))
        assertFalse(CoverThumbnails.fits(null, 300))
    }

    private companion object {
        val NOT_A_PICTURE = byteArrayOf(0, 1, 2)
    }
}
