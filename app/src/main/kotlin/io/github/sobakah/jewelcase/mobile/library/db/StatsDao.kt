package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import java.util.Locale
import kotlinx.coroutines.flow.Flow

/** The play log for the listening statistics (Jewelcase's `play_log`, CONCEPT.md §6.3). */
@Dao
interface StatsDao {
    @Insert
    suspend fun log(play: PlayLogEntity)

    /**
     * Plays left from [from] until [to] (Unix seconds), oldest first; with the image and length
     * Spotify told where the log has none.
     */
    @Query(
        """
        SELECT p.id, p.played, p.msPlayed,
               CASE WHEN p.durationMs > 0 THEN p.durationMs ELSE COALESCE(f.durationMs, 0) END AS durationMs,
               p.trackId, p.spotifyUri, p.title, p.artist, p.album, p.albumArtist, p.genre,
               COALESCE(p.imageUrl, f.imageUrl) AS imageUrl, p.remoteId, p.artists
        FROM play_log p LEFT JOIN play_song_found f ON f.uri = p.spotifyUri
        WHERE p.played >= :from AND p.played < :to ORDER BY p.played, p.id
        """
    )
    suspend fun plays(from: Long, to: Long): List<PlayLogEntity>

    /** A Spotify song's length from this phone's own plays, Spotify's playlists or its own; null: unknown. */
    @Query(
        """
        SELECT durationMs FROM play_log WHERE spotifyUri = :uri AND remoteId IS NULL AND durationMs > 0
        UNION ALL SELECT durationMs FROM playlist_item WHERE uri = :uri AND durationMs > 0
        UNION ALL SELECT durationMs FROM local_playlist_item WHERE spotifyUri = :uri AND durationMs > 0
        UNION ALL SELECT durationMs FROM play_song_found WHERE uri = :uri AND durationMs > 0
        LIMIT 1
        """
    )
    suspend fun spotifyLength(uri: String): Long?

    @Query("SELECT MIN(played) FROM play_log")
    suspend fun firstPlay(): Long?

    /** Whatever changes the log, for the page to read again. */
    @Query("SELECT COUNT(*) FROM play_log")
    fun count(): Flow<Int>

    @Query("DELETE FROM play_log")
    suspend fun deleteAllRows()

    @Query("SELECT remoteId FROM play_log WHERE remoteId IS NOT NULL")
    suspend fun remoteIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun skip(plays: List<SkippedPlayEntity>)

    @Query("SELECT remoteId FROM skipped_play")
    suspend fun skippedIds(): List<String>

    /** Everything deleted; plays read from other devices aren't read again (docs/SYNC.md). */
    @Transaction
    suspend fun deleteAll() {
        skip(remoteIds().map(::SkippedPlayEntity))
        deleteAllRows()
    }

    /** This phone's own plays (the desktop sync writes these). */
    @Query("SELECT * FROM play_log WHERE remoteId IS NULL ORDER BY id")
    suspend fun ownPlays(): List<PlayLogEntity>

    /** Other devices' plays; one already there (by its id) is left as it is. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun logRemote(plays: List<PlayLogEntity>)

    /**
     * An artist's songs played most, most first, then the latest played (Jewelcase's
     * `artist_most_played`): library songs on albums of [key] (a library artist; null: none) or
     * with them as a track artist, and Spotify songs whose artist or first artist is [name]. A
     * library song whose file is gone is left out. Other devices' plays count too.
     */
    @Query(
        """
        SELECT p.trackId, p.spotifyUri, COALESCE(t.title, p.title) AS title, p.artist, p.artists, p.album,
               COALESCE(t.durationMs, NULLIF(p.durationMs, 0), f.durationMs, 0) AS durationMs,
               COALESCE(p.imageUrl, f.imageUrl) AS imageUrl, t.coverKey,
               COUNT(*) AS plays, MAX(p.played) AS lastPlayed
        FROM play_log p LEFT JOIN track t ON t.id = p.trackId
            LEFT JOIN play_song_found f ON f.uri = p.spotifyUri
        WHERE (t.id IS NOT NULL AND p.trackId IN (
                  SELECT trackId FROM artist_track WHERE artistKey = :key
                  UNION
                  SELECT at.trackId FROM album_track at
                    JOIN artist_album aa ON aa.albumKey = at.albumKey WHERE aa.artistKey = :key))
           OR (p.trackId IS NULL AND p.spotifyUri IS NOT NULL
               AND (lower(p.artist) = lower(:name) OR lower(p.albumArtist) = lower(:name)))
        GROUP BY p.trackId, CASE WHEN p.trackId IS NULL THEN p.spotifyUri END
        ORDER BY plays DESC, lastPlayed DESC
        LIMIT :limit
        """
    )
    fun artistMostPlayed(key: String?, name: String, limit: Int): Flow<List<MostPlayedRow>>

    // Plays whose song is gone (`relink_plays` in Jewelcase's `core/src/db/stats.rs`) -----------

    /** Plays of library songs that are gone, or (another device's) never found here. */
    @Query(
        """
        SELECT p.id, p.title, COALESCE(p.artist, p.albumArtist) AS artist, p.album FROM play_log p
        WHERE p.title <> '' AND (p.trackId IS NOT NULL OR p.spotifyUri IS NULL)
          AND NOT EXISTS (SELECT 1 FROM track t WHERE t.id = p.trackId)
        """
    )
    suspend fun lostPlays(): List<NamedSong>

    @Query("SELECT id, title, relativePath, COALESCE(artist, albumArtist) AS artist, album FROM track ORDER BY id")
    suspend fun librarySongs(): List<LibrarySong>

    @Query("UPDATE play_log SET trackId = :trackId WHERE id IN (:plays)")
    suspend fun linkPlays(plays: List<Long>, trackId: Long)

    /**
     * Points plays whose song is gone at the same song under the ID it has now: one whose file
     * went and came back gets a new one. Returns how many plays.
     */
    @Transaction
    suspend fun relinkPlays(): Int {
        val lost = lostPlays()
        if (lost.isEmpty()) return 0
        val found = songsAgain(lost, librarySongs().map { it.named() })
        found.forEach { (trackId, plays) -> plays.chunked(MAX_BOUND).forEach { linkPlays(it, trackId) } }
        return found.values.sumOf { it.size }
    }

    // Artists one by one (Jewelcase's `lists_reach_plays`) ---------------------------------------

    /**
     * Plays of Spotify songs with other artists than Spotify lists for the song, which were made
     * from the joined names. Only where those are the same: a play keeps what played.
     */
    @Query(
        """
        SELECT DISTINCT p.spotifyUri AS uri, p.artist AS credit, s.artists FROM play_log p
          JOIN ($SPOTIFYS_LISTS) s ON s.uri = p.spotifyUri
        WHERE s.artists <> p.artists AND replace(s.artists, char(31), ', ') = p.artist
        """
    )
    suspend fun playsToCorrect(): List<ListedArtists>

    /** The same of playlists' songs: Jewelcase up to 1.5.1 wrote several artists as one. */
    @Query(
        """
        SELECT DISTINCT i.spotifyUri AS uri, i.artists AS credit, s.artists FROM local_playlist_item i
          JOIN ($SPOTIFYS_LISTS) s ON s.uri = i.spotifyUri
        WHERE s.artists <> i.artists AND replace(s.artists, char(31), ', ') = i.artists
        """
    )
    suspend fun playlistSongsToCorrect(): List<ListedArtists>

    /** [artists]: as the column has them. */
    @Query("UPDATE play_log SET artists = :artists WHERE spotifyUri = :uri AND artist = :credit")
    suspend fun setPlayArtists(uri: String, credit: String, artists: String)

    @Query("UPDATE local_playlist_item SET artists = :artists WHERE spotifyUri = :uri AND artists = :credit")
    suspend fun setPlaylistArtists(uri: String, credit: String, artists: String)

    /** Plays and playlists' songs take the artists Spotify lists, where only the joined names were known. */
    @Transaction
    suspend fun takeSpotifysLists() {
        playsToCorrect().forEach { setPlayArtists(it.uri, it.credit, it.artists) }
        playlistSongsToCorrect().forEach { setPlaylistArtists(it.uri, it.credit, it.artists) }
    }

    /**
     * Of several artists in a file only the first was read up to 1.5.1, and logged with its plays:
     * they'd be another song's now. Returns how many plays.
     */
    @Query(
        """
        UPDATE play_log SET
          artists = (SELECT t.artists FROM track t WHERE t.id = play_log.trackId),
          artist = (SELECT t.artist FROM track t WHERE t.id = play_log.trackId)
        WHERE trackId IN (SELECT t.id FROM track t WHERE t.id = play_log.trackId
          AND instr(t.artists, char(31)) > 0
          AND substr(t.artist, 1, length(play_log.artist) + 2) = play_log.artist || ', ')
        """
    )
    suspend fun takeFilesArtists(): Int

    /** The names known now, to split a play's joined artists with where its list isn't known. */
    suspend fun namesForSplitting(): List<String> = (artistNames() + spotifysArtistNames()).distinct()

    @Query("SELECT name FROM spotify_artist")
    suspend fun spotifysArtistNames(): List<String>

    // Pictures (Jewelcase's `streams_without_image`, `spotify_album_picture`) -------------------

    @Query("SELECT id, spotifyUri AS uri FROM play_log WHERE spotifyUri IS NOT NULL AND imageUrl IS NULL")
    suspend fun playsWithoutImage(): List<PlayUri>

    /** The album images of these Spotify songs, from anything kept that has them. */
    @Query(
        """
        SELECT uri, imageUrl FROM playlist_item WHERE uri IN (:uris) AND imageUrl IS NOT NULL
        UNION SELECT spotifyUri, imageUrl FROM local_playlist_item
            WHERE spotifyUri IN (:uris) AND imageUrl IS NOT NULL
        UNION SELECT spotifyUri, imageUrl FROM play_log WHERE spotifyUri IN (:uris) AND imageUrl IS NOT NULL
        UNION SELECT uri, imageUrl FROM spotify_version WHERE uri IN (:uris) AND imageUrl IS NOT NULL
        UNION SELECT uri, imageUrl FROM deezer_spotify_match WHERE uri IN (:uris) AND imageUrl IS NOT NULL
        """
    )
    suspend fun knownImages(uris: List<String>): List<UriImage>

    @Query("UPDATE play_log SET imageUrl = :imageUrl WHERE id IN (:plays)")
    suspend fun setImage(plays: List<Long>, imageUrl: String)

    /** Gives other devices' plays (their files have no images) those this phone knows. */
    @Transaction
    suspend fun fillKnownImages() {
        val plays = playsWithoutImage().groupBy({ it.uri }, { it.id })
        plays.keys.chunked(MAX_URIS).forEach { uris ->
            knownImages(uris).associate { it.uri to it.imageUrl }.forEach { (uri, image) ->
                plays.getValue(uri).chunked(MAX_BOUND).forEach { setImage(it, image) }
            }
        }
    }

    /** What Spotify told about a song whose plays have no image. */
    @Upsert
    suspend fun saveFound(song: PlaySongFoundEntity)

    /** The songs Spotify needn't be asked about: it gave an image, or had none since [since] (Unix ms). */
    @Query("SELECT uri FROM play_song_found WHERE imageUrl IS NOT NULL OR keptAt >= :since")
    suspend fun songsFound(since: Long): List<String>

    /** The picture found for an artist met only in plays. */
    @Upsert
    suspend fun saveFound(artist: PlayArtistFoundEntity)

    @Query("SELECT * FROM play_artist_found WHERE lower(name) = lower(:name) LIMIT 1")
    suspend fun artistFound(name: String): PlayArtistFoundEntity?

    /**
     * Spotify's images of albums called [album], whoever they're by. Names are compared with
     * `lower()`, which Android's SQLite applies beyond A to Z ("BJÖRK", "Björk"), unlike
     * `COLLATE NOCASE` (Jewelcase's `ulower`).
     */
    @Query(
        """
        SELECT artists, imageUrl FROM playlist_item WHERE lower(album) = lower(:album) AND imageUrl IS NOT NULL
        UNION SELECT artists, imageUrl FROM spotify_album
            WHERE lower(name) = lower(:album) AND imageUrl IS NOT NULL
        UNION SELECT artists, imageUrl FROM local_playlist_item
            WHERE lower(album) = lower(:album) AND imageUrl IS NOT NULL
        UNION SELECT COALESCE(artist, albumArtist, ''), imageUrl FROM play_log
            WHERE lower(album) = lower(:album) AND imageUrl IS NOT NULL
        UNION SELECT COALESCE(p.artist, p.albumArtist, ''), f.imageUrl
            FROM play_log p JOIN play_song_found f ON f.uri = p.spotifyUri
            WHERE lower(p.album) = lower(:album) AND f.imageUrl IS NOT NULL
        """
    )
    suspend fun albumImages(album: String): List<AlbumImage>

    /** The library's songs with a cover on albums called [album], whoever they're by. */
    @Query(
        """
        SELECT id, coverKey, COALESCE(albumArtist, artist, '') AS artist FROM track
        WHERE lower(album) = lower(:album) AND coverKey IS NOT NULL ORDER BY id
        """
    )
    suspend fun albumCovers(album: String): List<AlbumCover>

    /**
     * An album's picture, by its name and [artist]: the library's cover of it, else Spotify's
     * image from anything kept that names it. Null without an artist: too many share a name.
     */
    suspend fun albumPicture(album: String?, artist: String?): AlbumPicture? {
        if (album.isNullOrBlank() || artist.isNullOrBlank()) return null
        albumCovers(album).firstOrNull { creditedTo(it.artist, artist) }
            ?.let { return AlbumPicture(it.coverKey, null, it.id) }
        return albumImages(album).firstOrNull { creditedTo(it.artists, artist) }
            ?.let { AlbumPicture(null, it.imageUrl, null) }
    }

    /** Whatever brings an artist's or a song's picture, for the page to read again. */
    @Query(
        """
        SELECT (SELECT COUNT(imageUrl) FROM spotify_artist) + (SELECT COUNT(*) FROM artist_picture)
             + (SELECT COUNT(*) FROM play_song_found) + (SELECT COUNT(*) FROM play_artist_found)
        """
    )
    fun pictures(): Flow<Int>

    /**
     * The library's artist names: a file's credit that is one of them isn't split (Jewelcase's
     * `known_artist_names`), nor one listed for a song or play. Not Spotify's, which may go at any
     * time: its songs' plays have their artists listed.
     */
    suspend fun artistNames(): List<String> = (libraryArtistNames() + listedNames()).distinct()

    @Query("SELECT name FROM artist")
    suspend fun libraryArtistNames(): List<String>

    /** One name with a comma by itself may be several: Jewelcase up to 1.5.1 wrote playlists' songs so. */
    private suspend fun listedNames(): List<String> = artistLists().map { it.split(LIST_SEPARATOR) }
        .filter { it.size > 1 || ", " !in it.single() }.flatten()

    @Query(
        "SELECT artists FROM play_log WHERE artists <> '' UNION SELECT artists FROM track WHERE artists <> ''"
    )
    suspend fun artistLists(): List<String>
}

/** SQLite's limit on bound values; [StatsDao.knownImages] binds each URI five times. */
private const val MAX_BOUND = 900
private const val MAX_URIS = MAX_BOUND / 5

/** A song (a play's, or a library song) by its names. */
data class NamedSong(val id: Long, val title: String, val artist: String?, val album: String?)

data class LibrarySong(
    val id: Long,
    val title: String?,
    val relativePath: String,
    val artist: String?,
    val album: String?
) {
    /** By the names the play log has: a song without a title goes by its file's. */
    fun named() = NamedSong(id, title ?: relativePath.substringAfterLast('/'), artist, album)
}

/** What separates the names in an `artists` column ([Converters]). */
private const val LIST_SEPARATOR = '\u001F'

/**
 * Songs of Spotify's with the artists as it lists them, as the column has them. Not of playlists
 * with changes waiting: songs added here may have Jewelcase's joined names.
 */
internal const val SPOTIFYS_LISTS =
    "SELECT uri, artists FROM playlist_item WHERE artists <> '' " +
        "AND playlistId NOT IN (SELECT playlistId FROM spotify_outbox) " +
        "UNION SELECT uri, artists FROM spotify_version WHERE uri IS NOT NULL AND artists <> '' " +
        "UNION SELECT uri, artists FROM deezer_spotify_match WHERE artists <> ''"

/** A Spotify song whose joined artists are [credit], with the list of them. */
data class ListedArtists(val uri: String, val credit: String, val artists: String)

data class PlayUri(val id: Long, val uri: String)

data class UriImage(val uri: String, val imageUrl: String)

/** [artists] as its table keeps them: joined with the unit separator or ", ". */
data class AlbumImage(val artists: String, val imageUrl: String)

data class AlbumCover(val id: Long, val coverKey: String, val artist: String)

/** An album's picture: the library's cover ([trackId]: the song it's from), or Spotify's image. */
data class AlbumPicture(val coverKey: String?, val imageUrl: String?, val trackId: Long?)

/**
 * The library's songs that [lost] plays were of, by title and artist (case aside): the one on the
 * same album; a play without an album takes the only one. Not another album's song of that name
 * (an "Intro"). Track ID to the plays.
 */
fun songsAgain(lost: List<NamedSong>, library: List<NamedSong>): Map<Long, List<Long>> {
    fun key(song: NamedSong) = song.title.lowercase(Locale.ROOT) to song.artist.orEmpty().lowercase(Locale.ROOT)
    val songs = library.groupBy(::key)
    return lost.mapNotNull { play ->
        val same = songs[key(play)] ?: return@mapNotNull null
        val album = play.album.orEmpty()
        val song = same.firstOrNull { it.album.orEmpty().equals(album, ignoreCase = true) }
            ?: same.singleOrNull()?.takeIf { album.isEmpty() }
            ?: return@mapNotNull null
        song.id to play.id
    }.groupBy({ it.first }, { it.second })
}

/** Whether [credit] ("Artist", or "Artist, Guest") starts with [artist], a whole name. */
fun creditedTo(credit: String, artist: String): Boolean =
    "${credit.replace("\u001f", ", ")}, ".startsWith("$artist, ", ignoreCase = true)

/** One of an artist's songs played most ([StatsDao.artistMostPlayed]). */
data class MostPlayedRow(
    val trackId: Long?,
    val spotifyUri: String?,
    val title: String,
    val artist: String?,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val imageUrl: String?,
    val coverKey: String?,
    val plays: Int,
    val lastPlayed: Long
)
