package io.github.sobakah.jewelcase.mobile

import android.Manifest
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.MusicFolder
import io.github.sobakah.jewelcase.mobile.nas.ExcludedFolders
import io.github.sobakah.jewelcase.mobile.nas.PulledFiles
import io.github.sobakah.jewelcase.mobile.nas.Puller
import io.github.sobakah.jewelcase.mobile.nas.RemoteFile
import io.github.sobakah.jewelcase.mobile.nas.RemoteLibrary
import io.github.sobakah.jewelcase.mobile.nas.SafPullTarget
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The music folder through Android's own storage provider, in a folder of the test's own below
 * Download: a fake can't show which names Android changes, or what it answers for a folder
 * that's gone.
 */
@RunWith(AndroidJUnit4::class)
class StorageTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver
    private val folderName = "jewelcase-test-" + UUID.randomUUID()
    private val records = File(context.cacheDir, folderName)
    private lateinit var folder: Uri

    /** The folder picker's permission, without the picker. */
    @Before
    fun makeFolder() {
        instrumentation.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.MANAGE_DOCUMENTS)
        folder = DocumentsContract.createDocument(
            resolver,
            DocumentsContract.buildDocumentUri(STORAGE, "primary:Download"),
            Document.MIME_TYPE_DIR,
            folderName
        )!!
        records.mkdirs()
    }

    @After
    fun deleteFolder() {
        DocumentsContract.deleteDocument(resolver, folder)
        records.deleteRecursively()
        instrumentation.uiAutomation.dropShellPermissionIdentity()
    }

    private fun tree(id: String) = DocumentsContract.buildTreeDocumentUri(STORAGE, id)

    private val music get() = tree(DocumentsContract.getDocumentId(folder))

    private class Nas(private val files: Map<String, String>) : RemoteLibrary {
        override fun files(excluded: ExcludedFolders) =
            files.map { (path, text) -> RemoteFile(path, text.length.toLong(), 1_700_000_000_000) }

        override fun open(file: RemoteFile, from: Long) =
            RemoteLibrary.Opened(files.getValue(file.nasPath).byteInputStream(), partial = false)
    }

    private fun puller(nas: Nas) =
        Puller(nas, SafPullTarget(resolver, music, context.filesDir), PulledFiles(File(records, "pulled.json")))
            .apply { reserveBytes = 0 }

    @Test
    fun namesAndroidChangesComeOnlyOnce() = runBlocking {
        val nas = Nas(
            mapOf(
                "A/Live: Seoul/Who?.flac" to "one",
                "A/" + "春".repeat(83) + ".flac" to "two",
                "TWICE/a.flac" to "three",
                "Twice/b.flac" to "four"
            )
        )
        val first = puller(nas).run(puller(nas).plan())
        assertEquals(emptyList<Pair<String, String>>(), first.failed)
        val here = SafPullTarget(resolver, music, context.filesDir).files().keys
        assertEquals(4, here.size)
        assertEquals(setOf("A", "TWICE"), here.map { it.substringBefore('/') }.toSet())
        assertEquals("nothing comes twice", 4, puller(nas).plan().upToDate)
    }

    /** An empty folder of another spelling is written into, not made again beside it. */
    @Test
    fun anEmptyFolderInAnotherSpellingIsUsed() = runBlocking {
        DocumentsContract.createDocument(resolver, folder, Document.MIME_TYPE_DIR, "Twice")
        val nas = Nas(mapOf("TWICE/a.flac" to "one"))
        puller(nas).run(puller(nas).plan())
        assertEquals(setOf("Twice/a.flac"), SafPullTarget(resolver, music, context.filesDir).files().keys)
        val again = puller(nas).plan()
        assertEquals(0, again.download.size)
    }

    /** The scan takes the songs missing from a listing for deleted: no listing must not look like an empty one. */
    @Test
    fun aFolderThatIsGoneIsAFailureNotAnEmptyOne() {
        assertEquals(0, MusicFolder(resolver, music).walk().audio.size)
        for (gone in listOf("primary:Download/$folderName/gone", "1234-ABCD:Music")) {
            assertThrows(gone, WordedException::class.java) { MusicFolder(resolver, tree(gone)).walk() }
        }
    }

    private companion object {
        const val STORAGE = "com.android.externalstorage.documents"
    }
}
