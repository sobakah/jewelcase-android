package io.github.sobakah.jewelcase.mobile.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import io.github.sobakah.jewelcase.mobile.core.TagException
import io.github.sobakah.jewelcase.mobile.core.Tags
import io.github.sobakah.jewelcase.mobile.core.readCover
import io.github.sobakah.jewelcase.mobile.core.readTags
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * The music folder the user chose (a document tree, DESIGN.md §4.1), read through the
 * Storage Access Framework. Only reads.
 */
class MusicFolder(private val resolver: ContentResolver, private val treeUri: Uri) : DocumentSource {

    /** Every audio file and picture below the folder ([walkLevels]). */
    override fun walk(): Listing = walkLevels(DocumentsContract.getTreeDocumentId(treeUri), LISTING_THREADS, ::list)

    private fun list(folderId: String, folderPath: String): FolderListing {
        val audio = mutableListOf<AudioDocument>()
        val images = mutableListOf<ImageDocument>()
        val folders = mutableListOf<Pair<String, String>>()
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
                    mime == Document.MIME_TYPE_DIR -> folders += id to path

                    FileKinds.isAudio(name, mime) ->
                        audio += AudioDocument(uri, path, size = cursor.getLong(3), lastModified = cursor.getLong(4))

                    FileKinds.isImage(name) -> images += ImageDocument(uri, path)
                }
            }
        } ?: throw WordedException(
            // No listing isn't an empty folder: the scan would take every song for deleted.
            R.string.nas_error_folder_unread,
            message = "The music folder can't be read: no listing of \"$folderPath\""
        )
        return FolderListing(audio, images, folders)
    }

    /** The file's tags, read in Rust from the document's file descriptor. */
    override fun readTags(document: AudioDocument): Tags {
        val pfd = resolver.openFileDescriptor(document.uri.toUri(), "r")
            ?: throw TagException.Io(document.relativePath, "the provider gave no file")
        return pfd.use { readTags(it.fd, document.relativePath.substringAfterLast('/')) }
    }

    private companion object {
        const val LISTING_THREADS = 4
        val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED
        )
    }
}

/** One folder's files, and its folders (document ID and relative path). */
class FolderListing(
    val audio: List<AudioDocument>,
    val images: List<ImageDocument>,
    val folders: List<Pair<String, String>>
)

/**
 * Everything below the folder [rootId], walked breadth first. The folders of a level are listed
 * [threads] at a time: each listing is a round trip to the provider, and one after another they
 * were most of a scan that found nothing new (DESIGN.md §4.2).
 * The result is in the level's order, the same as one after another.
 */
fun walkLevels(rootId: String, threads: Int, list: (id: String, path: String) -> FolderListing): Listing {
    val audio = mutableListOf<AudioDocument>()
    val images = mutableListOf<ImageDocument>()
    var level = listOf(rootId to "")
    val pool = Executors.newFixedThreadPool(threads)
    try {
        while (level.isNotEmpty()) {
            val listed = if (level.size == 1) {
                listOf(list(level[0].first, level[0].second))
            } else {
                pool.invokeAll(level.map { (id, path) -> Callable { list(id, path) } }).map { it.get() }
            }
            listed.forEach {
                audio += it.audio
                images += it.images
            }
            level = listed.flatMap { it.folders }
        }
    } catch (e: ExecutionException) {
        // A folder that couldn't be listed fails the scan, as it did one at a time.
        throw e.cause ?: e
    } finally {
        pool.shutdown()
    }
    return Listing(audio, images)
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
