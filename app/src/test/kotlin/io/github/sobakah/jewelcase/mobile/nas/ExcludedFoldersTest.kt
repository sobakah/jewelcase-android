package io.github.sobakah.jewelcase.mobile.nas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The folders the pull leaves out. */
class ExcludedFoldersTest {
    @Test
    fun aFolderHasWhatsInItUnderTheNassNameAndThePhones() {
        val out = ExcludedFolders(listOf("Books/Who?", "BJÖRK"))
        assertTrue(out.has("Books/Who?") && out.has("Books/Who?/1/a.mp3") && out.has("Books/Who_/a.mp3"))
        assertTrue(out.has("Björk/a.flac"))
        assertFalse(out.has("Books/Who? 2/a.mp3") || out.has("Books/a.mp3") || out.has("Books"))
        assertTrue(out.someIn("Books"))
        assertFalse(out.someIn("Books/Who?") || out.someIn("Book"))
        assertFalse(ExcludedFolders().has("a"))
    }

    @Test
    fun aFolderLeftOutReplacesThoseInIt() {
        val some = setOf("A/1", "A/2", "B")
        assertEquals(setOf("A", "B"), ExcludedFolders.change(some, "A", excluded = true))
        assertEquals(setOf("A/2", "B"), ExcludedFolders.change(some, "A/1", excluded = false))
        assertEquals(setOf("A/1", "A/2"), ExcludedFolders.change(some, "B", excluded = false))
    }
}
