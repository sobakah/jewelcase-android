package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.KeptDao
import io.github.sobakah.jewelcase.mobile.library.db.KeptRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** What the app keeps to ask online sources less and to be quicker, by kind (Settings → *Kept on This Phone*). */
enum class KeptKind {
    /** Spotify's covers and Deezer's artist pictures: Coil's disk cache. */
    Pictures,

    /** The small copies of covers in songs (`CoverThumbnails`). */
    CoverThumbnails,

    /** Artists' releases, albums' songs, songs' albums and artists, pictures looked up for plays. */
    Spotify,

    /** Spotify songs' lyrics from LRCLIB, and the songs it doesn't have. */
    Lyrics,

    /** Lyrics romanized on the phone. */
    Romanized,

    /** Artists' text and links from MusicBrainz and Wikipedia (*About*). */
    About,

    /** Artists' pictures found on Deezer, and the artists it had none for; chosen ones stay. */
    ArtistPictures,

    /** Artists' most popular songs on Deezer (artist pages' Popular sections). */
    Popular
}

/** *Clear Older Data*: what was kept longer ago than this goes, of every kind. */
enum class KeptAge(val ms: Long) {
    Week(7L * DAY_MS),
    Month(30L * DAY_MS),
    ThreeMonths(90L * DAY_MS),
    Year(365L * DAY_MS)
}

private const val DAY_MS = 24L * 3600 * 1000

/** How long Spotify's answers and pictures are kept ([days] 0: for good); Settings → Online. */
enum class SpotifyKeep(val days: Int) {
    Week(7),
    Month(30),
    ThreeMonths(90),
    ForGood(0);

    companion object {
        /** A stored number of days: its own choice, else the next longer one; none: a month. */
        fun fromDays(days: Int?): SpotifyKeep = when {
            days == null -> Month
            days <= 0 -> ForGood
            else -> entries.firstOrNull { it != ForGood && it.days >= days } ?: ForGood
        }
    }
}

/** How much is kept: entries, and bytes (for the database, about as much as their text). */
data class KeptAmount(val count: Int, val bytes: Long) {
    val empty get() = count == 0

    operator fun plus(other: KeptAmount) = KeptAmount(count + other.count, bytes + other.bytes)

    companion object {
        val NONE = KeptAmount(0, 0)
    }
}

/**
 * Counts and clears what the app keeps, all of a kind or what was kept before a time (Unix ms);
 * nothing of the user's own (saved albums, followed artists, chosen pictures, playlists, the
 * library's covers). Clearing a kind also forgets what is held of it in memory ([forget]); once
 * begun it's finished, also when Settings closes meanwhile.
 */
class KeptData(
    private val dao: KeptDao,
    private val thumbnails: KeptFiles,
    /** Coil's disk cache folder. */
    private val images: KeptFiles,
    /** Coil's caches cleared as a whole (its disk cache's own way, and the memory cache). */
    private val clearAllImages: () -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val forget: (KeptKind) -> Unit = {}
) {
    suspend fun amount(kind: KeptKind, before: Long = Long.MAX_VALUE): KeptAmount = withContext(Dispatchers.IO) {
        when (kind) {
            KeptKind.Pictures -> images.amount(before)

            KeptKind.CoverThumbnails -> thumbnails.amount(before)

            KeptKind.Spotify ->
                dao.albumSongs(before).amount() + dao.trackLinks(before).amount() + dao.releases(before).amount() +
                    dao.popularMatches(before).amount() + dao.playPictures(before).amount() +
                    dao.versions(before).amount()

            KeptKind.Lyrics -> dao.lyrics(before).amount()

            KeptKind.Romanized -> dao.romanizedRows(before).amount()

            KeptKind.About -> dao.about(before).amount()

            KeptKind.ArtistPictures -> dao.pictures(before).amount()

            KeptKind.Popular -> dao.popular(before).amount()
        }
    }

    /** Every kind together. */
    suspend fun total(before: Long = Long.MAX_VALUE): KeptAmount =
        KeptKind.entries.fold(KeptAmount.NONE) { sum, kind -> sum + amount(kind, before) }

    /** The time [age] ago: what was kept before it is older. */
    fun cutoff(age: KeptAge) = clock() - age.ms

    suspend fun clear(kind: KeptKind, before: Long = Long.MAX_VALUE) = withContext(Dispatchers.IO + NonCancellable) {
        when (kind) {
            KeptKind.Pictures -> if (before == Long.MAX_VALUE) clearAllImages() else images.clear(before)
            KeptKind.CoverThumbnails -> thumbnails.clear(before)
            KeptKind.Spotify -> dao.clearSpotify(before)
            KeptKind.Lyrics -> dao.clearLyrics(before)
            KeptKind.Romanized -> dao.clearRomanized(before)
            KeptKind.About -> dao.clearAbout(before)
            KeptKind.ArtistPictures -> dao.clearPictures(before)
            KeptKind.Popular -> dao.clearPopular(before)
        }
        forget(kind)
    }

    /**
     * What Spotify told longer ago than [keep] allows goes (its answers, and the pictures in
     * Coil's cache, which holds Spotify's covers): Spotify's Developer Terms allow keeping them
     * only for a while. Returns how many entries went.
     */
    suspend fun expireSpotify(keep: SpotifyKeep): Int {
        if (keep == SpotifyKeep.ForGood) return 0
        val before = clock() - keep.days * DAY_MS
        var gone = 0
        amount(KeptKind.Spotify, before).count.takeIf { it > 0 }?.let {
            clear(KeptKind.Spotify, before)
            gone += it
        }
        amount(KeptKind.Pictures, before).count.takeIf { it > 0 }?.let {
            clear(KeptKind.Pictures, before)
            gone += it
        }
        return gone
    }

    /** *Clear Older Data*: what was kept more than [age] ago, of every kind. */
    suspend fun clearOlder(age: KeptAge) = withContext(NonCancellable) {
        val before = cutoff(age)
        KeptKind.entries.forEach { clear(it, before) }
    }

    private fun KeptRows.amount() = KeptAmount(count, bytes)
}
