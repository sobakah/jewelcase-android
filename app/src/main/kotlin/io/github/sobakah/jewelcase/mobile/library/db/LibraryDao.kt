package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.sobakah.jewelcase.mobile.library.AboutStore
import io.github.sobakah.jewelcase.mobile.library.ArtistPictureStore
import io.github.sobakah.jewelcase.mobile.library.SongFinder
import kotlinx.coroutines.flow.Flow

/** What the scan needs to know of a file it has seen before. */
data class TrackPath(val id: Long, val relativePath: String)

data class KnownFile(
    val id: Long,
    val relativePath: String,
    val lastModified: Long,
    val size: Long,
    val added: Long,
    val coverKey: String?,
    val hasCover: Boolean,
    val documentUri: String,
    /** Read it although it's the same ([TrackEntity.readAgain]). */
    val readAgain: Boolean = false
)

/**
 * An artist's picture in SQL (`ar`: the artist): one chosen by hand, else a followed Spotify
 * artist's of the same name, else Deezer's.
 */
private const val ARTIST_PICTURE = """
    COALESCE(
        (SELECT p.url FROM artist_picture p WHERE p.artistKey = ar.key AND p.pinned = 1),
        (SELECT s.imageUrl FROM spotify_artist s WHERE s.followedPosition IS NOT NULL
         AND lower(s.name) = lower(ar.name) AND s.imageUrl IS NOT NULL ORDER BY s.followedPosition LIMIT 1),
        (SELECT p.url FROM artist_picture p WHERE p.artistKey = ar.key))
"""

/** An album artist with how many albums they have. */
data class ArtistRow(
    val key: String,
    val name: String,
    val albumCount: Int,
    val sortName: String = name.lowercase(),
    /** When their first album was added (Jewelcase's rule: a new album doesn't move them up). */
    val added: Long = 0,
    /** Their picture: a followed Spotify artist's of the same name, else one found online. */
    val imageUrl: String? = null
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

/** One song's album artists and their MusicBrainz IDs, and its release's. */
data class ArtistMbids(val albumArtists: List<String>, val mbAlbumArtistIds: List<String>, val mbAlbumId: String?)

@Dao
interface LibraryDao :
    SongFinder,
    ArtistPictureStore,
    AboutStore {
    /** The reading chosen for a song's Chinese lyrics ([SongLanguageEntity]). */
    @Query("SELECT language FROM song_language WHERE song = :song")
    fun songLanguage(song: String): Flow<String?>

    @Upsert
    suspend fun chooseSongLanguage(choice: SongLanguageEntity)

    @Query("DELETE FROM song_language WHERE song = :song")
    suspend fun forgetSongLanguage(song: String)

    @Query(
        "SELECT id, relativePath, lastModified, size, added, coverKey, hasCover, documentUri, readAgain FROM track"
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
        SELECT ar.key, ar.name, COUNT(DISTINCT al.groupKey) AS albumCount, ar.sortName, MIN(al.added) AS added,
               $ARTIST_PICTURE AS imageUrl
        FROM artist ar JOIN artist_album aa ON aa.artistKey = ar.key JOIN album al ON al.key = aa.albumKey
        GROUP BY ar.key ORDER BY ar.sortName
        """
    )
    fun artists(): Flow<List<ArtistRow>>

    // Search (DESIGN.md §7.2): words anywhere, case aside. Not LIKE: "%" and "_" would
    // stand for any letters.

    @Query(
        """
        SELECT t.id, t.title, t.artist, a.title AS albumTitle, t.durationMs, t.coverKey, t.format
        FROM track t LEFT JOIN album_track at ON at.trackId = t.id LEFT JOIN album a ON a.key = at.albumKey
        WHERE instr(lower(t.title), lower(:query)) > 0 OR instr(lower(t.artist), lower(:query)) > 0
        GROUP BY t.id ORDER BY t.title LIMIT 30
        """
    )
    fun searchTracks(query: String): Flow<List<SongChoiceRow>>

    @Query(
        """
        SELECT * FROM album WHERE key = groupKey
          AND (instr(lower(title), lower(:query)) > 0 OR instr(lower(artistCredit), lower(:query)) > 0)
        ORDER BY artistSort, sortTitle LIMIT 30
        """
    )
    fun searchAlbums(query: String): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT ar.key, ar.name, COUNT(DISTINCT al.groupKey) AS albumCount, ar.sortName, MIN(al.added) AS added,
               $ARTIST_PICTURE AS imageUrl
        FROM artist ar JOIN artist_album aa ON aa.artistKey = ar.key JOIN album al ON al.key = aa.albumKey
        WHERE instr(lower(ar.name), lower(:query)) > 0
        GROUP BY ar.key ORDER BY ar.sortName LIMIT 30
        """
    )
    fun searchArtists(query: String): Flow<List<ArtistRow>>

    @Query("SELECT * FROM artist WHERE key = :key")
    fun artist(key: String): Flow<ArtistEntity?>

    // Another device's songs (the desktop sync, docs/SYNC.md) ---------------------------------

    @Query("SELECT * FROM track WHERE relativePath = :path")
    override suspend fun trackByPath(path: String): TrackEntity?

    @Query("SELECT * FROM track WHERE isrc = :isrc")
    override suspend fun tracksByIsrc(isrc: String): List<TrackEntity>

    @Query("SELECT * FROM track WHERE lower(title) = lower(:title) AND lower(artist) = lower(:artist)")
    override suspend fun tracksNamed(title: String, artist: String): List<TrackEntity>

    /** Every file's path below the music folder (a playlist file's locations end with one). */
    @Query("SELECT id, relativePath FROM track")
    suspend fun trackPaths(): List<TrackPath>

    // Artist pictures (DESIGN.md §7.3) ---------------------------------------------------------

    /** The picture an artist page shows, as in [artists]. */
    @Query("SELECT $ARTIST_PICTURE FROM artist ar WHERE ar.key = :key")
    fun artistPicture(key: String): Flow<String?>

    /** The online lookup's entry for an artist, found or not. */
    @Query("SELECT * FROM artist_about WHERE `key` = :key")
    fun about(key: String): Flow<ArtistAboutEntity?>

    @Query("SELECT * FROM artist_about WHERE `key` = :key")
    override suspend fun aboutNow(key: String): ArtistAboutEntity?

    @Upsert
    override suspend fun saveAbout(about: ArtistAboutEntity)

    /** A library artist's MusicBrainz IDs from the tags (album artists by position) and their releases. */
    @Query(
        """
        SELECT t.albumArtists, t.mbAlbumArtistIds, t.mbAlbumId FROM track t
        JOIN album_track at ON at.trackId = t.id
        JOIN artist_album aa ON aa.albumKey = at.albumKey AND aa.artistKey = :key
        """
    )
    suspend fun artistMbids(key: String): List<ArtistMbids>

    @Query("SELECT * FROM artist_picture WHERE artistKey = :key")
    fun pictureEntry(key: String): Flow<ArtistPictureEntity?>

    @Query("SELECT * FROM artist_picture WHERE artistKey = :key")
    override suspend fun pictureEntryNow(key: String): ArtistPictureEntity?

    @Upsert
    override suspend fun savePicture(picture: ArtistPictureEntity)

    @Query("DELETE FROM artist_picture WHERE artistKey = :key")
    override suspend fun deletePicture(key: String)

    /** Whether a followed Spotify artist of this name has a picture (no need to ask Deezer). */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM spotify_artist WHERE followedPosition IS NOT NULL " +
            "AND lower(name) = lower(:name) AND imageUrl IS NOT NULL)"
    )
    override suspend fun hasSpotifyPicture(name: String): Boolean

    /**
     * Album artists whose picture to look up: none from Spotify, and no entry, or a found one
     * checked before [foundBefore], or a miss checked before [missedBefore]. In the list's order.
     */
    @Query(
        """
        SELECT ar.* FROM artist ar LEFT JOIN artist_picture p ON p.artistKey = ar.key
        WHERE EXISTS(SELECT 1 FROM artist_album aa WHERE aa.artistKey = ar.key)
          AND NOT EXISTS(SELECT 1 FROM spotify_artist s WHERE s.followedPosition IS NOT NULL
                         AND lower(s.name) = lower(ar.name) AND s.imageUrl IS NOT NULL)
          AND (p.pinned IS NULL OR p.pinned = 0)
          AND (p.artistKey IS NULL OR (p.url IS NOT NULL AND p.checkedAt < :foundBefore)
               OR (p.url IS NULL AND p.checkedAt < :missedBefore))
        ORDER BY ar.sortName
        """
    )
    override suspend fun artistsWithoutPicture(foundBefore: Long, missedBefore: Long): List<ArtistEntity>

    /** The titles of an artist's albums (to tell artists of the same name apart on Deezer). */
    @Query(
        "SELECT DISTINCT al.title FROM artist_album aa JOIN album al ON al.key = aa.albumKey WHERE aa.artistKey = :key"
    )
    override suspend fun artistAlbumTitles(key: String): List<String>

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
    @Query("SELECT `key` FROM artist WHERE lower(name) = lower(:name) LIMIT 1")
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

    /** The songs played lately, oldest first. */
    @Transaction
    @Query("SELECT * FROM recently_played ORDER BY id")
    fun recentlyPlayed(): Flow<List<RecentlyPlayedRow>>

    @Insert
    suspend fun insertRecentlyPlayed(song: RecentlyPlayedEntity)

    @Query(
        "DELETE FROM recently_played WHERE id NOT IN (SELECT id FROM recently_played ORDER BY id DESC LIMIT :keep)"
    )
    suspend fun trimRecentlyPlayed(keep: Int)

    @Transaction
    suspend fun addRecentlyPlayed(song: RecentlyPlayedEntity) {
        insertRecentlyPlayed(song)
        trimRecentlyPlayed(RECENTLY_PLAYED)
    }

    @Query("DELETE FROM recently_played")
    suspend fun clearRecentlyPlayed()

    companion object {
        /** How many songs *Recently Played* has (Jewelcase's `HISTORY_SHOWN`). */
        const val RECENTLY_PLAYED = 30
    }
}
