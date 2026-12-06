package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.KeptDao
import io.github.sobakah.jewelcase.mobile.ui.covers.CoverThumbnails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the app keeps to ask online sources less and to be quicker, by kind (Settings → *Kept on This Phone*). */
enum class KeptKind {
    /** Spotify's covers and Deezer's artist pictures: Coil's disk cache. */
    Pictures,

    /** The small copies of covers in songs ([CoverThumbnails]). */
    CoverThumbnails,

    /** Artists' releases, albums' songs, songs' albums and artists. */
    Spotify,

    /** Spotify songs' lyrics from LRCLIB, and the songs it doesn't have. */
    Lyrics,

    /** Lyrics romanized on the phone. */
    Romanized,

    /** Artists' text and links from MusicBrainz and Wikipedia (*About*). */
    About,

    /** Artists' pictures found on Deezer, and the artists it had none for; chosen ones stay. */
    ArtistPictures
}

/** How much of a kind is kept: entries (`null` where not counted) and bytes (`null`: rows in the database). */
data class KeptAmount(val count: Int?, val bytes: Long?) {
    val empty get() = count == 0 || (count == null && bytes == 0L)
}

/**
 * Counts and clears what the app keeps; nothing of the user's own (saved albums, followed
 * artists, chosen pictures, playlists, the library's covers). Clearing a kind also forgets what
 * is held of it in memory ([forget]).
 */
class KeptData(
    private val dao: KeptDao,
    private val thumbnails: CoverThumbnails,
    /** Coil's disk cache: its bytes, and clearing it (with the memory cache). */
    private val imageBytes: () -> Long,
    private val clearImages: () -> Unit,
    private val forget: (KeptKind) -> Unit = {}
) {
    suspend fun amount(kind: KeptKind): KeptAmount = withContext(Dispatchers.IO) {
        when (kind) {
            KeptKind.Pictures -> KeptAmount(null, imageBytes())
            KeptKind.CoverThumbnails -> thumbnails.usage().let { (count, bytes) -> KeptAmount(count, bytes) }
            KeptKind.Spotify -> KeptAmount(dao.spotifyCount(), null)
            KeptKind.Lyrics -> KeptAmount(dao.lyricsCount(), null)
            KeptKind.Romanized -> KeptAmount(dao.romanizedCount(), null)
            KeptKind.About -> KeptAmount(dao.aboutCount(), null)
            KeptKind.ArtistPictures -> KeptAmount(dao.pictureCount(), null)
        }
    }

    suspend fun clear(kind: KeptKind) = withContext(Dispatchers.IO) {
        when (kind) {
            KeptKind.Pictures -> clearImages()
            KeptKind.CoverThumbnails -> thumbnails.clear()
            KeptKind.Spotify -> dao.clearSpotify()
            KeptKind.Lyrics -> dao.clearLyrics()
            KeptKind.Romanized -> dao.clearRomanized()
            KeptKind.About -> dao.clearAbout()
            KeptKind.ArtistPictures -> dao.clearPictures()
        }
        forget(kind)
    }
}
