package io.github.sobakah.jewelcase.mobile.nas

import android.content.ContentResolver
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream

/**
 * The phone's music folder as the pull writes it (DESIGN.md §4.4), through the Storage Access
 * Framework with the folder's write permission. A file arrives as `.jcpull-<name>` beside where
 * it goes (hidden: the scan skips it), and is renamed once complete. [freeSpace]: a folder on
 * the same storage, for its free space.
 */
class SafPullTarget(private val resolver: ContentResolver, private val tree: Uri, private val freeSpace: File) :
    PullTarget {
    private data class Child(val id: String, val name: String, val folder: Boolean, val size: Long, val modified: Long)

    private val rootId = DocumentsContract.getTreeDocumentId(tree)

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    /** Listings read, by folder ID; a folder written into is read again. */
    private val listings = HashMap<String, List<Child>>()

    /** Folder IDs by path below the music folder ("" is the music folder). */
    private val folderIds = HashMap<String, String>().apply { put("", rootId) }

    @Synchronized
    private fun children(folderId: String): List<Child> = listings.getOrPut(folderId) { query(folderId) }

    @Synchronized
    private fun changed(folderId: String) {
        listings.remove(folderId)
    }

    private fun query(folderId: String): List<Child> {
        val list = mutableListOf<Child>()
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId), COLUMNS, null, null, null)
            ?.use { c ->
                while (c.moveToNext()) {
                    list += Child(
                        c.getString(0),
                        c.getString(1) ?: continue,
                        c.getString(2) == Document.MIME_TYPE_DIR,
                        c.getLong(3),
                        c.getLong(4)
                    )
                }
            } ?: throw WordedException(R.string.nas_error_folder_unread, message = "The music folder can't be read")
        return list
    }

    override fun files(): Map<String, LocalFile> {
        val files = HashMap<String, LocalFile>()
        val pending = ArrayDeque(listOf(rootId to ""))
        while (pending.isNotEmpty()) {
            val (id, path) = pending.removeFirst()
            for (child in children(id)) {
                if (child.name.startsWith(".")) continue
                val childPath = if (path.isEmpty()) child.name else "$path/${child.name}"
                if (child.folder) {
                    synchronized(this) { folderIds[childPath] = child.id }
                    pending += child.id to childPath
                } else {
                    files[childPath] = LocalFile(childPath, child.size, child.modified)
                }
            }
        }
        return files
    }

    /** The folder's document ID, made with its parents when [create]. */
    private fun folderId(path: String, create: Boolean): String? {
        synchronized(this) { folderIds[path] }?.let { return it }
        val (parentPath, name) = split(path)
        val parent = folderId(parentPath, create) ?: return null
        // An empty folder isn't in files(), so its spelling here isn't known yet.
        val found = children(parent).firstOrNull { it.folder && PhoneNames.same(it.name, name) }
        val id = when {
            found != null -> found.id

            create -> DocumentsContract.createDocument(resolver, uri(parent), Document.MIME_TYPE_DIR, name)
                ?.let(DocumentsContract::getDocumentId)
                ?.also { changed(parent) }
                ?: throw notWritten(name, "the folder can't be made")

            else -> return null
        }
        synchronized(this) { folderIds[path] = id }
        return id
    }

    private fun notWritten(path: String, why: String) =
        WordedException(R.string.nas_error_not_written, path, message = "$path can't be written: $why")

    private fun split(path: String) = path.substringBeforeLast('/', "") to path.substringAfterLast('/')

    private fun find(path: String): Child? {
        val (folder, name) = split(path)
        val id = folderId(folder, create = false) ?: return null
        return children(id).firstOrNull { it.name == name && !it.folder }
    }

    override fun local(path: String): LocalFile? = find(path)?.let { LocalFile(path, it.size, it.modified) }

    private fun partPath(path: String): String {
        val (folder, name) = split(path)
        return if (folder.isEmpty()) "$PART$name" else "$folder/$PART$name"
    }

    override fun part(path: String): LocalFile? = find(partPath(path))?.let { LocalFile(path, it.size, it.modified) }

    override fun openPart(path: String, append: Boolean): OutputStream {
        val (folder, name) = split(path)
        val folderId = folderId(folder, create = true)!!
        val existing = children(folderId).firstOrNull { it.name == "$PART$name" && !it.folder }
        val partUri = existing?.let { uri(it.id) }
            ?: DocumentsContract.createDocument(resolver, uri(folderId), "application/octet-stream", "$PART$name")
            ?: throw notWritten(path, "no file or stream")
        changed(folderId)
        val stream = resolver.openOutputStream(partUri, if (append && existing != null) "wa" else "wt")
            ?: throw notWritten(path, "no file or stream")
        // The part's size changes as it's written: its folder is read again afterwards.
        return object : FilterOutputStream(stream) {
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)

            override fun close() {
                try {
                    super.close()
                } finally {
                    changed(folderId)
                }
            }
        }
    }

    override fun commit(path: String) {
        val (folder, name) = split(path)
        val part = find(partPath(path)) ?: throw notWritten(path, "its download is gone")
        val folderId = folderId(folder, create = false) ?: throw notWritten(path, "its folder is gone")
        try {
            find(path)?.let { DocumentsContract.deleteDocument(resolver, uri(it.id)) }
            DocumentsContract.renameDocument(resolver, uri(part.id), name)
                ?: throw notWritten(path, "not renamed into place")
        } catch (e: IllegalStateException) {
            throw notWritten(path, "not renamed into place: ${e.message}")
        } catch (e: SecurityException) {
            throw notWritten(path, "no permission: ${e.message}")
        } finally {
            changed(folderId)
        }
    }

    override fun delete(path: String) {
        val folderId = folderId(split(path).first, create = false) ?: return
        children(folderId).firstOrNull { it.name == split(path).second && !it.folder }?.let {
            DocumentsContract.deleteDocument(resolver, uri(it.id))
            changed(folderId)
        }
    }

    override fun freeBytes(): Long = StatFs(freeSpace.path).availableBytes

    companion object {
        /** Before a part file's name: hidden, beside its place. */
        const val PART = ".jcpull-"
        private val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED
        )
    }
}
