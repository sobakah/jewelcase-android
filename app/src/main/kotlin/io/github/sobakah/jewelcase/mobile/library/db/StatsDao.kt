package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** The play log for the listening statistics (Jewelcase's `play_log`, CONCEPT.md §6.3). */
@Dao
interface StatsDao {
    @Insert
    suspend fun log(play: PlayLogEntity)

    /** Plays left from [from] until [to] (Unix seconds), oldest first. */
    @Query("SELECT * FROM play_log WHERE played >= :from AND played < :to ORDER BY played, id")
    suspend fun plays(from: Long, to: Long): List<PlayLogEntity>

    /** A Spotify song's length from this phone's own plays, Spotify's playlists or its own; null: unknown. */
    @Query(
        """
        SELECT durationMs FROM play_log WHERE spotifyUri = :uri AND remoteId IS NULL AND durationMs > 0
        UNION ALL SELECT durationMs FROM playlist_item WHERE uri = :uri AND durationMs > 0
        UNION ALL SELECT durationMs FROM local_playlist_item WHERE spotifyUri = :uri AND durationMs > 0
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
        SELECT p.trackId, p.spotifyUri, COALESCE(t.title, p.title) AS title, p.artist, p.album,
               COALESCE(t.durationMs, p.durationMs) AS durationMs, p.imageUrl, t.coverKey,
               COUNT(*) AS plays, MAX(p.played) AS lastPlayed
        FROM play_log p LEFT JOIN track t ON t.id = p.trackId
        WHERE (t.id IS NOT NULL AND p.trackId IN (
                  SELECT trackId FROM artist_track WHERE artistKey = :key
                  UNION
                  SELECT at.trackId FROM album_track at
                    JOIN artist_album aa ON aa.albumKey = at.albumKey WHERE aa.artistKey = :key))
           OR (p.trackId IS NULL AND p.spotifyUri IS NOT NULL
               AND (p.artist = :name COLLATE NOCASE OR p.albumArtist = :name COLLATE NOCASE))
        GROUP BY p.trackId, CASE WHEN p.trackId IS NULL THEN p.spotifyUri END
        ORDER BY plays DESC, lastPlayed DESC
        LIMIT :limit
        """
    )
    fun artistMostPlayed(key: String?, name: String, limit: Int): Flow<List<MostPlayedRow>>

    /** The library's artist names: they stay whole when credits are split ("Earth, Wind & Fire"). */
    @Query("SELECT DISTINCT name FROM artist")
    suspend fun artistNames(): List<String>
}

/** One of an artist's songs played most ([StatsDao.artistMostPlayed]). */
data class MostPlayedRow(
    val trackId: Long?,
    val spotifyUri: String?,
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val imageUrl: String?,
    val coverKey: String?,
    val plays: Int,
    val lastPlayed: Long
)
