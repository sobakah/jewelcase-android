package io.github.sobakah.jewelcase.mobile.nas

import io.github.sobakah.jewelcase.mobile.sync.SyncFile
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The WebDAV client against a stand-in server (no network). */
class WebDavTest {
    private val root: File = Files.createTempDirectory("dav").toFile()
    private val server = DavStandIn(root)
    private val dav = WebDav(server.address, "phone", "secret")

    @After
    fun tearDown() {
        server.close()
        root.deleteRecursively()
    }

    private fun write(path: String, text: String) = File(root, path).apply {
        parentFile.mkdirs()
        writeText(text)
    }

    private fun writeLibrary() {
        write("Music/Artist/Album/01 Song.flac", "song one")
        write("Music/Artist/Album/cover.jpg", "jpg")
        write("Music/Ärzte & Co/Ünïcödé 100%.mp3", "umlauts")
        write("Music/.stfolder/marker", "x")
        write("Music/Artist/.hidden.flac", "x")
        write("Music/Artist/.hidden/inside.flac", "x")
        write("Other/elsewhere.flac", "x")
    }

    private fun assertLibrary(files: List<DavEntry>) {
        val sorted = files.sortedBy { it.path }
        assertEquals(
            listOf("Artist/Album/01 Song.flac", "Artist/Album/cover.jpg", "Ärzte & Co/Ünïcödé 100%.mp3"),
            sorted.map { it.path }
        )
        assertEquals(8L, sorted[0].size)
        assertTrue("dates come along", sorted.all { it.modified > 0 })
    }

    private fun propfinds() = server.requests.count { it.startsWith("PROPFIND") }

    @Test
    fun walksTheMusicFolderInOneRequestAndLeavesHiddenOnesOut() {
        writeLibrary()
        assertLibrary(dav.walk("Music"))
        assertEquals("the whole tree at once", 1, propfinds())
    }

    @Test
    fun aServerRefusingInfinityIsWalkedFolderByFolder() {
        writeLibrary()
        server.infinity = DavStandIn.Infinity.Refused
        assertLibrary(dav.walk("Music"))
        // The refused request, then Music, Artist, Artist/Album, Ärzte & Co.
        assertEquals(5, propfinds())
    }

    @Test
    fun aServerAnsweringOneLevelForInfinityIsWalkedFolderByFolder() {
        writeLibrary()
        server.infinity = DavStandIn.Infinity.OneLevel
        assertLibrary(dav.walk("Music"))
        assertEquals(5, propfinds())
    }

    /** One folder the login may not read stopped the walk, though it was left out. */
    @Test
    fun excludedFoldersAreNotLookedInto() {
        writeLibrary()
        write("Music/Artist/Talks/Old/talk.mp3", "talk")
        write("Music/Artist/Talks 2/more.mp3", "more")
        val excluded = ExcludedFolders(listOf("Artist/Talks", "Artist/Talks 2"))
        assertLibrary(dav.walk("Music", excluded))
        server.infinity = DavStandIn.Infinity.Refused
        server.unreadable += "Music/Artist/Talks"
        server.requests.clear()
        assertLibrary(dav.walk("Music", excluded))
        assertEquals("the same folders as without them", 5, propfinds())
        assertTrue(server.requests.none { "Talks" in it })
        assertEquals(403, assertThrows(DavException::class.java) { dav.walk("Music") }.status)
    }

    @Test
    fun aWrongPasswordSaysSo() {
        val wrong = WebDav(server.address, "phone", "nope")
        try {
            wrong.check("Music")
            fail("no error")
        } catch (e: DavException) {
            assertEquals(401, e.status)
            assertTrue(e.message!!.contains("user and password"))
        }
    }

    @Test
    fun aMissingFolderAndNoServerSaySo() {
        try {
            dav.check("Missing")
            fail("no error")
        } catch (e: DavException) {
            assertEquals(404, e.status)
        }
        val gone = WebDav("http://127.0.0.1:1/dav", "phone", "secret")
        try {
            gone.check("Music")
            fail("no error")
        } catch (e: DavException) {
            assertTrue(e.message!!.startsWith("The NAS doesn't answer"))
        }
    }

    @Test
    fun downloadsFromAnOffsetUnlessTheFileChanged() {
        val file = write("Music/a.flac", "0123456789")
        val modified = dav.walk("Music").single().modified
        dav.download("Music/a.flac", from = 4, modified = modified).use {
            assertTrue(it.partial)
            assertEquals("456789", it.stream.readBytes().decodeToString())
        }
        // Changed on the NAS since it was listed: the whole file.
        file.setLastModified(file.lastModified() + 60_000)
        dav.download("Music/a.flac", from = 4, modified = modified).use {
            assertFalse(it.partial)
            assertEquals("0123456789", it.stream.readBytes().decodeToString())
        }
    }

    @Test
    fun aDownloadResumesEarlyInTheMonthToo() {
        val file = write("Music/a.flac", "0123456789")
        // The 3rd: RFC 1123's formatter wrote "Thu, 3 Dec", which rclone didn't take as a date.
        file.setLastModified(1_796_316_303_000) // Thu, 03 Dec 2026 16:45:03 GMT
        assertEquals("Thu, 03 Dec 2026 16:45:03 GMT", WebDav.httpDate(file.lastModified()))
        val modified = dav.walk("Music").single().modified
        dav.download("Music/a.flac", from = 4, modified = modified).use {
            assertTrue("resumed", it.partial)
        }
    }

    @Test
    fun syncFilesGoThroughATemporaryName() = runBlocking {
        write("jewelcase-sync/${SyncFile.PREFIX}desktop${SyncFile.SUFFIX}", """{"desktop":1}""")
        write("jewelcase-sync/notes.txt", "not a sync file")
        val folder = NasSyncFolder(dav, "jewelcase-sync")

        folder.write("${SyncFile.PREFIX}phone${SyncFile.SUFFIX}", """{"phone":1}""")
        assertEquals(
            listOf(
                "PUT /dav/jewelcase-sync/${SyncFile.PREFIX}phone${SyncFile.SUFFIX}.tmp",
                "MOVE /dav/jewelcase-sync/${SyncFile.PREFIX}phone${SyncFile.SUFFIX}.tmp"
            ),
            server.requests.filter { it.startsWith("PUT") || it.startsWith("MOVE") }
        )
        assertFalse(File(root, "jewelcase-sync/${SyncFile.PREFIX}phone${SyncFile.SUFFIX}.tmp").exists())
        assertEquals(
            setOf("${SyncFile.PREFIX}desktop${SyncFile.SUFFIX}"),
            folder.files(own = "${SyncFile.PREFIX}phone${SyncFile.SUFFIX}").keys
        )
        val files = folder.files(own = "")
        assertEquals(
            setOf("${SyncFile.PREFIX}desktop${SyncFile.SUFFIX}", "${SyncFile.PREFIX}phone${SyncFile.SUFFIX}"),
            files.keys
        )
        assertEquals("""{"phone":1}""", files["${SyncFile.PREFIX}phone${SyncFile.SUFFIX}"])
        assertEquals(files.keys, folder.dates().keys)
    }

    @Test
    fun aHomeServersAuthorityIsTrustedWhenSet() {
        write("Music/a.flac", "x")
        DavStandIn(root, tls = true).use { https ->
            try {
                WebDav(https.address, "phone", "secret").check("Music")
                fail("trusted without the authority")
            } catch (e: DavException) {
                assertTrue(e.message!!, e.message!!.startsWith("The NAS doesn't answer"))
            }
            WebDav(https.address, "phone", "secret", certificates = DavStandIn.authority).check("Music")
        }
    }

    @Test
    fun certificatesComeOutOfPemText() {
        val key = "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----\n"
        val blocks = WebDav.certificateBlocks(key + DavStandIn.authority + "junk")
        assertFalse(blocks.contains("PRIVATE"))
        assertEquals(1, WebDav.parseCertificates(blocks).size)
        assertEquals("", WebDav.certificateBlocks("nothing"))
        assertTrue(WebDav.parseCertificates("nothing").isEmpty())
    }

    @Test
    fun addresses() {
        assertEquals("https://nas.local:8447/", WebDav.normalize("nas.local:8447").toString())
        assertEquals("https://nas.local:8447/dav/", WebDav.normalize(" https://nas.local:8447/dav ").toString())
        assertEquals(null, WebDav.normalize(""))
        assertEquals(null, WebDav.normalize("ftp://nas"))
    }

    /** A proxy that rewrites paths: the answer names files outside the folder asked for. */
    @Test
    fun anAnswerAboutAnotherFolderIsRefused() {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val body = """<D:multistatus xmlns:D="DAV:"><D:response><D:href>/Music/a.flac</D:href></D:response>""" +
                "</D:multistatus>"
            exchange.sendResponseHeaders(207, body.length.toLong())
            exchange.responseBody.use { it.write(body.toByteArray()) }
        }
        server.start()
        try {
            val dav = WebDav("http://127.0.0.1:${server.address.port}/dav", "phone", "secret")
            assertThrows(DavException::class.java) { dav.list("Music") }
        } finally {
            server.stop(0)
        }
    }
}
