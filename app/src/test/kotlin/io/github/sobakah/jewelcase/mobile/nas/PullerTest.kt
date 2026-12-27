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

    private fun pullerWithout(vararg folders: String) =
        Puller(NasLibrary(dav, "Music"), target, record, excluded = ExcludedFolders(folders.toList()))
            .apply { reserveBytes = 0 }

    @Test
    fun anExcludedFolderIsLeftAlone() = runBlocking {
        onNas("A/a.flac", "one")
        onNas("Audio: Books/Long/b.mp3", "book")
        onNas("Audio: Books 2/c.mp3", "another folder")
        puller.run(puller.plan())
        // Pulled before it was excluded: changed and gone files in it are neither fetched nor offered.
        onNas("Audio: Books/Long/new.mp3", "new")
        File(nasRoot, "Music/Audio: Books/Long/b.mp3").delete()
        val without = pullerWithout("Audio: Books")
        val plan = without.plan()
        assertTrue("$plan", plan.download.isEmpty() && plan.gone.isEmpty() && plan.forget.isEmpty())
        assertEquals(2, plan.upToDate)
        without.run(plan)
        without.deleteGone(listOf("Audio_ Books/Long/b.mp3"))
        assertEquals("book", phoneText("Audio_ Books/Long/b.mp3"))

        // Pulled again, the pull still knows its copies.
        val again = puller.plan()
        assertEquals(listOf("Audio_ Books/Long/new.mp3"), again.download.map { it.path })
        assertEquals(listOf("Audio_ Books/Long/b.mp3"), again.gone)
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
        assertTrue(plan.download.isEmpty())
        assertEquals(setOf("A/older-here.flac", "A/other-size.flac"), plan.differ.map { it.nas.path }.toSet())
        puller.run(plan)
        assertEquals("not asked yet: left alone", "abcde", phoneText("A/older-here.flac"))
        assertEquals("123", phoneText("A/other-size.flac"))

        record.answer(plan.differ, replace = true)
        val agreed = puller.plan()
        assertEquals(setOf("A/older-here.flac", "A/other-size.flac"), agreed.download.map { it.path }.toSet())
        puller.run(agreed)
        assertEquals("12345", phoneText("A/older-here.flac"))
        assertEquals("123456", phoneText("A/other-size.flac"))
        assertEquals("mine", phoneText("A/only-here.flac"))
        assertEquals(3, record.load().size)
        assertEquals(3, puller.plan().upToDate)
    }

    @Test
    fun aFileTheUserKeepsIsAskedAboutAgainWhenTheNasFileChanges() = runBlocking {
        onNas("A/a.flac", "the NAS's")
        onPhone("A/a.flac", "mine")
        record.answer(puller.plan().differ, replace = false)
        val plan = puller.plan()
        assertEquals(1, plan.kept)
        assertTrue(plan.differ.isEmpty() && plan.download.isEmpty())
        onPhone("A/a.flac", "mine, changed again")
        assertEquals("the user's to change", 1, puller.plan().kept)

        onNas("A/a.flac", "the NAS's, newer", modified = 1_700_000_100_000)
        assertEquals(listOf("A/a.flac"), puller.plan().differ.map { it.nas.path })
        assertEquals("mine, changed again", phoneText("A/a.flac"))
    }

    @Test
    fun replacingHoldsOnlyForTheFilesAskedAbout() = runBlocking {
        onNas("A/a.flac", "the NAS's")
        onPhone("A/a.flac", "mine")
        record.answer(puller.plan().differ, replace = true)
        assertEquals(1, puller.plan().download.size)
        onPhone("A/a.flac", "another of mine")
        assertEquals(1, puller.plan().differ.size)
        onPhone("A/a.flac", "mine")
        assertEquals(1, puller.plan().download.size)
        record.forgetReplacing() // the user stopped the pull
        assertEquals(1, puller.plan().differ.size)
    }

    @Test
    fun aPulledCopyChangedOnThePhoneIsAskedAbout() = runBlocking {
        onNas("A/tagged.flac", "12345")
        onNas("A/longer.flac", "12345")
        puller.run(puller.plan())
        assertEquals("untouched", 2, puller.plan().upToDate)
        onPhone("A/longer.flac", "123456789")
        assertEquals(listOf("A/longer.flac"), puller.plan().differ.map { it.nas.path })
        // Tags edited within the file's padding: the same size, only the date tells.
        onPhone("A/tagged.flac", "abcde")
        onNas("A/tagged.flac", "54321", modified = 1_700_000_100_000)
        assertEquals(setOf("A/longer.flac", "A/tagged.flac"), puller.plan().differ.map { it.nas.path }.toSet())
    }

    /** An older record can't tell a copy from one edited since with the same size. */
    @Test
    fun aRecordWithoutThePhonesDateIsAskedAboutOnce() = runBlocking {
        onNas("A/a.flac", "12345")
        onPhone("A/a.flac", "edits")
        File(records, "pulled.json").writeText("""{"A/a.flac":[5,1700000000000]}""")
        assertEquals(1, puller.plan().upToDate)
        onNas("A/a.flac", "123456", modified = 1_700_000_100_000)
        val plan = puller.plan()
        assertEquals(listOf("A/a.flac"), plan.differ.map { it.nas.path })
        puller.run(plan)
        assertEquals("edits", phoneText("A/a.flac"))

        record.answer(plan.differ, replace = true)
        puller.run(puller.plan())
        onNas("A/a.flac", "1234567", modified = 1_700_000_200_000)
        assertEquals("the pull's own copy from now on", 1, puller.plan().download.size)
    }

    @Test
    fun aKeptFileStaysTheUsersWhenItsEditedToTheSameSize() = runBlocking {
        onNas("A/a.flac", "12345", modified = 1_700_000_000_000)
        onPhone("A/a.flac", "mine!", modified = 1_600_000_000_000)
        record.answer(puller.plan().differ, replace = false)
        onPhone("A/a.flac", "edits")
        val plan = puller.plan()
        assertEquals(1, plan.kept)
        assertTrue("not taken for a copy of the NAS's", plan.adopt.isEmpty())
    }

    @Test
    fun aPullEndedBeforeItWasWrittenDownKnowsItsFile() = runBlocking {
        onNas("A/a.flac", "first")
        puller.run(puller.plan())
        onNas("A/a.flac", "second", modified = 1_700_000_100_000)
        target.endsAfterCommit = true
        try {
            puller.run(puller.plan())
            fail("not ended")
        } catch (_: Ended) {
            // As if Android had ended the app between the rename and the record.
        }
        target.endsAfterCommit = false
        assertEquals("second", phoneText("A/a.flac"))
        assertEquals(1, puller.plan().upToDate)
        assertTrue(record.loadParts().isEmpty())

        onNas("A/a.flac", "third one", modified = 1_700_000_200_000)
        val plan = puller.plan()
        assertEquals(1, plan.download.size)
        assertTrue("its own copy isn't asked about", plan.differ.isEmpty())
    }

    /** Ended between deleting the old copy and the rename: the whole part is put in place. */
    @Test
    fun aWholePartIsRenamedWithoutDownloadingItAgain() = runBlocking {
        onNas("A/a.flac", "first")
        puller.run(puller.plan())
        onNas("A/a.flac", "second", modified = 1_700_000_100_000)
        target.endsBeforeRename = true
        try {
            puller.run(puller.plan())
            fail("not ended")
        } catch (_: Ended) {
            // As if Android had ended the app inside the rename.
        }
        target.endsBeforeRename = false
        assertFalse(File(phone, "A/a.flac").exists())
        val result = puller.run(puller.plan())
        assertEquals(1, result.downloaded)
        assertEquals("second", phoneText("A/a.flac"))
        assertEquals("not downloaded a third time", listOf(0, 0), server.starts)
        assertEquals(1, puller.plan().upToDate)
    }

    @Test
    fun aFilePutThereDuringThePullStays() = runBlocking {
        onNas("A/a.flac", "the NAS's")
        val plan = puller.plan()
        onPhone("A/a.flac", "mine")
        val result = puller.run(plan)
        assertEquals(listOf("A/a.flac"), result.failed.map { it.first })
        assertEquals("mine", phoneText("A/a.flac"))
        assertTrue(record.load().isEmpty())
    }

    @Test
    fun aBrokenDownloadGoesOnWhereItStopped() = runBlocking {
        onNas("A/big.flac", "0123456789".repeat(1000))
        server.cutAfter = 4000
        val first = puller.run(puller.plan())
        assertEquals(1, first.failed.size)
        assertFalse("not renamed into place", File(phone, "A/big.flac").exists())
        assertEquals(4000L, target.part("A/big.flac")?.size)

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
    fun namesTheStorageChangesAreKnownAgain() = runBlocking {
        onNas("A/Live: Seoul/Who?.flac", "one")
        onNas("TWICE/a.flac", "two")
        onNas("Twice/b.flac", "three")
        assertEquals(3, puller.run(puller.plan()).downloaded)
        assertEquals("one", phoneText("A/Live_ Seoul/Who_.flac"))
        assertEquals("three", phoneText("TWICE/b.flac"))
        assertEquals("nothing comes twice", 3, puller.plan().upToDate)

        // The answers hold too, although the NAS has the file under another name.
        onPhone("A/Live_ Seoul/Who_.flac", "mine")
        record.answer(puller.plan().differ, replace = false)
        assertEquals(1, puller.plan().kept)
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
    fun aCopyChangedOnThePhoneIsNeverDeleted() = runBlocking {
        val paths = listOf("A/edited.flac", "A/kept.flac", "A/later.flac")
        val gone = paths.map { onNas(it, "12345") }
        puller.run(puller.plan())
        onPhone("A/edited.flac", "edits") // the same size
        onPhone("A/kept.flac", "longer than it was")
        record.answer(puller.plan().differ, replace = false)
        gone.forEach { it.delete() }
        val plan = puller.plan()
        assertEquals(listOf("A/later.flac"), plan.gone)
        onPhone("A/later.flac", "after the question")
        puller.deleteGone(plan.gone)
        assertEquals("after the question", phoneText("A/later.flac"))
        puller.run(puller.plan())
        assertTrue("the user's from now on", record.load().isEmpty())
        assertEquals("edits", phoneText("A/edited.flac"))
        assertEquals("longer than it was", phoneText("A/kept.flac"))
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
        // A hand copy older than the NAS's file: asked about, not adopted.
        val older = LocalFile("a", 10, 99)
        assertEquals(listOf(Differing(r, older)), PullPlan.of(listOf(r), mapOf("a" to older), emptyMap()).differ)
        assertEquals(listOf(r), PullPlan.of(listOf(r), mapOf("a" to LocalFile("a", 10, 100)), emptyMap()).adopt)
    }

    /** The phone's music folder as plain files (SafPullTarget's rules: part files beside, hidden). */
    class FolderTarget(private val root: File) : PullTarget {
        var free = Long.MAX_VALUE
        var endsAfterCommit = false
        var endsBeforeRename = false

        override fun files(): Map<String, LocalFile> = root.walk()
            .filter {
                it.isFile &&
                    it.relativeTo(root).invariantSeparatorsPath.split('/').none { p -> p.startsWith(".") }
            }
            .associate {
                val path = it.relativeTo(root).invariantSeparatorsPath
                path to LocalFile(path, it.length(), it.lastModified())
            }

        override fun local(path: String) = files()[path]

        private fun partFile(path: String) = File(root, path).let { File(it.parentFile, ".jcpull-${it.name}") }

        override fun part(path: String) =
            partFile(path).takeIf { it.exists() }?.let { LocalFile(path, it.length(), it.lastModified()) }

        override fun openPart(path: String, append: Boolean): OutputStream {
            val part = partFile(path)
            part.parentFile.mkdirs()
            return FileOutputStream(part, append)
        }

        override fun commit(path: String) {
            val file = File(root, path)
            file.delete()
            if (endsBeforeRename) throw Ended()
            if (!partFile(path).renameTo(file)) throw IOException("rename failed")
            if (endsAfterCommit) throw Ended()
        }

        override fun delete(path: String) {
            File(root, path).delete()
        }

        override fun freeBytes() = free
    }

    /** The app's end: nothing in it catches this. */
    private class Ended : Error()

    /** The NAS as [RemoteLibrary], failing for every file with [failure]; counts what was asked. */
    private class Failing(private val files: List<RemoteFile>, private val failure: () -> Exception) : RemoteLibrary {
        var asked = 0

        override fun files(excluded: ExcludedFolders) = files

        override fun open(file: RemoteFile, from: Long): RemoteLibrary.Opened {
            asked++
            throw failure()
        }
    }

    private fun failing(failure: () -> Exception) = Failing(List(20) { RemoteFile("A/$it.flac", 5, 1) }, failure)

    private fun Failing.pull() = runCatching {
        runBlocking {
            Puller(this@pull, target, record).apply { reserveBytes = 0 }.let { it.run(it.plan()) }
        }
    }

    @Test
    fun aPullEndsWhenTheNasNoLongerAnswers() {
        val gone = failing { DavException(1, message = "no answer", noAnswer = true) }
        assertEquals("no answer", gone.pull().exceptionOrNull()?.message)
        // One may be a hiccup, the second isn't; the other 18 aren't waited for.
        assertEquals(2, gone.asked)
        val login = failing { DavException(1, message = "login", status = 401) }
        assertEquals("login", login.pull().exceptionOrNull()?.message)
        assertEquals(1, login.asked)
    }

    @Test
    fun aFileTheProviderRefusesDoesntEndThePull() {
        val refused = failing { IllegalStateException("the provider's") }
        assertEquals(20, refused.pull().getOrThrow().failed.size)
    }

    @Test
    fun freeSpaceIsTheMusicFoldersStorages() {
        val own = File("/storage/emulated/0/Android/data/app/files")
        val card = File("/storage/1A2B-3C4D/Android/data/app/files")
        assertEquals(card, NasPull.folderOnVolume("1A2B-3C4D:Music", listOf(own, card)))
        assertEquals(own, NasPull.folderOnVolume("primary:Music", listOf(own, card)))
        assertEquals(own, NasPull.folderOnVolume("5E6F-7A8B:Music", listOf(own, card)))
    }

    @Test
    fun aStoppedPullShowsNoMoreProgress() {
        var now = 0L
        val shown = mutableListOf<Long>()
        val notice = PullNotice({ now }) { shown += it.doneBytes }
        fun at(ms: Long, bytes: Long) {
            now = ms
            notice.update(Puller.Progress(bytes, 100, 0, 1, null))
        }
        at(0, 1)
        at(500, 2)
        at(1000, 3)
        notice.stop()
        at(3000, 4)
        assertEquals(listOf(1L, 3L), shown)
    }
}
