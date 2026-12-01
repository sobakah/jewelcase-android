package io.github.sobakah.jewelcase.mobile.nas

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The pull's plan and its run, from a stand-in NAS into a folder standing for the phone's. */
class PullerTest {
    private val nasRoot: File = Files.createTempDirectory("nas").toFile()
    private val phone: File = Files.createTempDirectory("phone").toFile()
    private val records: File = Files.createTempDirectory("records").toFile()
    private val server = DavStandIn(nasRoot)
    private val dav = WebDav(server.address, "phone", "secret")
    private val target = FolderTarget(phone)
    private val record = PulledFiles(File(records, "pulled.json"))
    private val puller = Puller(NasLibrary(dav, "Music"), target, record).apply { reserveBytes = 0 }

    @After
    fun tearDown() {
        server.close()
        listOf(nasRoot, phone, records).forEach { it.deleteRecursively() }
    }

    private fun onNas(path: String, text: String, modified: Long = 1_700_000_000_000) =
        File(nasRoot, "Music/$path").apply {
            parentFile.mkdirs()
            writeText(text)
            setLastModified(modified)
        }

    private fun onPhone(path: String, text: String, modified: Long = 1_800_000_000_000) = File(phone, path).apply {
        parentFile.mkdirs()
        writeText(text)
        setLastModified(modified)
    }

    private fun phoneText(path: String) = File(phone, path).readText()

    @Test
    fun aFirstPullDownloadsEverythingAndASecondNothing() = runBlocking {
        onNas("A/Album/01.flac", "one")
        onNas("A/Album/cover.jpg", "cover")
        val result = puller.run(puller.plan())
        assertEquals(2, result.downloaded)
        assertEquals("one", phoneText("A/Album/01.flac"))
        assertEquals("cover", phoneText("A/Album/cover.jpg"))
        assertTrue("no part files left", phone.walk().none { it.name.startsWith(".jcpull-") })

        val again = puller.plan()
        assertTrue(again.download.isEmpty() && again.adopt.isEmpty())
        assertEquals(2, again.upToDate)
    }

    @Test
    fun aChangeOnTheNasComesAgain() = runBlocking {
        onNas("A/01.flac", "lyrics: none")
        puller.run(puller.plan())
        // lyrembed added lyrics on the NAS: same size, new date.
        onNas("A/01.flac", "lyrics: some", modified = 1_700_000_100_000)
        val plan = puller.plan()
        assertEquals(listOf("A/01.flac"), plan.download.map { it.path })
        puller.run(plan)
        assertEquals("lyrics: some", phoneText("A/01.flac"))
    }

    @Test
    fun aHandMadeCopyIsKeptWhenItMatches() = runBlocking {
        onNas("A/same.flac", "12345")
        onNas("A/older-here.flac", "12345", modified = 1_900_000_000_000)
        onNas("A/other-size.flac", "123456")
        onPhone("A/same.flac", "12345") // copied by hand after the NAS's date
        onPhone("A/older-here.flac", "abcde") // the NAS's file changed after the copy
        onPhone("A/other-size.flac", "123")
        onPhone("A/only-here.flac", "mine")

        val plan = puller.plan()
        assertEquals(listOf("A/same.flac"), plan.adopt.map { it.path })
        assertEquals(setOf("A/older-here.flac", "A/other-size.flac"), plan.download.map { it.path }.toSet())
        puller.run(plan)
        assertEquals("12345", phoneText("A/older-here.flac"))
        assertEquals("123456", phoneText("A/other-size.flac"))
        assertEquals("mine", phoneText("A/only-here.flac"))
        assertEquals(3, record.load().size)
        assertEquals(3, puller.plan().upToDate)
    }

    @Test
    fun aBrokenDownloadGoesOnWhereItStopped() = runBlocking {
        onNas("A/big.flac", "0123456789".repeat(1000))
        server.cutAfter = 4000
        val first = puller.run(puller.plan())
        assertEquals(1, first.failed.size)
        assertFalse("not renamed into place", File(phone, "A/big.flac").exists())
        assertEquals(4000L, target.partSize("A/big.flac"))

        server.cutAfter = null
        val second = puller.run(puller.plan())
        assertEquals(1, second.downloaded)
        assertEquals("0123456789".repeat(1000), phoneText("A/big.flac"))
        assertEquals("resumed, not started again", listOf(0, 4000), server.starts)
    }

    @Test
    fun aPartFileOfAnOlderVersionIsStartedAgain() = runBlocking {
        onNas("A/a.flac", "new version!", modified = 1_700_000_200_000)
        File(phone, "A").mkdirs()
        File(phone, "A/.jcpull-a.flac").writeText("old ") // from a pull before the change
        // No record of which version the part is of: not resumed (the If-Range date would match).
        val plan = puller.plan()
        puller.run(plan)
        assertEquals("new version!", phoneText("A/a.flac"))
        assertEquals(listOf(0), server.starts)
    }

    @Test
    fun withoutRoomNothingIsWritten() = runBlocking {
        onNas("A/a.flac", "0123456789")
        target.free = 5
        try {
            puller.run(puller.plan())
            fail("pulled without room")
        } catch (e: Puller.NoRoom) {
            assertEquals(10L, e.needed)
        }
        assertTrue(phone.listFiles().isNullOrEmpty())
    }

    @Test
    fun onlyThePullsOwnCopiesOfGoneFilesAreDeleted() = runBlocking {
        val gone = onNas("A/gone.flac", "x")
        onNas("A/stays.flac", "y")
        onPhone("A/mine.flac", "z")
        puller.run(puller.plan())
        gone.delete()
        val plan = puller.plan()
        assertEquals(listOf("A/gone.flac"), plan.gone)
        puller.deleteGone(plan.gone + "A/mine.flac") // a path the pull never wrote is left alone
        assertFalse(File(phone, "A/gone.flac").exists())
        assertTrue(File(phone, "A/mine.flac").exists())
        assertTrue(File(phone, "A/stays.flac").exists())
        assertTrue(puller.plan().gone.isEmpty())
    }

    @Test
    fun aFileGoneFromBothIsForgotten() = runBlocking {
        val gone = onNas("A/gone.flac", "x")
        puller.run(puller.plan())
        gone.delete()
        File(phone, "A/gone.flac").delete()
        val plan = puller.plan()
        assertEquals(listOf("A/gone.flac"), plan.forget)
        puller.run(plan)
        assertTrue(record.load().isEmpty())
    }

    @Test
    fun planRules() {
        val r = RemoteFile("a", 10, 100)
        assertEquals(
            1,
            PullPlan.of(listOf(r), mapOf("a" to LocalFile("a", 10, 5)), mapOf("a" to Pulled(10, 100))).upToDate
        )
        // Pulled, then deleted on the phone: again.
        assertEquals(listOf(r), PullPlan.of(listOf(r), emptyMap(), mapOf("a" to Pulled(10, 100))).download)
        // A hand copy older than the NAS's file: downloaded, not adopted.
        assertEquals(listOf(r), PullPlan.of(listOf(r), mapOf("a" to LocalFile("a", 10, 99)), emptyMap()).download)
        assertEquals(listOf(r), PullPlan.of(listOf(r), mapOf("a" to LocalFile("a", 10, 100)), emptyMap()).adopt)
    }

    /** The phone's music folder as plain files (SafPullTarget's rules: part files beside, hidden). */
    class FolderTarget(private val root: File) : PullTarget {
        var free = Long.MAX_VALUE

        override fun files(): Map<String, LocalFile> = root.walk()
            .filter {
                it.isFile &&
                    it.relativeTo(root).invariantSeparatorsPath.split('/').none { p -> p.startsWith(".") }
            }
            .associate {
                val path = it.relativeTo(root).invariantSeparatorsPath
                path to LocalFile(path, it.length(), it.lastModified())
            }

        private fun part(path: String) = File(root, path).let { File(it.parentFile, ".jcpull-${it.name}") }

        override fun partSize(path: String) = part(path).takeIf { it.exists() }?.length() ?: 0L

        override fun openPart(path: String, append: Boolean): OutputStream {
            val part = part(path)
            part.parentFile.mkdirs()
            return FileOutputStream(part, append)
        }

        override fun commit(path: String) {
            val file = File(root, path)
            file.delete()
            if (!part(path).renameTo(file)) throw IOException("rename failed")
        }

        override fun delete(path: String) {
            File(root, path).delete()
        }

        override fun freeBytes() = free
    }
}
