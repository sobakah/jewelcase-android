package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import io.github.sobakah.jewelcase.mobile.library.SongFinder
import io.github.sobakah.jewelcase.mobile.library.findSong
import kotlinx.coroutines.flow.Flow

/** A local playlist in the Playlists tab: its songs, length and covers (the mosaic). */
data class LocalPlaylistRow(
    val id: Long,
    val name: String,
    val modified: Long,
    val songs: Int,
    val durationMs: Long,
    /** Its own cover's file name, if one was chosen. */
    val cover: String? = null
)

/** A cover of a local playlist's song, for the mosaic. */
data class LocalPlaylistCover(val playlistId: Long, val coverKey: String?, val imageUrl: String?)

/**
 * A local playlist's song as shown and played: what was copied in, the library file's tags when it
 * is still there, and for a Spotify song its match and the user's decision (as Spotify playlists).
 */
data class LocalPlaylistSongRow(
    val id: Long,
    val position: Int,
    val trackId: Long?,
    val spotifyUri: String?,
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val imageUrl: String?,
    /** The library file, when it's there. */
    val fileTitle: String?,
    val fileArtist: String?,
    val fileAlbum: String?,
    val fileDurationMs: Long?,
    val coverKey: String?,
    /** A Spotify song's library copy (sure or likely), and the user's decision. */
    val matchTrackId: Long?,
    val matchSure: Boolean?,
    val decision: String?,
    val decisionTrackId: Long?,
    /** For sorting: the file's place on its album, and when the song was added (ms). */
    val fileDisc: Int? = null,
    val fileNumber: Int? = null,
    val added: Long = 0
)

@Dao
interface LocalPlaylistDao {
    @Query(
        """
        SELECT p.id, p.name, p.modified, COUNT(i.id) AS songs, COALESCE(SUM(i.durationMs), 0) AS durationMs,
               p.cover
        FROM local_playlist p LEFT JOIN local_playlist_item i ON i.playlistId = p.id
        GROUP BY p.id ORDER BY p.modified DESC
        """
    )
    fun playlists(): Flow<List<LocalPlaylistRow>>

    @Query(
        """
        SELECT i.playlistId, t.coverKey, i.imageUrl FROM local_playlist_item i LEFT JOIN track t ON t.id = i.trackId
        ORDER BY i.playlistId, i.position
        """
    )
    fun covers(): Flow<List<LocalPlaylistCover>>

    @Query("SELECT * FROM local_playlist WHERE id = :id")
    fun playlist(id: Long): Flow<LocalPlaylistEntity?>

    @Query(
        """
        SELECT i.id, i.position, i.trackId, i.spotifyUri, i.title, i.artists, i.album, i.durationMs, i.imageUrl,
               t.title AS fileTitle, t.artist AS fileArtist, t.album AS fileAlbum, t.durationMs AS fileDurationMs,
               COALESCE(t.coverKey, mt.coverKey) AS coverKey,
               m.trackId AS matchTrackId, m.sure AS matchSure, d.decision, d.trackId AS decisionTrackId,
               t.disc AS fileDisc, t.number AS fileNumber, i.added
        FROM local_playlist_item i
        LEFT JOIN track t ON t.id = i.trackId
        LEFT JOIN spotify_match m ON m.uri = i.spotifyUri
        LEFT JOIN track mt ON mt.id = m.trackId AND m.sure = 1
        LEFT JOIN match_decision d ON d.uri = i.spotifyUri
        WHERE i.playlistId = :id ORDER BY i.position
        """
    )
    fun songs(id: Long): Flow<List<LocalPlaylistSongRow>>

    /** Which playlists hold any of these songs, and how many of them ("Add to Playlist…" lists those first). */
    @Query(
        """
        SELECT playlistId, COUNT(DISTINCT COALESCE(CAST(trackId AS TEXT), spotifyUri)) AS songs FROM local_playlist_item
        WHERE trackId IN (:trackIds) OR spotifyUri IN (:uris) GROUP BY playlistId
        """
    )
    suspend fun holding(trackIds: List<Long>, uris: List<String>): List<Holding>

    data class Holding(val playlistId: Long, val songs: Int)

    /** The phone's playlists that have these songs, by name (Details). */
    @Query(
        """
        SELECT DISTINCT p.name FROM local_playlist_item i JOIN local_playlist p ON p.id = i.playlistId
        WHERE i.trackId IN (:trackIds) OR i.spotifyUri IN (:uris) ORDER BY p.name COLLATE NOCASE
        """
    )
    suspend fun namesHolding(trackIds: List<Long>, uris: List<String>): List<String>

    /** A Spotify song kept in one of the phone's playlists: what is known of it (Details). */
    @Query("SELECT * FROM local_playlist_item WHERE spotifyUri = :uri LIMIT 1")
    suspend fun itemWithUri(uri: String): LocalPlaylistItemEntity?

    @Insert
    suspend fun insert(playlist: LocalPlaylistEntity): Long

    @Query("UPDATE local_playlist SET name = :name, modified = :at WHERE id = :id")
    suspend fun rename(id: Long, name: String, at: Long)

    @Query("UPDATE local_playlist SET modified = :at WHERE id = :id")
    suspend fun touch(id: Long, at: Long)

    @Query("DELETE FROM local_playlist WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM local_playlist WHERE id = :id")
    suspend fun playlistNow(id: Long): LocalPlaylistEntity?

    @androidx.room.Upsert
    suspend fun markDeleted(deleted: LocalPlaylistDeletedEntity)

    /** Deleted, and remembered as deleted [at] (when it has a sync ID). */
    @Transaction
    suspend fun deleteRemembering(id: Long, at: Long) {
        playlistNow(id)?.syncId?.takeIf { it.isNotEmpty() }?.let { markDeleted(LocalPlaylistDeletedEntity(it, at)) }
        delete(id)
    }

    // The desktop sync (docs/SYNC.md) ---------------------------------------------------------

    @Query("SELECT * FROM local_playlist")
    suspend fun all(): List<LocalPlaylistEntity>

    /** Not a change for the sync (covers aren't synced): [LocalPlaylistEntity.modified] stays. */
    @Query("UPDATE local_playlist SET cover = :cover WHERE id = :id")
    suspend fun setCover(id: Long, cover: String?)

    @Query("SELECT cover FROM local_playlist WHERE cover IS NOT NULL")
    suspend fun coversInUse(): List<String>

    @Query("SELECT * FROM local_playlist_deleted")
    suspend fun deleted(): List<LocalPlaylistDeletedEntity>

    @Query("DELETE FROM local_playlist_deleted WHERE syncId = :syncId")
    suspend fun unmarkDeleted(syncId: String)

    @Query("UPDATE local_playlist SET syncId = :syncId WHERE id = :id")
    suspend fun setSyncId(id: Long, syncId: String)

    // Linked with a Spotify playlist (DESIGN.md §5.5) ------------------------------------------

    @Query("SELECT * FROM local_playlist WHERE spotifyId IS NOT NULL")
    suspend fun linked(): List<LocalPlaylistEntity>

    @Query("SELECT spotifyId FROM local_playlist WHERE spotifyId IS NOT NULL")
    fun linkedIds(): Flow<List<String>>

    @Query("UPDATE local_playlist SET spotifyId = :spotifyId, spotifySnapshot = :snapshot WHERE id = :id")
    suspend fun setLink(id: Long, spotifyId: String?, snapshot: String?)

    @Query("UPDATE local_playlist_item SET spotifyUri = :uri WHERE id = :itemId")
    suspend fun setItemUri(itemId: Long, uri: String)

    /** Its songs as given, in order, the playlist's time left (a change from Spotify). */
    @Transaction
    suspend fun replaceSongs(id: Long, items: List<LocalPlaylistItemEntity>) {
        clearItems(id)
        insertItems(items.mapIndexed { i, item -> item.copy(id = 0, playlistId = id, position = i) })
    }

    /** A playlist as another device has it: its name, time and songs replace this one's. */
    @Transaction
    suspend fun replace(playlist: LocalPlaylistEntity, items: List<LocalPlaylistItemEntity>): Long {
        val id = if (playlist.id == 0L) insert(playlist) else playlist.id.also { update(playlist) }
        // Back from another device: no longer deleted here.
        if (playlist.syncId.isNotEmpty()) unmarkDeleted(playlist.syncId)
        clearItems(id)
        insertItems(items.mapIndexed { i, item -> item.copy(id = 0, playlistId = id, position = i) })
        return id
    }

    @androidx.room.Update
    suspend fun update(playlist: LocalPlaylistEntity)

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM local_playlist_item WHERE playlistId = :id")
    suspend fun nextPosition(id: Long): Int

    @Insert
    suspend fun insertItems(items: List<LocalPlaylistItemEntity>)

    @Query("SELECT * FROM local_playlist_item WHERE playlistId = :id ORDER BY position")
    suspend fun itemsNow(id: Long): List<LocalPlaylistItemEntity>

    @Query("DELETE FROM local_playlist_item WHERE playlistId = :id")
    suspend fun clearItems(id: Long)

    /** Appends [items] (their positions set here) and marks the playlist changed. */
    @Transaction
    suspend fun append(id: Long, items: List<LocalPlaylistItemEntity>, at: Long) {
        val start = nextPosition(id)
        insertItems(items.mapIndexed { i, item -> item.copy(id = 0, playlistId = id, position = start + i) })
        touch(id, at)
    }

    // Songs whose file is gone (Jewelcase's `relink_playlists` in `core/src/db.rs`) --------------

    @Query(
        """
        SELECT * FROM local_playlist_item i
        WHERE (i.trackId IS NOT NULL OR i.path IS NOT NULL OR i.spotifyUri IS NULL)
          AND NOT EXISTS (SELECT 1 FROM track t WHERE t.id = i.trackId)
        """
    )
    suspend fun lostSongs(): List<LocalPlaylistItemEntity>

    @Query("UPDATE local_playlist_item SET trackId = :trackId, path = :path, isrc = :isrc WHERE id = :itemId")
    suspend fun linkSong(itemId: Long, trackId: Long, path: String, isrc: String?)

    /**
     * Points songs without their file at the one [library] has now: a file that went and came back
     * got a new ID, another may only have arrived. Not a change for the sync:
     * [LocalPlaylistEntity.modified] stays. Returns how many songs.
     */
    @Transaction
    suspend fun relink(library: SongFinder): Int = lostSongs().count { song ->
        val artist = song.artists.joinToString(", ").takeIf { it.isNotEmpty() }
        val file = library.findSong(song.path, song.isrc, song.title, artist, song.durationMs.takeIf { it > 0 })
        if (file != null) linkSong(song.id, file.id, file.relativePath, file.isrc ?: song.isrc)
        file != null
    }

    /** The songs in a new order (by item id), renumbered; for moves and removals. */
    @Transaction
    suspend fun reorder(id: Long, itemIds: List<Long>, at: Long) {
        val byId = itemsNow(id).associateBy { it.id }
        val kept = itemIds.mapNotNull(byId::get)
        clearItems(id)
        insertItems(kept.mapIndexed { i, item -> item.copy(position = i) })
        touch(id, at)
    }
}
