package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.core.AlbumFacts
import io.github.sobakah.jewelcase.mobile.core.libraryAlbumsFor
import io.github.sobakah.jewelcase.mobile.library.db.ShelfDao
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumSongsEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyTrackLinksEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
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
 * - Saved albums the library has (Rust `library_albums_for`: barcode, else artists and title,
 *   else artists, year, song count) are marked, and the shelf leaves them out.
 * - An album's songs when its page opens, kept 90 days (they hardly change; Jewelcase's rule).
 * - A song's album and artists (*Go to Album*, *Go to Artist*), kept for good.
 * - An artist's releases when their page opens: the first 10 (one request), kept a week;
 *   *Show All Releases* reads the rest, *Ask Spotify Again* reads as many again. Jewelcase's
 *   rule: the artist requests are what Spotify blocks first.
 */
class SpotifyShelves(
    private val api: SpotifyApi,
    private val dao: ShelfDao,
    private val memory: ShelfMemory,
    private val clock: () -> Long = System::currentTimeMillis,
    /** lyrembed's aliases from the desktop's sync (docs/SYNC.md); empty: none. */
    private val aliases: suspend () -> String = { "" }
) {
    data class Result(val savedAlbums: Int, val albumsRead: Boolean, val followedArtists: Int?)

    private val songs = mutableMapOf<String, List<SpotifyAlbumSong>>()
    private val reading = Mutex()

    /** One artist asked for at a time: a page's releases and its follow check ask together. */
    private val knowing = Mutex()

    /** "album:<id>", "artist:<id>", "details:<id>" (there are none): asked of Spotify (or changed) while the app runs. */
    private val checked = mutableSetOf<String>()

    /** "album:<id>", "artist:<id>": saved or followed here while the app runs; a check's answer then is late. */
    private val changedHere = mutableSetOf<String>()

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
        val spotify = dao.allAlbums()
        if (spotify.isEmpty()) return@withContext
        val (_, library) = libraryFacts()
        val found = libraryAlbumsFor(library, spotify.map { it.facts() }, aliases())
        spotify.zip(found).forEach { (album, index) ->
            val inLibrary = index != null
            if (album.inLibrary != inLibrary) dao.setInLibrary(album.id, inLibrary)
        }
    }

    /**
     * The library's album that is the same release as this Spotify album, if any (*Go to
     * Album*). Reads the album first, with its barcode (its page needs the songs anyway). Throws
     * as [SpotifyApi].
     */
    suspend fun libraryAlbumKey(albumId: String): String? {
        albumSongs(albumId)
        val album = dao.albumNow(albumId) ?: return null
        return withContext(Dispatchers.Default) {
            val (keys, library) = libraryFacts()
            libraryAlbumsFor(library, listOf(album.facts()), aliases()).single()?.let { keys[it.toInt()] }
        }
    }

    /**
     * The library's album that is each of these Spotify albums (a search's), by the saved
     * albums' rule; `null` where none is.
     */
    suspend fun libraryAlbumKeys(albums: List<SpotifyAlbum>): List<String?> {
        if (albums.isEmpty()) return emptyList()
        return withContext(Dispatchers.Default) {
            val (keys, library) = libraryFacts()
            val facts = albums.map { AlbumFacts(it.name, it.artists, it.year, it.trackCount.toUInt(), it.upc) }
            libraryAlbumsFor(library, facts, aliases()).map { index -> index?.let { keys[it.toInt()] } }
        }
    }

    /** An artist found by a search, kept as a known artist before its page opens (no request there). */
    suspend fun remember(artist: SpotifyArtist) {
        val known = dao.artistNow(artist.id)
        if (known == null || known.lacksDetails) dao.upsertArtists(listOf(artist.toEntity(known)))
    }

    /**
     * Spotify's artists of exactly this name (one search, when asked for: choosing a picture),
     * kept as known artists (a followed one's entry stays as it is). Throws as [SpotifyApi].
     */
    suspend fun artistsNamed(name: String): List<SpotifyArtistEntity> {
        val found = withContext(Dispatchers.IO) { api.searchArtists(name) }
        val known = dao.allArtists().associateBy { it.id }
        val entities = found.map { artist ->
            known[artist.id]?.takeUnless { it.lacksDetails } ?: artist.toEntity(known[artist.id])
        }
        dao.upsertArtists(entities.filter { it != known[it.id] })
        return entities
    }

    /**
     * The picture of Spotify's first artist of exactly this name (one search); null: none. The
     * artist isn't kept as a known one: they may be a namesake, whom *Go to Artist* and *Follow*
     * would then take for the song's. Throws as [SpotifyApi].
     */
    suspend fun pictureNamed(name: String): String? =
        withContext(Dispatchers.IO) { api.searchArtists(name) }.firstOrNull()?.imageUrl

    /**
     * A Spotify artist of this name the app knows, without asking: a followed one, else the only
     * one of the name ([ShelfDao.knownNamed]; of several namesakes none).
     */
    suspend fun knownArtistNamed(name: String): String? = dao.knownNamed(name).first()?.id

    /** The library's albums as Rust compares them, and their keys in the same order. */
    private suspend fun libraryFacts(): Pair<List<String>, List<AlbumFacts>> {
        val artists = dao.libraryAlbumArtists().groupBy({ it.albumKey }, { it.name })
        val rows = dao.libraryAlbumFacts()
        return rows.map { it.key } to rows.map {
            AlbumFacts(it.title, artists[it.key].orEmpty(), it.year, it.trackCount.toUInt(), it.barcode)
        }
    }

    private fun SpotifyAlbumEntity.facts() = AlbumFacts(name, artists, year, trackCount.toUInt(), upc)

    /** An album's songs: kept (90 days) with the album, else one request. Throws as [SpotifyApi]. */
    suspend fun albumSongs(id: String): List<SpotifyAlbumSong> {
        // Without its album (just cleared in Settings) the page would have songs and no name.
        if (dao.albumNow(id) == null) return readAlbum(id)
        synchronized(songs) { songs[id] }?.let { return it }
        dao.albumSongs(id)
            ?.takeIf { clock() - it.readAt in 0 until ALBUM_SONGS_MS }
            ?.let { KeptJson.decodeSongs(it.songs) }
            ?.let { kept ->
                synchronized(songs) { songs[id] = kept }
                return kept
            }
        return readAlbum(id)
    }

    private suspend fun readAlbum(id: String): List<SpotifyAlbumSong> {
        val (album, list) = withContext(Dispatchers.IO) { api.album(id) }
        // Read only now: the album may have been saved while it was asked for.
        val known = dao.albumNow(id)
        dao.upsertAlbums(listOf(album.toEntity(known?.savedPosition, known?.inLibrary ?: false)))
        dao.saveAlbumSongs(SpotifyAlbumSongsEntity(id, KeptJson.encodeSongs(list), clock()))
        synchronized(songs) { songs[id] = list }
        return list
    }

    /** A song's album ID and artists as kept, if they are. */
    suspend fun keptLinks(trackId: String): Pair<String?, List<Pair<String, String>>>? {
        val kept = dao.trackLinks(trackId) ?: return null
        return KeptJson.decodeArtists(kept.artists)?.let { kept.albumId to it }
    }

    suspend fun keepLinks(trackId: String, albumId: String?, artists: List<Pair<String, String>>) =
        dao.saveTrackLinks(SpotifyTrackLinksEntity(trackId, albumId, KeptJson.encodeArtists(artists), clock()))

    /** Settings cleared what's kept: the songs held while the app runs go too. */
    fun forgetKept() = synchronized(songs) { songs.clear() }

    /**
     * The artist, asked of Spotify when not followed nor seen before, or when only the name is left
     * of them: that does then if Spotify doesn't answer, and one who really has no more is asked
     * about once while the app runs. Throws as [SpotifyApi].
     */
    suspend fun artist(id: String): SpotifyArtistEntity = knowing.withLock {
        val known = dao.artistNow(id)
        val none = "details:$id"
        if (known != null && (!known.lacksDetails || synchronized(checked) { none in checked })) return@withLock known
        val artist = try {
            withContext(Dispatchers.IO) { api.artist(id) }
        } catch (e: java.io.IOException) {
            // A refusal (4xx) would come again; anything else may pass.
            if (e is SpotifyException.Status && e.status < 500) synchronized(checked) { checked += none }
            return@withLock known ?: throw e
        }
        // Read again: followed here while it was asked.
        val entity = artist.toEntity(dao.artistNow(id))
        if (entity.lacksDetails) synchronized(checked) { checked += none }
        dao.upsertArtists(listOf(entity))
        entity
    }

    /** Only the name is left (what's kept was cleared), or Spotify has no more. The sync reads followed ones. */
    private val SpotifyArtistEntity.lacksDetails
        get() = followedPosition == null && imageUrl == null && genres.isEmpty()

    /** With what the app knows of the artist by itself ([known]): followed, and which releases are kept. */
    private fun SpotifyArtist.toEntity(known: SpotifyArtistEntity?) = SpotifyArtistEntity(
        id = id,
        name = name,
        imageUrl = imageUrl,
        genres = genres,
        followedPosition = known?.followedPosition,
        releasesReadAt = known?.releasesReadAt,
        releasesTotal = known?.releasesTotal
    )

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

    /**
     * Saves an album or takes it out of the saved ones on Spotify (DESIGN.md §5.3; Jewelcase's
     * Save button), then here at once: a saved one is first on the shelf. The album must be
     * known (its page read it). Throws as [SpotifyApi]: a 403 is an older login without the
     * permission. Finished even when the page that asked closes meanwhile: Spotify has it then.
     */
    suspend fun setSaved(albumId: String, saved: Boolean) = change("album", albumId) {
        withContext(Dispatchers.IO) { api.setInLibrary(listOf("spotify:album:$albumId"), saved) }
        if (saved) dao.saveFirst(albumId) else dao.unsave(albumId)
    }

    /** Follows or unfollows an artist on Spotify, then here at once (followed: first). Throws as [setSaved]. */
    suspend fun setFollowed(artistId: String, followed: Boolean) = change("artist", artistId) {
        withContext(Dispatchers.IO) { api.setInLibrary(listOf("spotify:artist:$artistId"), followed) }
        if (followed) dao.followFirst(artistId) else dao.unfollow(artistId)
    }

    private suspend fun change(kind: String, id: String, send: suspend () -> Unit) = withContext(NonCancellable) {
        synchronized(checked) {
            checked += "$kind:$id"
            changedHere += "$kind:$id"
        }
        send()
    }

    /**
     * Whether the album is saved, asked of Spotify once while the app runs (the Spotify app may
     * have changed it since the last sync; Jewelcase asks as a page opens). Errors leave what
     * the sync read.
     */
    suspend fun checkSaved(albumId: String) = check("album", albumId) { on ->
        if (on) dao.saveFirst(albumId) else dao.unsave(albumId)
    }

    /** Whether the artist is followed, asked once while the app runs, as [checkSaved]. */
    suspend fun checkFollowed(artistId: String) = check("artist", artistId) { on ->
        if (on) dao.followFirst(artistId) else dao.unfollow(artistId)
    }

    private suspend fun check(kind: String, id: String, store: suspend (Boolean) -> Unit) {
        if (!synchronized(checked) { checked.add("$kind:$id") }) return
        val on = try {
            withContext(Dispatchers.IO) { api.inLibrary("spotify:$kind:$id") }
        } catch (e: SpotifyException.Status) {
            // Refused (4xx: a login without the permission) would be refused again; 5xx may pass.
            if (e.status >= 500) synchronized(checked) { checked -= "$kind:$id" }
            return
        } catch (e: java.io.IOException) {
            synchronized(checked) { checked -= "$kind:$id" }
            return
        }
        // Saved or followed here while it was asked: the answer may be from before.
        if (synchronized(checked) { "$kind:$id" in changedHere }) return
        store(on)
    }

    /** Disconnect: Spotify's albums and artists go with the account, but for the artists' names. */
    suspend fun forget() {
        dao.forgetAccount()
        memory.setSavedAlbumsSignature(null)
        synchronized(songs) { songs.clear() }
        synchronized(checked) {
            checked.clear()
            changedHere.clear()
        }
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
        const val ALBUM_SONGS_MS = 90L * 24 * 3600 * 1000
    }
}
