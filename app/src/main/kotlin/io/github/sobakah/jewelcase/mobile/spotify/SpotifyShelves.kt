package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.core.AlbumFacts
import io.github.sobakah.jewelcase.mobile.core.albumsInLibrary
import io.github.sobakah.jewelcase.mobile.library.db.ShelfDao
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistReleaseEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the shelves keep between syncs (the settings in the app). */
interface ShelfMemory {
    /** "total:newest id" of the saved albums' first page when they were last read. */
    suspend fun savedAlbumsSignature(): String?

    suspend fun setSavedAlbumsSignature(signature: String?)
}

/**
 * Spotify's saved albums and followed artists, shown apart from the library (CONCEPT.md §9.8,
 * the owner's choice: as on the desktop).
 * - With each sync: the saved albums only when their first page changed (the total, the newest),
 *   as for Liked Songs; the followed artists (a page per 50; `user-follow-read`, older logins
 *   answer 403 and the shelf asks to connect again).
 * - Saved albums the library has (Rust `albums_in_library`: barcode, else artists and title,
 *   else artists, year, song count) are marked, and the shelf leaves them out.
 * - An album's songs when its page opens, kept while the app runs.
 * - An artist's releases when their page opens: the first 10 (one request), kept a week;
 *   *Show All Releases* reads the rest, *Ask Spotify Again* reads as many again. Jewelcase's
 *   rule: the artist requests are what Spotify blocks first.
 */
class SpotifyShelves(
    private val api: SpotifyApi,
    private val dao: ShelfDao,
    private val memory: ShelfMemory,
    private val clock: () -> Long = System::currentTimeMillis
) {
    data class Result(val savedAlbums: Int, val albumsRead: Boolean, val followedArtists: Int?)

    private val songs = mutableMapOf<String, List<SpotifyAlbumSong>>()
    private val reading = Mutex()

    /** After the playlists, in each sync. `followedArtists` null: the login lacks the permission. */
    suspend fun sync(): Result = withContext(Dispatchers.IO) {
        val first = api.savedAlbumsFirstPage()
        val signature = "${first.total}:${first.items.firstOrNull()?.id.orEmpty()}"
        val albumsRead = signature != memory.savedAlbumsSignature()
        if (albumsRead) {
            val known = dao.allAlbums().associateBy { it.id }
            val all = first.items + api.savedAlbumsRest(first)
            dao.replaceSaved(
                all.distinctBy { it.id }.mapIndexed { position, album ->
                    album.toEntity(savedPosition = position, inLibrary = known[album.id]?.inLibrary ?: false)
                }
            )
            memory.setSavedAlbumsSignature(signature)
        }
        val followed = try {
            api.followedArtists().second
        } catch (e: SpotifyException.Status) {
            if (e.status != 403) throw e
            null
        }
        if (followed != null) {
            val known = dao.allArtists().associateBy { it.id }
            dao.replaceFollowed(
                followed.distinctBy { it.id }.mapIndexed { position, artist ->
                    SpotifyArtistEntity(
                        id = artist.id,
                        name = artist.name,
                        imageUrl = artist.imageUrl,
                        genres = artist.genres,
                        followedPosition = position,
                        releasesReadAt = known[artist.id]?.releasesReadAt,
                        releasesTotal = known[artist.id]?.releasesTotal
                    )
                }
            )
        }
        markInLibrary()
        Result(first.total, albumsRead, followed?.size)
    }

    /** Which Spotify albums the library has (after a sync, a scan, or reading releases). */
    suspend fun markInLibrary() = withContext(Dispatchers.Default) {
        val artists = dao.libraryAlbumArtists().groupBy({ it.albumKey }, { it.name })
        val library = dao.libraryAlbumFacts().map {
            AlbumFacts(it.title, artists[it.key].orEmpty(), it.year, it.trackCount.toUInt(), it.barcode)
        }
        val spotify = dao.allAlbums()
        if (spotify.isEmpty()) return@withContext
        val found = albumsInLibrary(
            library,
            spotify.map { AlbumFacts(it.name, it.artists, it.year, it.trackCount.toUInt(), it.upc) }
        )
        spotify.zip(found).forEach { (album, inLibrary) ->
            if (album.inLibrary != inLibrary) dao.setInLibrary(album.id, inLibrary)
        }
    }

    /** An album's songs (one request the first time while the app runs). Throws as [SpotifyApi]. */
    suspend fun albumSongs(id: String): List<SpotifyAlbumSong> {
        synchronized(songs) { songs[id] }?.let { return it }
        val (album, list) = withContext(Dispatchers.IO) { api.album(id) }
        val known = dao.albumNow(id)
        dao.upsertAlbums(listOf(album.toEntity(known?.savedPosition, known?.inLibrary ?: false)))
        synchronized(songs) { songs[id] = list }
        return list
    }

    /** The artist, asked of Spotify when not followed nor seen before. Throws as [SpotifyApi]. */
    suspend fun artist(id: String): SpotifyArtistEntity {
        dao.artistNow(id)?.let { return it }
        val artist = withContext(Dispatchers.IO) { api.artist(id) }
        val entity =
            SpotifyArtistEntity(artist.id, artist.name, artist.imageUrl, artist.genres, followedPosition = null)
        dao.upsertArtists(listOf(entity))
        return entity
    }

    /**
     * The artist's releases: nothing asked when [force] is off and some were read within a week
     * (and, for [all], every one of them is kept); else the first page, or every page for
     * [all], or as many as are kept for [force]. Throws as [SpotifyApi].
     */
    suspend fun releases(artistId: String, all: Boolean = false, force: Boolean = false) = reading.withLock {
        val artist = artist(artistId)
        val kept = dao.releaseCount(artistId)
        val fresh = artist.releasesReadAt?.let { clock() - it < WEEK_MS } == true
        val complete = artist.releasesTotal?.let { kept >= it } == true
        if (!force && fresh && (!all || complete)) return@withLock
        val wanted = when {
            all -> Int.MAX_VALUE
            force -> maxOf(kept, PAGE)
            else -> PAGE
        }
        val read = mutableListOf<SpotifyAlbum>()
        var total = 0
        withContext(Dispatchers.IO) {
            var offset = 0
            do {
                val page = api.artistReleases(artistId, offset)
                read += page.items
                total = page.total
                offset += page.items.size
            } while (page.next != null && page.items.isNotEmpty() && read.size < wanted)
        }
        val known = dao.allAlbums().associateBy { it.id }
        val albums = read.distinctBy { it.id }
        dao.upsertAlbums(albums.map { it.toEntity(known[it.id]?.savedPosition, known[it.id]?.inLibrary ?: false) })
        dao.clearReleases(artistId)
        dao.insertReleases(
            albums.mapIndexed { position, album ->
                SpotifyArtistReleaseEntity(artistId, position, album.id)
            }
        )
        dao.setReleasesRead(artistId, clock(), total)
        markInLibrary()
    }

    /** Disconnect: Spotify's albums and artists go with the account. */
    suspend fun forget() {
        dao.forgetAccount()
        memory.setSavedAlbumsSignature(null)
        synchronized(songs) { songs.clear() }
    }

    private fun SpotifyAlbum.toEntity(savedPosition: Int?, inLibrary: Boolean) = SpotifyAlbumEntity(
        id = id,
        name = name,
        artists = artists,
        artistIds = artistIds,
        year = year,
        albumType = albumType,
        trackCount = trackCount,
        imageUrl = imageUrl,
        largeImageUrl = largeImageUrl,
        upc = upc,
        savedPosition = savedPosition,
        inLibrary = inLibrary
    )

    companion object {
        const val PAGE = 10
        const val WEEK_MS = 7L * 24 * 3600 * 1000
    }
}
