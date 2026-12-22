package io.github.sobakah.jewelcase.mobile.ui.covers

import io.github.sobakah.jewelcase.mobile.library.KeptAmount
import io.github.sobakah.jewelcase.mobile.library.KeptFiles
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The embedded covers' small copies (a stand-in shrink: the JVM has no BitmapFactory). */
class CoverThumbnailsTest {
    private val folder = Files.createTempDirectory("thumbnails").toFile()

    @After
    fun clean() {
        folder.deleteRecursively()
    }

    private val kept = KeptFiles { folder }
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
        assertEquals(1, kept.amount().count)
        assertTrue(folder.listFiles()!!.none { it.name.endsWith(".part") })
    }

    @Test
    fun forgottenAndClearedCopiesAreMadeAgain() {
        thumbnails.thumbnail("e:doc:a") { "a".toByteArray() }
        thumbnails.thumbnail("e:doc:b") { "b".toByteArray() }
        assertEquals(KeptAmount(2, "small a".length.toLong() + "small b".length), kept.amount())
        thumbnails.forget(listOf("e:doc:a"))
        assertEquals(1, kept.amount().count)
        assertArrayEquals("small a2".toByteArray(), thumbnails.thumbnail("e:doc:a") { "a2".toByteArray() })
        kept.clear()
        assertEquals(KeptAmount.NONE, kept.amount())
    }

    @Test
    fun whatCantBeShrunkIsShownAsItIsAndNotKept() {
        assertArrayEquals(NOT_A_PICTURE, thumbnails.thumbnail("e:doc:x") { NOT_A_PICTURE })
        assertNull(thumbnails.thumbnail("e:doc:none") { null })
        assertEquals(0, kept.amount().count)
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
