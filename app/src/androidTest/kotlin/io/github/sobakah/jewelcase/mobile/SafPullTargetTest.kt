package io.github.sobakah.jewelcase.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.nas.SafPullTarget
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** The one writer into the music folder (DESIGN.md §4.4), on a folder of the test's. */
@RunWith(AndroidJUnit4::class)
class SafPullTargetTest {
    private val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "pull-target")
    private val folder = FolderProvider.over(root)
    private val target = SafPullTarget(folder.resolver, folder.tree, root)

    @After
    fun clean() {
        root.deleteRecursively()
    }

    private fun download(path: String, text: String, append: Boolean = false) =
        target.openPart(path, append).use { it.write(text.toByteArray()) }

    /** Every file there is, hidden ones too, with its text. */
    private fun there() =
        root.walk().filter { it.isFile }.associate { it.relativeTo(root).invariantSeparatorsPath to it.readText() }

    @Test
    fun aFileIsHiddenUntilItIsWhole() {
        download("RM/Indigo/01 Yun.flac", "music")
        assertEquals(mapOf("RM/Indigo/.jcpull-01 Yun.flac" to "music"), there())
        assertEquals(emptySet<String>(), target.files().keys)
        assertNull(target.local("RM/Indigo/01 Yun.flac"))
        target.commit("RM/Indigo/01 Yun.flac")
        assertEquals(mapOf("RM/Indigo/01 Yun.flac" to "music"), there())
        assertEquals(5L, target.files().getValue("RM/Indigo/01 Yun.flac").size)
    }

    @Test
    fun aNewVersionTakesTheOldOnesPlaceAndName() {
        File(root, "Song.flac").writeText("old")
        File(root, "Other.flac").writeText("other")
        download("Song.flac", "new")
        assertEquals("the old one stays until then", "old", there()["Song.flac"])
        target.commit("Song.flac")
        assertEquals(mapOf("Song.flac" to "new", "Other.flac" to "other"), there())
    }

    @Test
    fun aDownloadGoesOnOrStartsOver() {
        download("Song.flac", "first ")
        assertEquals(6L, target.part("Song.flac")?.size)
        download("Song.flac", "half", append = true)
        assertEquals(10L, target.part("Song.flac")?.size)
        assertEquals("first half", there()[".jcpull-Song.flac"])
        download("Song.flac", "anew")
        assertEquals(mapOf(".jcpull-Song.flac" to "anew"), there())
    }

    @Test
    fun aRenameThatFailsIsSaidAndTheDownloadStays() {
        download("Song.flac", "music")
        folder.refusesRenames = true
        val failure = assertThrows(WordedException::class.java) { target.commit("Song.flac") }
        assertEquals(R.string.nas_error_not_written, failure.text)
        assertEquals(mapOf(".jcpull-Song.flac" to "music"), there())
        // The next run finds it whole.
        folder.refusesRenames = false
        target.commit("Song.flac")
        assertEquals(mapOf("Song.flac" to "music"), there())
    }

    /** The storage takes "Rm" and "RM" for one folder; a second one would be named "RM (1)". */
    @Test
    fun aFolderSpeltDifferentlyIsTheSameFolder() {
        File(root, "Rm").mkdir()
        download("RM/Song.flac", "music")
        target.commit("RM/Song.flac")
        assertEquals(mapOf("Rm/Song.flac" to "music"), there())
    }

    @Test
    fun onlyTheFileAskedForIsDeleted() {
        listOf("A/One.flac", "A/Two.flac").forEach { File(root, it).apply { parentFile!!.mkdir() }.writeText("x") }
        target.delete("A/One.flac")
        target.delete("A/Not there.flac")
        target.delete("B/Nor its folder.flac")
        assertEquals(setOf("A/Two.flac"), there().keys)
        assertEquals(setOf("A/Two.flac"), target.files().keys)
    }

    /** A folder is listed again only after something was written into it. */
    @Test
    fun aFolderIsListedOnce() {
        File(root, "Song.flac").writeText("x")
        target.files()
        target.local("Song.flac")
        target.part("Song.flac")
        assertEquals(1, folder.listed)
    }
}
