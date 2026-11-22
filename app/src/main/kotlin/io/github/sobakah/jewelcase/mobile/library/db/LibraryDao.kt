package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** What the scan needs to know of a file it has seen before. */
data class KnownFile(
    val id: Long,
    val relativePath: String,
    val lastModified: Long,
    val size: Long,
    val added: Long,
    val coverKey: String?,
    val hasCover: Boolean,
    val documentUri: String
)

/** An album artist with how many albums they have. */
data class ArtistRow(val name: String, val albumCount: Int)

/** A track as lists show it. */
data class TrackRow(
    val id: Long,
    val title: String?,
    val artist: String?,
    val albumKey: String?,
    val albumTitle: String?,
    val disc: Int?,
    val number: Int?,
    val durationMs: Long,
    val coverKey: String?
)

@Dao
interface LibraryDao {
    @Query(
        "SELECT id, relativePath, lastModified, size, added, coverKey, hasCover, documentUri FROM track"
    )
    suspend fun knownFiles(): List<KnownFile>

    @Query("SELECT * FROM track")
    suspend fun allTracks(): List<TrackEntity>

    @Upsert
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Query("DELETE FROM track WHERE id IN (:ids)")
    suspend fun deleteTracks(ids: List<Long>)

    @Query("UPDATE track SET coverKey = :coverKey WHERE id = :id")
    suspend fun setCoverKey(id: Long, coverKey: String?)

    @Query("DELETE FROM album")
    suspend fun clearAlbums()

    @Query("DELETE FROM album_track")
    suspend fun clearAlbumTracks()

    @Query("DELETE FROM album_artist")
    suspend fun clearAlbumArtists()

    @Insert
    suspend fun insertAlbums(albums: List<AlbumEntity>)

    @Insert
    suspend fun insertAlbumTracks(tracks: List<AlbumTrackEntity>)

    @Insert
    suspend fun insertAlbumArtists(artists: List<AlbumArtistEntity>)

    /** The albums, all at once: they are derived, so a change regroups everything. */
    @Transaction
    suspend fun replaceAlbums(
        albums: List<AlbumEntity>,
        tracks: List<AlbumTrackEntity>,
        artists: List<AlbumArtistEntity>
    ) {
        clearAlbumArtists()
        clearAlbumTracks()
        clearAlbums()
        insertAlbums(albums)
        insertAlbumTracks(tracks)
        insertAlbumArtists(artists)
    }

    @Query("SELECT COUNT(*) FROM track")
    fun trackCount(): Flow<Int>

    /** The grid: one album per edition group, by artist then title. */
    @Query("SELECT * FROM album WHERE key = groupKey ORDER BY artistSort, sortTitle")
    fun albums(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM album WHERE key = :key")
    fun album(key: String): Flow<AlbumEntity?>

    @Query(
        """
        SELECT t.id, t.title, t.artist, at.albumKey, a.title AS albumTitle, at.disc, t.number,
               t.durationMs, t.coverKey
        FROM album_track at JOIN track t ON t.id = at.trackId JOIN album a ON a.key = at.albumKey
        WHERE at.albumKey = :key ORDER BY at.position
        """
    )
    fun albumTracks(key: String): Flow<List<TrackRow>>

    /** Album artists, compilations left out (CONCEPT.md §3.3, rule 5). */
    @Query(
        """
        SELECT MIN(aa.name) AS name, COUNT(DISTINCT a.groupKey) AS albumCount
        FROM album_artist aa JOIN album a ON a.key = aa.albumKey
        WHERE a.compilation = 0
        GROUP BY aa.name ORDER BY aa.name
        """
    )
    fun artists(): Flow<List<ArtistRow>>

    @Query(
        """
        SELECT a.* FROM album a JOIN album_artist aa ON aa.albumKey = a.key
        WHERE aa.name = :name AND a.key = a.groupKey ORDER BY a.year, a.sortTitle
        """
    )
    fun artistAlbums(name: String): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT t.id, t.title, t.artist, at.albumKey, a.title AS albumTitle, at.disc, t.number,
               t.durationMs, t.coverKey
        FROM track t LEFT JOIN album_track at ON at.trackId = t.id LEFT JOIN album a ON a.key = at.albumKey
        ORDER BY t.title COLLATE NOCASE
        """
    )
    fun songs(): Flow<List<TrackRow>>

    @Query("SELECT * FROM track WHERE id IN (:ids)")
    suspend fun tracksById(ids: List<Long>): List<TrackEntity>

    @Query("SELECT * FROM queue_entry ORDER BY position")
    suspend fun queueEntries(): List<QueueEntryEntity>

    @Query("SELECT * FROM queue_state WHERE id = 0")
    suspend fun queueState(): QueueStateEntity?

    @Query("DELETE FROM queue_entry")
    suspend fun clearQueue()

    @Insert
    suspend fun insertQueue(entries: List<QueueEntryEntity>)

    @Transaction
    suspend fun replaceQueue(entries: List<QueueEntryEntity>) {
        clearQueue()
        insertQueue(entries)
    }

    @Upsert
    suspend fun saveQueueState(state: QueueStateEntity)
}
