package io.github.sobakah.jewelcase.mobile.library

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A cache folder's entries by age: Coil's `<hash>.0`/`.1` pairs, cover copies, its journal. */
class KeptFilesTest {
    private val folder = Files.createTempDirectory("kept").toFile()

    @After
    fun clean() {
        folder.deleteRecursively()
    }

    private val kept = KeptFiles { folder }

    private fun file(name: String, bytes: Int, modified: Long) = File(folder, name).apply {
        writeBytes(ByteArray(bytes))
        setLastModified(modified)
    }

    @Test
    fun entriesAreAsOldAsTheirNewestFileAndTheJournalStays() {
        file("aaa.0", 10, 1_000_000)
        file("aaa.1", 100, 1_000_000)
        // Its metadata rewritten later: the entry counts as new.
        file("bbb.0", 10, 1_000_000)
        file("bbb.1", 100, 5_000_000)
        file("ccc", 50, 1_000_000)
        file("journal", 5, 1_000)
        file("ddd.1.tmp", 5, 1_000)

        assertEquals(KeptAmount(3, 270), kept.amount())
        assertEquals(KeptAmount(2, 160), kept.amount(before = 2_000_000))
        kept.clear(before = 2_000_000)
        assertEquals(setOf("bbb.0", "bbb.1", "journal", "ddd.1.tmp"), folder.list()!!.toSet())
        kept.clear()
        assertEquals(setOf("journal", "ddd.1.tmp"), folder.list()!!.toSet())
    }

    @Test
    fun noFolderIsNothingKept() {
        val none = KeptFiles { null }
        assertTrue(none.amount().empty)
        none.clear()
    }
}
