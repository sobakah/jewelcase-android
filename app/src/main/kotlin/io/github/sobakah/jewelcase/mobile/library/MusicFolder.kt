package io.github.sobakah.jewelcase.mobile.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import io.github.sobakah.jewelcase.mobile.core.TagException
import io.github.sobakah.jewelcase.mobile.core.Tags
import io.github.sobakah.jewelcase.mobile.core.readTags

/** One audio file below the music folder, as the Storage Access Framework lists it. */
data class AudioDocument(
    val uri: Uri,
    /** Its path below the music folder, "Artist/Album/01 Song.flac". */
    val relativePath: String,
    val size: Long,
    val lastModified: Long
)

/** Reads the music folder the user chose (a document tree, DESIGN.md §4.1). Only reads. */
class MusicFolder(private val resolver: ContentResolver, private val treeUri: Uri) {

    /** Every audio file below the folder, walked breadth first. */
    fun audioDocuments(): List<AudioDocument> {
        val found = mutableListOf<AudioDocument>()
        val pending = ArrayDeque<Pair<String, String>>() // document ID, relative path of the folder
        pending.add(DocumentsContract.getTreeDocumentId(treeUri) to "")
        while (pending.isNotEmpty()) {
            val (folderId, folderPath) = pending.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderId)
            resolver.query(children, COLUMNS, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2)
                    val path = if (folderPath.isEmpty()) name else "$folderPath/$name"
                    when {
                        mime == Document.MIME_TYPE_DIR -> pending.add(id to path)

                        isAudio(name, mime) -> found += AudioDocument(
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id),
                            relativePath = path,
                            size = cursor.getLong(3),
                            lastModified = cursor.getLong(4)
                        )
                    }
                }
            }
        }
        return found
    }

    /** The file's tags, read in Rust from the document's file descriptor. */
    fun readTags(document: AudioDocument): Tags {
        val pfd = resolver.openFileDescriptor(document.uri, "r")
            ?: throw TagException.Io(document.relativePath, "the provider gave no file")
        return pfd.use { readTags(it.fd, document.relativePath.substringAfterLast('/')) }
    }

    private companion object {
        val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED
        )
        val AUDIO_EXTENSIONS = setOf("flac", "m4a", "mp3", "ogg", "opus", "wav", "aac", "alac", "aiff")

        fun isAudio(name: String, mime: String?): Boolean = !name.startsWith(".") &&
            (mime?.startsWith("audio/") == true || name.substringAfterLast('.').lowercase() in AUDIO_EXTENSIONS)
    }
}
