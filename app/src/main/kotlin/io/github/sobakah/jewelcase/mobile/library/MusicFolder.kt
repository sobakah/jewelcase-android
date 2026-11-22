package io.github.sobakah.jewelcase.mobile.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import io.github.sobakah.jewelcase.mobile.core.TagException
import io.github.sobakah.jewelcase.mobile.core.Tags
import io.github.sobakah.jewelcase.mobile.core.readCover
import io.github.sobakah.jewelcase.mobile.core.readTags

/**
 * The music folder the user chose (a document tree, DESIGN.md §4.1), read through the
 * Storage Access Framework. Only reads.
 */
class MusicFolder(private val resolver: ContentResolver, private val treeUri: Uri) : DocumentSource {

    /** Every audio file and picture below the folder, walked breadth first. */
    override fun walk(): Listing {
        val audio = mutableListOf<AudioDocument>()
        val images = mutableListOf<ImageDocument>()
        val pending = ArrayDeque<Pair<String, String>>() // document ID, relative path of the folder
        pending.add(DocumentsContract.getTreeDocumentId(treeUri) to "")
        while (pending.isNotEmpty()) {
            val (folderId, folderPath) = pending.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderId)
            resolver.query(children, COLUMNS, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val name = cursor.getString(1) ?: continue
                    if (name.startsWith(".")) continue
                    val mime = cursor.getString(2)
                    val path = if (folderPath.isEmpty()) name else "$folderPath/$name"
                    val uri by lazy { DocumentsContract.buildDocumentUriUsingTree(treeUri, id).toString() }
                    when {
                        mime == Document.MIME_TYPE_DIR -> pending.add(id to path)

                        FileKinds.isAudio(name, mime) ->
                            audio +=
                                AudioDocument(uri, path, size = cursor.getLong(3), lastModified = cursor.getLong(4))

                        FileKinds.isImage(name) -> images += ImageDocument(uri, path)
                    }
                }
            }
        }
        return Listing(audio, images)
    }

    /** The file's tags, read in Rust from the document's file descriptor. */
    override fun readTags(document: AudioDocument): Tags {
        val pfd = resolver.openFileDescriptor(document.uri.toUri(), "r")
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
    }
}

/** The embedded cover of a document, for the cover loader ("e:" keys). */
fun ContentResolver.embeddedCover(documentUri: String, fileName: String): ByteArray? =
    openFileDescriptor(documentUri.toUri(), "r")?.use { readCover(it.fd, fileName) }

/** What kind of file a name is, for the walk. */
object FileKinds {
    private val audioExtensions = setOf("flac", "m4a", "mp3", "ogg", "opus", "wav", "aac", "alac", "aiff", "aif")
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")

    fun isAudio(name: String, mime: String?): Boolean =
        mime?.startsWith("audio/") == true || extension(name) in audioExtensions

    fun isImage(name: String): Boolean = extension(name) in imageExtensions

    fun extension(name: String) = name.substringAfterLast('.', "").lowercase()
}
