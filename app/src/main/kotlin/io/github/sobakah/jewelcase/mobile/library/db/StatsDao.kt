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

    /** The library's artist names: they stay whole when credits are split ("Earth, Wind & Fire"). */
    @Query("SELECT DISTINCT name FROM artist")
    suspend fun artistNames(): List<String>
}
