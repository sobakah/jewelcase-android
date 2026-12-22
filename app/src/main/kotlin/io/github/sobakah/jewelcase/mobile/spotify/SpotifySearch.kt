package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.core.MatchConfidence
import io.github.sobakah.jewelcase.mobile.core.RemoteSong
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Spotify's part of the Search tab (DESIGN.md §7.2), as Jewelcase asks (CONCEPT.md
 * §4.1): one request for songs, albums and artists, each query once while the app runs, 10
 * of each (Development Mode's limit), or one kind chosen before searching, read further 10 at
 * a time on request; each with the library's copy when there is one (a song
 * the matcher is sure of, the same release, an artist of that name). A failed search is no
 * answer: it is asked again next time.
 */
class SpotifySearch(
    private val api: SpotifyApi,
    private val matcher: Matcher,
    /** The library's album key of each album (the same release), or `null`. */
    private val libraryAlbums: suspend (List<SpotifyAlbum>) -> List<String?> = { albums -> albums.map { null } },
    /** The library's artist of this name, or `null`. */
    private val libraryArtist: suspend (String) -> String? = { null },
    /** Where the request counts go (Android's log; nowhere in the JVM tests). */
    private val log: (String) -> Unit = { android.util.Log.i("JcSpotify", it) }
) {
    /** A Spotify song, with the library song it surely is (it then plays from the file). */
    data class Result(val song: SpotifySong, val libraryTrackId: Long?)

    /** A Spotify album, with the library's album that is the same release. */
    data class AlbumResult(val album: SpotifyAlbum, val libraryAlbumKey: String?)

    /** A Spotify artist, with the library's artist of that name. */
    data class ArtistResult(val artist: SpotifyArtist, val libraryArtistKey: String?)

    data class Found(
        val songs: List<Result>,
        val albums: List<AlbumResult>,
        val artists: List<ArtistResult>,
        /** The kinds Spotify has more of (*More From Spotify*). */
        val more: Set<SpotifyKind> = emptySet()
    )

    /** Spotify's answers, kept while the app runs; the library's copies are found anew each time (it may change). */
    private val answers = mutableMapOf<String, SpotifyFound>()

    /** Answers for one kind (chosen before searching, or read further), by query and kind. */
    private val kindAnswers = mutableMapOf<Pair<String, SpotifyKind>, SpotifyFound>()

    /**
     * Spotify's songs, albums and artists for [query] in one request, or only [only]'s (the
     * kind chosen before searching: the owner, 2026-11-25). An answer for all kinds already
     * there serves one kind without asking again. Throws [IOException] (offline,
     * [SpotifyException.RateLimited], …).
     */
    suspend fun search(query: String, only: SpotifyKind? = null): Found {
        val key = query.trim().lowercase()
        if (key.isEmpty()) return Found(emptyList(), emptyList(), emptyList())
        val found = synchronized(answers) {
            if (only == null) answers[key] else kindAnswers[key to only] ?: answers[key]?.of(only)
        } ?: ask(query.trim(), only?.let(::listOf) ?: SpotifyKind.entries, 0).also { answer ->
            synchronized(answers) { if (only == null) answers[key] = answer else kindAnswers[key to only] = answer }
        }
        return withLibrary(found)
    }

    /** The next 10 of [kind] for [query] (one request), after those found so far. */
    suspend fun more(query: String, kind: SpotifyKind): Found {
        val key = query.trim().lowercase()
        val so =
            synchronized(answers) { kindAnswers[key to kind] ?: answers[key]?.of(kind) } ?: return search(query, kind)
        val offset = when (kind) {
            SpotifyKind.Song -> so.songs.size
            SpotifyKind.Album -> so.albums.size
            SpotifyKind.Artist -> so.artists.size
        }
        val next = ask(query.trim(), listOf(kind), offset)
        val merged = SpotifyFound(
            songs = (so.songs + next.songs).distinctBy { it.uri },
            albums = (so.albums + next.albums).distinctBy { it.id },
            artists = (so.artists + next.artists).distinctBy { it.id },
            more = next.more
        )
        synchronized(answers) { kindAnswers[key to kind] = merged }
        return withLibrary(merged)
    }

    private suspend fun ask(query: String, kinds: List<SpotifyKind>, offset: Int): SpotifyFound =
        withContext(Dispatchers.IO) { api.search(query, kinds, offset) }.also {
            api.takeRequestCounts()?.let { counts -> log("search: $counts") }
        }.let { found ->
            // Spotify lists one twice at times; the lists' rows need a key each.
            found.copy(
                songs = found.songs.distinctBy { it.uri },
                albums = found.albums.distinctBy { it.id },
                artists = found.artists.distinctBy { it.id }
            )
        }

    /** Only [kind]'s part of an answer. */
    private fun SpotifyFound.of(kind: SpotifyKind) = SpotifyFound(
        songs = if (kind == SpotifyKind.Song) songs else emptyList(),
        albums = if (kind == SpotifyKind.Album) albums else emptyList(),
        artists = if (kind == SpotifyKind.Artist) artists else emptyList(),
        more = more.intersect(setOf(kind))
    )

    private suspend fun withLibrary(found: SpotifyFound): Found {
        val matches = matcher.find(
            found.songs.map {
                RemoteSong(it.title, it.artists, it.album, it.durationMs.coerceAtLeast(0).toULong(), it.isrc)
            }
        )
        val songs = found.songs.zip(matches) { song, match ->
            Result(song, match?.takeIf { it.confidence == MatchConfidence.SURE }?.trackId)
        }
        val albums = found.albums.zip(libraryAlbums(found.albums), ::AlbumResult)
        val artists = found.artists.map { ArtistResult(it, libraryArtist(it.name)) }
        return Found(songs, albums, artists, found.more)
    }
}
