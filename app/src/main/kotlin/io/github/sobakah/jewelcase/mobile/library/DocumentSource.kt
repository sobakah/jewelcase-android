package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.core.Tags

/** One audio file below the music folder, as the Storage Access Framework lists it. */
data class AudioDocument(
    val uri: String,
    /** "Artist/Album/01 Song.flac". */
    val relativePath: String,
    val size: Long,
    val lastModified: Long
)

/** A picture below the music folder: a cover candidate. */
data class ImageDocument(val uri: String, val relativePath: String)

data class Listing(val audio: List<AudioDocument>, val images: List<ImageDocument>)

/** Where the scan reads from: the music folder, or a fake in tests. */
interface DocumentSource {
    fun walk(): Listing

    /** Throws `TagException` when the file can't be read. */
    fun readTags(document: AudioDocument): Tags
}
