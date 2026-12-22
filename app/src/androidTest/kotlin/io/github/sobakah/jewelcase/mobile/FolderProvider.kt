package io.github.sobakah.jewelcase.mobile

import android.content.ContentResolver
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/**
 * A folder of the test's as the system's folder picker gives one to the app, through the real
 * `DocumentsContract`. As Android's own storage does, it never gives two files one name: a file
 * made or renamed to a name that is taken becomes "name (1)".
 */
class FolderProvider private constructor(private val root: File) : DocumentsProvider() {
    val tree: Uri = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "/")
    lateinit var resolver: ContentResolver
        private set

    /** Listings asked for. */
    var listed = 0

    /** Renaming fails, as when the storage is taken away. */
    var refusesRenames = false

    private fun file(id: String) = if (id == "/") root else File(root, id)

    private fun id(file: File) = if (file == root) "/" else file.relativeTo(root).invariantSeparatorsPath

    private fun free(folder: File, name: String) =
        generateSequence(0) { it + 1 }.map { File(folder, if (it == 0) name else "$name ($it)") }.first { !it.exists() }

    private fun rows(files: List<File>) = MatrixCursor(
        arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED
        )
    ).apply {
        for (f in files) {
            val type = if (f.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream"
            addRow(arrayOf<Any>(id(f), f.name, type, f.length(), f.lastModified()))
        }
    }

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(emptyArray())

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        rows(listOf(file(documentId)))

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        listed++
        return MatrixCursor(projection).apply {
            rows(file(parentDocumentId).listFiles().orEmpty().toList()).use { all ->
                while (all.moveToNext()) addRow(projection!!.map { all.getString(all.getColumnIndexOrThrow(it)) })
            }
        }
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String) = true

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val made = free(file(parentDocumentId), displayName)
        check(if (mimeType == Document.MIME_TYPE_DIR) made.mkdir() else made.createNewFile())
        return id(made)
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        check(!refusesRenames) { "Failed to rename to $displayName" }
        val renamed = free(file(documentId).parentFile!!, displayName)
        check(file(documentId).renameTo(renamed))
        return id(renamed)
    }

    override fun deleteDocument(documentId: String) = check(file(documentId).deleteRecursively())

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))

    companion object {
        private const val AUTHORITY = "jewelcase.test.folder"

        /** [root] (made anew) behind a provider of its own. */
        fun over(root: File): FolderProvider {
            root.deleteRecursively()
            root.mkdirs()
            val info = ProviderInfo().apply {
                authority = AUTHORITY
                exported = true
                grantUriPermissions = true
                readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
                writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
            }
            return FolderProvider(root).apply {
                attachInfo(InstrumentationRegistry.getInstrumentation().targetContext, info)
                resolver = ContentResolver.wrap(this)
            }
        }
    }
}
