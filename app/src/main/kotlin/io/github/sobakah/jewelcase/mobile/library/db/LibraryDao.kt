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
data class ArtistRow(
    val key: String,
    val name: String,
    val albumCount: Int,
    val sortName: String = name.lowercase(),
    /** When their first album was added (Jewelcase's rule: a new album doesn't move them up). */
    val added: Long = 0
)

/** An artist's album and how it's theirs. */
data class ArtistAlbumRow(@androidx.room.Embedded val album: AlbumEntity, val role: String)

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

    @Query("DELETE FROM artist")
    suspend fun clearArtists()

    @Query("DELETE FROM artist_album")
    suspend fun clearArtistAlbums()

    @Query("DELETE FROM artist_track")
    suspend fun clearArtistTracks()

    @Insert
    suspend fun insertArtists(artists: List<ArtistEntity>)

    @Insert
    suspend fun insertArtistAlbums(albums: List<ArtistAlbumEntity>)

    @Insert
    suspend fun insertArtistTracks(tracks: List<ArtistTrackEntity>)

    /** Albums and artists, all at once: they are derived, so a change regroups everything. */
    @Transaction
    suspend fun replaceLibrary(
        albums: List<AlbumEntity>,
        tracks: List<AlbumTrackEntity>,
        albumArtists: List<AlbumArtistEntity>,
        artists: List<ArtistEntity>,
        artistAlbums: List<ArtistAlbumEntity>,
        artistTracks: List<ArtistTrackEntity>
    ) {
        clearArtistTracks()
        clearArtistAlbums()
        clearArtists()
        clearAlbumArtists()
        clearAlbumTracks()
        clearAlbums()
        insertAlbums(albums)
        insertAlbumTracks(tracks)
        insertAlbumArtists(albumArtists)
        insertArtists(artists)
        insertArtistAlbums(artistAlbums)
        insertArtistTracks(artistTracks)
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

    /** Album artists (compilations have none), with their albums, editions counted once. */
    @Query(
        """
        SELECT ar.key, ar.name, COUNT(DISTINCT al.groupKey) AS albumCount, ar.sortName, MIN(al.added) AS added
        FROM artist ar JOIN artist_album aa ON aa.artistKey = ar.key JOIN album al ON al.key = aa.albumKey
        GROUP BY ar.key ORDER BY ar.sortName
        """
    )
    fun artists(): Flow<List<ArtistRow>>

    // Search (DESIGN.md §7.2): words anywhere, case aside (SQLite's LIKE ignores ASCII case).

    @Query(
        """
        SELECT t.id, t.title, t.artist, a.title AS albumTitle, t.durationMs, t.coverKey, t.format
        FROM track t LEFT JOIN album_track at ON at.trackId = t.id LEFT JOIN album a ON a.key = at.albumKey
        WHERE t.title LIKE '%' || :query || '%' OR t.artist LIKE '%' || :query || '%'
        GROUP BY t.id ORDER BY t.title LIMIT 30
        """
    )
    fun searchTracks(query: String): Flow<List<SongChoiceRow>>

    @Query(
        """
        SELECT * FROM album WHERE key = groupKey
          AND (title LIKE '%' || :query || '%' OR artistCredit LIKE '%' || :query || '%')
        ORDER BY artistSort, sortTitle LIMIT 30
        """
    )
    fun searchAlbums(query: String): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT ar.key, ar.name, COUNT(DISTINCT al.groupKey) AS albumCount, ar.sortName, MIN(al.added) AS added
        FROM artist ar JOIN artist_album aa ON aa.artistKey = ar.key JOIN album al ON al.key = aa.albumKey
        WHERE ar.name LIKE '%' || :query || '%'
        GROUP BY ar.key ORDER BY ar.sortName LIMIT 30
        """
    )
    fun searchArtists(query: String): Flow<List<ArtistRow>>

    @Query("SELECT * FROM artist WHERE key = :key")
    fun artist(key: String): Flow<ArtistEntity?>

    /** The artist an album page links to: its first credited album artist. */
    @Query(
        "SELECT artistKey FROM artist_album WHERE albumKey = :albumKey AND role = 'credit' ORDER BY position LIMIT 1"
    )
    fun albumArtistKey(albumKey: String): Flow<String?>

    /** An artist's albums, one per edition group (its first edition), oldest first. */
    @Query(
        """
        SELECT g.*, MIN(aa.role) AS role
        FROM artist_album aa JOIN album a ON a.key = aa.albumKey JOIN album g ON g.key = a.groupKey
        WHERE aa.artistKey = :key
        GROUP BY g.key ORDER BY g.year, g.sortTitle
        """
    )
    fun artistAlbums(key: String): Flow<List<ArtistAlbumRow>>

    /** An artist's songs on other artists' albums. */
    @Query(
        """
        SELECT t.id, t.title, t.artist, at.albumKey, a.title AS albumTitle, at.disc, t.number,
               t.durationMs, t.coverKey
        FROM artist_track art JOIN track t ON t.id = art.trackId
        LEFT JOIN album_track at ON at.trackId = t.id LEFT JOIN album a ON a.key = at.albumKey
        WHERE art.artistKey = :key ORDER BY a.year, a.sortTitle, at.position
        """
    )
    fun artistAppearsOn(key: String): Flow<List<TrackRow>>

    /** The album a song is on (its first, if several editions share the file). */
    @Query("SELECT albumKey FROM album_track WHERE trackId = :trackId LIMIT 1")
    suspend fun albumKeyOf(trackId: Long): String?

    /** The page of an album's credited artist. */
    @Query(
        "SELECT artistKey FROM artist_album WHERE albumKey = :albumKey AND role = 'credit' ORDER BY position LIMIT 1"
    )
    suspend fun creditedArtistKey(albumKey: String): String?

    /** A library artist by name, case aside. */
    @Query("SELECT `key` FROM artist WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun artistKeyNamed(name: String): String?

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
