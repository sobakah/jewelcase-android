package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.core.TagException
import io.github.sobakah.jewelcase.mobile.core.Tags
import io.github.sobakah.jewelcase.mobile.library.db.KnownFile
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The scan over a fake folder and a fake database, grouping with the real Rust library (the
 * host build, through JNA).
 */
class ScannerTest {
    private fun tags(
        title: String,
        album: String = "Album",
        albumArtist: String = "Artist",
        disc: Int = 1,
        number: Int = 1,
        hasCover: Boolean = false,
        artists: List<String> = emptyList()
    ) = Tags(
        title = title,
        artist = artists.joinToString(", ").ifEmpty {
            albumArtist
        },
        artists = artists, album = album, albumArtist = albumArtist, albumArtists = emptyList(),
        albumArtistSort = null, disc = disc.toUInt(), number = number.toUInt(), year = 2024, genres = emptyList(),
        mbAlbumId = null, mbReleaseGroupId = null, mbAlbumArtistIds = emptyList(), releaseComment = null,
        releaseType = null, compilation = false, isrc = null, isrcs = emptyList(), barcode = null, gainTrackDb = null,
        gainAlbumDb = null, peakTrack = null, peakAlbum = null, hasLyrics = false, lyricsSynced = false,
        hasCover = hasCover, durationMs = 200_000u, format = "FLAC", bitrate = null, sampleRate = null,
        bitDepth = null, channels = null
    )

    private class FakeSource : DocumentSource {
        val audio = mutableMapOf<String, Pair<AudioDocument, Tags?>>()
        val images = mutableListOf<ImageDocument>()
        val reads = mutableListOf<String>()

        /** Files that can't be opened, with what the provider throws. */
        val unopenable = mutableMapOf<String, Exception>()

        fun add(path: String, tags: Tags?, modified: Long = 1) {
            audio[path] = AudioDocument("doc:$path", path, size = 100, lastModified = modified) to tags
        }

        override fun walk() = Listing(audio.values.map { it.first }, images.toList())

        override fun readTags(document: AudioDocument): Tags {
            synchronized(reads) { reads += document.relativePath }
            unopenable[document.relativePath]?.let { throw it }
            return audio.getValue(document.relativePath).second
                ?: throw TagException.Unreadable(document.relativePath, "broken")
        }
    }

    private class FakeStore : LibraryStore {
        val tracks = mutableMapOf<Long, TrackEntity>()
        var albums: List<AlbumRows> = emptyList()
        var library: LibraryRows? = null
        var regroups = 0
        private var nextId = 1L

        override suspend fun together(block: suspend () -> Unit) = block()

        override suspend fun knownFiles() = tracks.values.map {
            KnownFile(
                it.id,
                it.relativePath,
                it.lastModified,
                it.size,
                it.added,
                it.coverKey,
                it.hasCover,
                it.documentUri,
                it.readAgain
            )
        }

        override suspend fun applyFiles(save: List<TrackEntity>, delete: List<Long>, coverKeys: Map<Long, String?>) {
            delete.forEach { tracks.remove(it) }
            save.forEach { t ->
                val id = if (t.id == 0L) nextId++ else t.id
                tracks[id] = t.copy(id = id)
            }
            coverKeys.forEach { (id, key) -> tracks[id] = tracks.getValue(id).copy(coverKey = key) }
        }

        override suspend fun allTracks() = tracks.values.toList()

        override suspend fun replaceLibrary(library: LibraryRows) {
            this.library = library
            albums = library.albums
            regroups++
        }

        fun coverOf(path: String) = tracks.values.single { it.relativePath == path }.coverKey
    }

    private val source = FakeSource()
    private val store = FakeStore()
    private val scanner = Scanner(store, nowSeconds = { 1000 })

    private fun scan() = runBlocking { scanner.scan(source) }

    @Test
    fun theFirstScanReadsEverythingAndGroupsAlbums() {
        source.add("A/Album/CD1/01 a.flac", tags("a", disc = 1))
        source.add("A/Album/CD2/01 b.flac", tags("b", disc = 2))
        source.add("B/Single/01 c.flac", tags("c", album = "Single", albumArtist = "B"))
        val result = scan()
        assertEquals(3, result.read)
        assertEquals(3, result.songs)
        assertTrue(result.regrouped)
        assertEquals(2, store.albums.size)
        val album = store.albums.single { it.album.title == "Album" }
        assertEquals(listOf(1, 2), album.tracks.map { it.disc })
        assertEquals(listOf("Artist"), album.artists.map { it.name })
        // Artists by Jewelcase's model: "Artist" and "B", each with their album.
        assertEquals(listOf("Artist", "B"), store.library!!.artists.map { it.name })
        assertEquals(2, store.library!!.artistAlbums.size)
    }

    @Test
    fun anUnchangedFolderReadsNothingAndKeepsTheAlbums() {
        source.add("A/Album/01 a.flac", tags("a"))
        scan()
        source.reads.clear()
        val result = scan()
        assertEquals(0, result.read)
        assertTrue(source.reads.isEmpty())
        assertFalse(result.regrouped)
        assertEquals(1, store.regroups)
    }

    @Test
    fun changedFilesAreReadAgainAndGoneOnesRemoved() {
        source.add("A/Album/01 a.flac", tags("a"))
        source.add("A/Album/02 b.flac", tags("b", number = 2))
        scan()
        val idOfA = store.tracks.values.single { it.title == "a" }.id
        source.add("A/Album/01 a.flac", tags("a, retagged"), modified = 2)
        source.audio.remove("A/Album/02 b.flac")
        source.reads.clear()
        val result = scan()
        assertEquals(listOf("A/Album/01 a.flac"), source.reads)
        assertEquals(1, result.removed)
        assertEquals("a, retagged", store.tracks.getValue(idOfA).title) // same row, same ID
        assertEquals(1000L, store.tracks.getValue(idOfA).added)
        assertEquals(1, store.albums.single().tracks.size)
    }

    /** After an update that reads more of a file: it's the same song, with its cover's thumbnail. */
    @Test
    fun filesMarkedAreReadOnceMore() {
        val forgotten = mutableListOf<String>()
        val scanner = Scanner(store, nowSeconds = { 1000 }, forgetCovers = { forgotten += it })
        source.add("A/Album/01 a.flac", tags("a", hasCover = true))
        source.add("A/Album/02 b.flac", tags("b", number = 2))
        runBlocking { scanner.scan(source) }
        val a = store.tracks.values.single { it.title == "a" }
        store.tracks[a.id] = a.copy(readAgain = true, added = 7)
        source.add("A/Album/01 a.flac", tags("a", hasCover = true, artists = listOf("Tyler, The Creator", "Artist")))
        source.reads.clear()
        assertEquals(1, runBlocking { scanner.scan(source) }.read)
        assertEquals(listOf("A/Album/01 a.flac"), source.reads)
        val now = store.tracks.getValue(a.id)
        assertEquals(listOf("Tyler, The Creator", "Artist"), now.artists)
        assertEquals(7L, now.added)
        assertTrue(forgotten.isEmpty())
        assertEquals(0, runBlocking { scanner.scan(source) }.read)
    }

    @Test
    fun theThumbnailsOfChangedAndGoneSongsCoversAreForgotten() {
        val forgotten = mutableListOf<String>()
        val scanner = Scanner(store, nowSeconds = { 1000 }, forgetCovers = { forgotten += it })
        source.add("A/Album/01 a.flac", tags("a", hasCover = true))
        source.add("A/Album/02 b.flac", tags("b", number = 2, hasCover = true))
        source.add("A/Album/03 c.flac", tags("c", number = 3, hasCover = true))
        source.add("A/Album/04 d.flac", tags("d", number = 4))
        runBlocking { scanner.scan(source) }
        assertEquals(emptyList<String>(), forgotten)

        source.add("A/Album/01 a.flac", tags("a", hasCover = true), modified = 2)
        source.audio.remove("A/Album/02 b.flac")
        source.add("A/Album/04 d.flac", tags("d", number = 4), modified = 2)
        runBlocking { scanner.scan(source) }
        // c is unchanged; d had no embedded picture.
        assertEquals(setOf("e:doc:A/Album/01 a.flac", "e:doc:A/Album/02 b.flac"), forgotten.toSet())
    }

    @Test
    fun anEmbeddedPictureWinsElseTheAlbumFoldersCoverByName() {
        source.add("A/Album/CD1/01 a.flac", tags("a", disc = 1))
        source.add("A/Album/CD1/02 b.flac", tags("b", disc = 1, number = 2, hasCover = true))
        source.images += ImageDocument("img:front", "A/Album/front.png")
        source.images += ImageDocument("img:cover", "A/Album/Cover.JPG")
        source.images += ImageDocument("img:booklet", "A/Album/booklet.jpg")
        scan()
        assertEquals("f:img:cover", store.coverOf("A/Album/CD1/01 a.flac"))
        assertEquals("e:doc:A/Album/CD1/02 b.flac", store.coverOf("A/Album/CD1/02 b.flac"))
    }

    @Test
    fun aNewCoverPictureReachesUnchangedFiles() {
        source.add("A/Album/01 a.flac", tags("a"))
        scan()
        assertEquals(null, store.coverOf("A/Album/01 a.flac"))
        source.images += ImageDocument("img:folder", "A/Album/folder.jpg")
        source.reads.clear()
        val result = scan()
        assertTrue(source.reads.isEmpty())
        assertTrue(result.regrouped)
        assertEquals("f:img:folder", store.coverOf("A/Album/01 a.flac"))
        assertEquals("f:img:folder", store.albums.single().album.coverKey)
    }

    @Test
    fun unreadableFilesAreReportedNotStored() {
        source.add("A/Album/01 a.flac", tags("a"))
        source.add("A/Album/02 broken.flac", null)
        val result = scan()
        assertEquals(1, result.songs)
        assertEquals(1, result.unreadable.size)
        assertEquals(1, store.tracks.size)
    }

    @Test
    fun aFileThatCantBeOpenedDoesntKeepTheOthersOut() {
        source.add("A/Album/01 a.flac", tags("a"))
        source.add("A/Album/02 b.flac", tags("b"))
        source.unopenable["A/Album/02 b.flac"] = java.io.FileNotFoundException("moved")
        val result = scan()
        assertEquals(1, result.read)
        assertEquals(listOf("A/Album/02 b.flac: java.io.FileNotFoundException: moved"), result.unreadable)
        // Openable again, it's read with the next scan.
        source.unopenable.clear()
        assertEquals(1, scan().read)
    }
}
