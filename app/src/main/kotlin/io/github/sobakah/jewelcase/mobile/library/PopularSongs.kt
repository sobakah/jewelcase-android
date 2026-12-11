package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.core.LocalSong
import io.github.sobakah.jewelcase.mobile.core.MatchConfidence
import io.github.sobakah.jewelcase.mobile.core.RemoteSong
import io.github.sobakah.jewelcase.mobile.core.spotifySearchQueries
import io.github.sobakah.jewelcase.mobile.library.db.DeezerArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.DeezerPopularEntity
import io.github.sobakah.jewelcase.mobile.library.db.DeezerSpotifyMatchEntity
import io.github.sobakah.jewelcase.mobile.library.db.PopularDao
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySong
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The Deezer part of an artist page's Popular section (Jewelcase's `popular_songs`, CONCEPT.md
 * §4.2): their most popular songs on Deezer, Deezer's own ranking (Spotify has no top tracks for
 * apps in Development Mode). The page's other part, the songs played most, is the play log's
 * (`StatsDao.artistMostPlayed`).
 *
 * - The Deezer artist is found as Jewelcase does (`deezer_artist`): through the barcode of one of
 *   their Spotify albums, else by name as for pictures ([DeezerPick]); kept for good, a miss a week.
 * - Their top list is kept a day, and kept on while Deezer can't be asked.
 * - A song that isn't in the library is found on Spotify only when it's played ([findOnSpotify]):
 *   its ISRC from Deezer, then Spotify's search, so a page costs no Spotify requests. Found, it is
 *   kept (Spotify's data: until *Keep Spotify's Data* runs out); a miss isn't.
 */
class PopularSongs(
    private val deezer: DeezerSource,
    private val store: PopularDao,
    /** Spotify's song search, blocking ([io.github.sobakah.jewelcase.mobile.spotify.SpotifyApi.searchSongs]). */
    private val searchSpotify: (String) -> List<SpotifySong>,
    /** The library's matching of one song from elsewhere ([io.github.sobakah.jewelcase.mobile.matching.Matcher.compare]). */
    private val compare: suspend (LocalSong, List<RemoteSong>) -> List<MatchConfidence?>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }
) {
    /**
     * An artist page's artist: [key] is a Spotify artist's ID, else "name:" and the name in lower
     * case ([keyFor]); [titles] are their album titles and [upcs] their Spotify albums' barcodes,
     * to tell artists of one name apart.
     */
    data class Artist(val key: String, val name: String, val titles: List<String>, val upcs: List<String>)

    private val asking = Mutex()
    private var last = Long.MIN_VALUE / 2

    /**
     * Their most popular songs on Deezer, most popular first; none when Deezer has no artist
     * clearly theirs. Throws [IOException] when Deezer can't be asked and nothing is kept.
     */
    suspend fun deezerTop(artist: Artist): List<DeezerSong> = asking.withLock {
        val id = deezerArtist(artist) ?: return@withLock emptyList()
        val kept = store.top(id)
        if (kept != null && clock() - kept.readAt < TOP_KEPT_MS) return@withLock DeezerTop.fromJson(kept.songs)
        try {
            val songs = DeezerTop.parse(request { artistTop(id, SHOWN) })
            store.saveTop(DeezerPopularEntity(id, DeezerTop.toJson(songs), clock()))
            songs
        } catch (e: IOException) {
            // Deezer can't be asked now: the list from before, if any.
            kept?.let { DeezerTop.fromJson(it.songs) } ?: throw e
        }
    }

    /** The songs of [songs] found on Spotify before (and still kept), by Deezer's song ID. */
    suspend fun foundBefore(songs: List<DeezerSong>): Map<Long, QueueSong.Stream> = if (songs.isEmpty()) {
        emptyMap()
    } else {
        store.matches(
            songs.map {
                it.id
            }
        ).associate { it.deezerSongId to it.song() }
    }

    /**
     * [song] on Spotify, to stream: as found before, else by its ISRC from Deezer and Spotify's
     * search (Jewelcase's `find_song`); null when Spotify has no version the library's matching
     * takes for it. Throws [IOException] when Spotify can't be asked.
     */
    suspend fun findOnSpotify(song: DeezerSong): QueueSong.Stream? {
        store.matches(listOf(song.id)).firstOrNull()?.let { return it.song() }
        // Without its ISRC (Deezer can't be asked), the search goes by title and artist.
        val isrc = try {
            asking.withLock { DeezerTop.isrc(request { track(song.id) }) }
        } catch (_: IOException) {
            null
        }
        val found = search(song, isrc) ?: return null
        store.saveMatch(
            DeezerSpotifyMatchEntity(
                deezerSongId = song.id,
                uri = found.uri,
                title = found.title,
                artists = found.artists,
                album = found.album,
                durationMs = found.durationMs,
                imageUrl = found.imageUrl,
                keptAt = clock()
            )
        )
        return QueueSong.Stream(found.uri, found.title, found.artists, found.album, found.durationMs, found.imageUrl)
    }

    /**
     * From the most exact query to the most forgiving, [SEARCH_PAUSE_MS] apart, stopping at a
     * sure one; the best of all results by sureness, then by the closest length.
     */
    private suspend fun search(song: DeezerSong, isrc: String?): SpotifySong? {
        val wanted = LocalSong(
            trackId = 0,
            title = song.title,
            artist = song.artist,
            albumArtist = song.artist,
            album = song.album,
            durationMs = song.durationMs.coerceAtLeast(0).toULong(),
            isrcs = listOfNotNull(isrc),
            format = ""
        )
        val queries = listOfNotNull(isrc?.let { "isrc:$it" }) +
            spotifySearchQueries(song.title, song.artist.takeIf { it.isNotEmpty() }, null)
        val results = mutableListOf<Pair<SpotifySong, MatchConfidence>>()
        for ((i, query) in queries.withIndex()) {
            if (i > 0) sleep(SEARCH_PAUSE_MS)
            val found = withContext(Dispatchers.IO) { searchSpotify(query) }.filter { !it.isLocal && it.isPlayable }
            val confidences = compare(
                wanted,
                found.map {
                    RemoteSong(it.title, it.artists, it.album, it.durationMs.coerceAtLeast(0).toULong(), it.isrc)
                }
            )
            found.zip(confidences).forEach { (result, confidence) -> confidence?.let { results += result to it } }
            if (confidences.any { it == MatchConfidence.SURE }) break
        }
        return results.minWithOrNull(
            compareBy({ it.second != MatchConfidence.SURE }, { abs(it.first.durationMs - song.durationMs) })
        )?.first
    }

    /** The Deezer artist kept under the page's key, else looked for, and kept. */
    private suspend fun deezerArtist(artist: Artist): Long? {
        store.deezerArtist(artist.key)?.let { kept ->
            if (kept.deezerId != null) return kept.deezerId
            if (clock() - kept.checkedAt < MISS_KEPT_MS) return null
        }
        val id = byBarcode(artist) ?: byName(artist)
        store.saveDeezerArtist(DeezerArtistEntity(artist.key, id, clock()))
        return id
    }

    /** Through one of their albums' barcodes: the same on Deezer and Spotify. */
    private suspend fun byBarcode(artist: Artist): Long? {
        for (upc in artist.upcs.distinct().take(UPC_TRIES)) {
            val album = try {
                request { albumByUpc(upc) }
            } catch (_: Deezer.NotFound) {
                continue
            }
            DeezerTop.artistInAlbum(album, artist.name)?.let { return it }
        }
        return null
    }

    /** As for pictures: one artist of exactly the name; of several, the one sharing their albums, or one far better known. */
    private suspend fun byName(artist: Artist): Long? {
        val found = DeezerPick.artistsNamed(request { searchArtists(artist.name) }, artist.name)
        val wanted = if (found.size > 1) artist.titles.map(DeezerPick::albumKey).distinct() else emptyList()
        val ranked = found.take(DeezerPick.COMPARED).map { candidate ->
            val overlap = if (found.size == 1 || wanted.isEmpty()) {
                0
            } else {
                DeezerPick.albumOverlap(request { artistAlbums(candidate.id) }, wanted)
            }
            overlap to candidate
        }
        return DeezerPick.pick(ranked)?.id
    }

    private suspend fun <T> request(call: DeezerSource.() -> T): T {
        val wait = last + INTERVAL_MS - clock()
        if (wait > 0) sleep(wait)
        try {
            return withContext(Dispatchers.IO) { deezer.call() }
        } finally {
            last = clock()
        }
    }

    private fun DeezerSpotifyMatchEntity.song() = QueueSong.Stream(uri, title, artists, album, durationMs, imageUrl)

    companion object {
        /** Songs in each part of the section (Jewelcase's `SHOWN`, `POPULAR_SONGS`). */
        const val SHOWN = 5

        /** Between Deezer requests (Jewelcase's `DEEZER_INTERVAL`; Deezer allows 50 in 5 seconds). */
        const val INTERVAL_MS = 250L

        /** Between Spotify searches for one song. */
        const val SEARCH_PAUSE_MS = 250L
        const val TOP_KEPT_MS = 24L * 3600 * 1000
        const val MISS_KEPT_MS = 7L * 24 * 3600 * 1000

        /** Barcodes tried to find an artist (Jewelcase's `UPC_TRIES`). */
        const val UPC_TRIES = 3

        /**
         * A Spotify artist page's artist, once the page has asked Spotify for their releases
         * ([asked] true, whether that worked or not): their barcodes find the Deezer artist,
         * which is kept for good, so it isn't chosen by name alone while they're on their way.
         */
        suspend fun spotifyArtist(
            id: String,
            name: String,
            asked: Flow<Boolean>,
            releases: suspend () -> List<SpotifyAlbumEntity>
        ): Artist {
            asked.first { it }
            val known = releases()
            return Artist(id, name, known.map { it.name }, known.mapNotNull { it.upc })
        }

        /** Where an artist's Deezer artist is kept: their Spotify ID, else "name:" and the name. */
        fun keyFor(spotifyId: String?, name: String) = spotifyId ?: "name:${name.trim().lowercase()}"
    }
}
