package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.core.GroupTrack
import io.github.sobakah.jewelcase.mobile.core.LibraryModel
import io.github.sobakah.jewelcase.mobile.core.TagException
import io.github.sobakah.jewelcase.mobile.core.Tags
import io.github.sobakah.jewelcase.mobile.core.albumFolder
import io.github.sobakah.jewelcase.mobile.core.buildLibrary
import io.github.sobakah.jewelcase.mobile.library.db.KnownFile
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** What a scan did. */
data class ScanResult(
    val songs: Int,
    val read: Int,
    val removed: Int,
    /** Files whose tags couldn't be read, with why. */
    val unreadable: List<String>,
    val regrouped: Boolean,
    val listMillis: Long,
    val readMillis: Long
)

/**
 * The library scan (DESIGN.md §4.2): walks the folder, reads only new and changed files
 * (path, modification time, size) and those marked to read again, removes gone ones, gives
 * every file its cover, and groups the albums again when anything changed.
 */
class Scanner(
    private val store: LibraryStore,
    private val group: (List<GroupTrack>) -> LibraryModel = { buildLibrary(it, "") },
    private val albumFolderOf: (String) -> String = ::albumFolder,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
    private val clock: () -> Long = System::nanoTime,
    private val parallelism: Int = 4,
    /** Embedded covers (`e:` keys) of songs that changed or went: their thumbnails go. */
    private val forgetCovers: (Collection<String>) -> Unit = {}
) {
    suspend fun scan(
        source: DocumentSource,
        regroup: Boolean = false,
        progress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): ScanResult = withContext(Dispatchers.IO) {
        val start = clock()
        val listing = source.walk()
        val listed = clock()
        val known = store.knownFiles().associateBy { it.relativePath }

        val changed = listing.audio.filter { known[it.relativePath]?.isOf(it) != true }
        // The same files, of which an update reads more; their covers stay.
        val toRead = changed + (listing.audio - changed.toSet()).filter { known[it.relativePath]?.readAgain == true }
        val foundPaths = listing.audio.mapTo(HashSet()) { it.relativePath }
        val gone = known.values.filter { it.relativePath !in foundPaths }
        val removed = gone.map { it.id }
        (changed.mapNotNull { known[it.relativePath] } + gone)
            .mapNotNull { k -> k.coverKey?.takeIf { it.startsWith("e:") } }
            .takeIf { it.isNotEmpty() }
            ?.let(forgetCovers)

        val done = AtomicInteger()
        val unreadable = mutableListOf<String>()
        val permits = Semaphore(parallelism)
        val read: List<Pair<AudioDocument, Tags>> = coroutineScope {
            toRead.map { doc ->
                async {
                    permits.withPermit {
                        val tags = try {
                            source.readTags(doc)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: TagException) {
                            synchronized(unreadable) { unreadable += e.message ?: doc.relativePath }
                            null
                        } catch (e: Exception) {
                            // Moved since the listing, say. One file never keeps the others out.
                            synchronized(unreadable) { unreadable += "${doc.relativePath}: $e" }
                            null
                        }
                        progress(done.incrementAndGet(), toRead.size)
                        tags?.let { doc to it }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        val readDone = clock()

        val covers = FolderCovers(listing.images, albumFolderOf)
        val save = read.map { (doc, tags) ->
            val k = known[doc.relativePath]
            trackEntity(
                doc,
                tags,
                id = k?.id ?: 0,
                added = k?.added ?: nowSeconds(),
                coverKey = coverKey(doc.uri, doc.relativePath, tags.hasCover, covers)
            )
        }
        val readPaths = read.mapTo(HashSet()) { it.first.relativePath }
        val coverChanges = listing.audio
            .filter { it.relativePath !in readPaths }
            .mapNotNull { doc ->
                known[doc.relativePath]?.let { k ->
                    k to
                        coverKey(doc.uri, doc.relativePath, k.hasCover, covers)
                }
            }
            .filter { (k, key) -> k.coverKey != key }
            .associate { (k, key) -> k.id to key }

        val anythingChanged = save.isNotEmpty() || removed.isNotEmpty() || coverChanges.isNotEmpty()
        // Both or neither: songs stored without their albums would show nowhere, and the next
        // scan would find nothing new.
        store.together {
            store.applyFiles(save, removed, coverChanges)
            if (anythingChanged || regroup) {
                store.replaceLibrary(group(store.allTracks().map { it.toGroupTrack() }).toRows())
            }
        }
        ScanResult(
            songs = known.size - removed.size + save.count { it.id == 0L },
            read = save.size,
            removed = removed.size,
            unreadable = unreadable.toList(),
            regrouped = anythingChanged || regroup,
            listMillis = (listed - start) / 1_000_000,
            readMillis = (readDone - listed) / 1_000_000
        )
    }

    private fun KnownFile.isOf(document: AudioDocument) =
        lastModified == document.lastModified && size == document.size && documentUri == document.uri

    /** An embedded picture wins; else cover/folder/front in the album folder (Jewelcase's order). */
    private fun coverKey(uri: String, relativePath: String, hasCover: Boolean, covers: FolderCovers): String? =
        if (hasCover) "e:$uri" else covers.forTrack(relativePath)?.let { "f:$it" }
}

/** The cover pictures of the album folders, by Jewelcase's names. */
class FolderCovers(images: List<ImageDocument>, private val albumFolderOf: (String) -> String) {
    private val byFolder: Map<String, String> = images
        .mapNotNull { image ->
            val name = image.relativePath.substringAfterLast('/')
            val rank = rank(name) ?: return@mapNotNull null
            Triple(image.relativePath.substringBeforeLast('/', ""), rank, image.uri)
        }
        .groupBy { it.first }
        .mapValues { (_, candidates) -> candidates.minBy { it.second }.third }

    fun forTrack(relativePath: String): String? = byFolder[albumFolderOf(relativePath)]

    private companion object {
        val NAMES = listOf("cover", "folder", "front")
        val EXTENSIONS = listOf("jpg", "jpeg", "png", "webp")

        /** Lower is better: the name first, then the extension. */
        fun rank(fileName: String): Int? {
            val base = fileName.substringBeforeLast('.').lowercase()
            val nameRank = NAMES.indexOf(base).takeIf { it >= 0 } ?: return null
            val extRank = EXTENSIONS.indexOf(FileKinds.extension(fileName)).takeIf { it >= 0 } ?: return null
            return nameRank * EXTENSIONS.size + extRank
        }
    }
}
