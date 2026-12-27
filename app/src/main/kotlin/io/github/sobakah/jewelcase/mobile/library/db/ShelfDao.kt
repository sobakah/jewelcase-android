package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A library album as far as telling the same release goes (Rust `AlbumFacts`). */
data class LibraryAlbumFactsRow(
    val key: String,
    val title: String,
    val year: Int?,
    val trackCount: Int,
    val barcode: String?
)

/**
 * Spotify's saved albums, followed artists and artists' releases (CONCEPT.md §9.8), shown
 * apart from the library: the shelves at the end of Albums and Artists, and Spotify's album and
 * artist pages.
 */
@Dao
interface ShelfDao {
    // Saved albums -------------------------------------------------------------------------

    /** The shelf: saved albums that aren't in the library, newest saved first. */
    @Query("SELECT * FROM spotify_album WHERE savedPosition IS NOT NULL AND inLibrary = 0 ORDER BY savedPosition")
    fun savedAlbums(): Flow<List<SpotifyAlbumEntity>>

    @Query("SELECT * FROM spotify_album")
    suspend fun allAlbums(): List<SpotifyAlbumEntity>

    @Query("SELECT * FROM spotify_album WHERE id = :id")
    fun album(id: String): Flow<SpotifyAlbumEntity?>

    @Query("SELECT * FROM spotify_album WHERE id = :id")
    suspend fun albumNow(id: String): SpotifyAlbumEntity?

    @Upsert
    suspend fun upsertAlbums(albums: List<SpotifyAlbumEntity>)

    @Query("UPDATE spotify_album SET savedPosition = NULL")
    suspend fun clearSaved()

    @Transaction
    suspend fun replaceSaved(albums: List<SpotifyAlbumEntity>) {
        clearSaved()
        upsertAlbums(albums)
    }

    /** Saved just now: first on the shelf, as Spotify lists it (Jewelcase's `set_position`). */
    @Query(
        """
        UPDATE spotify_album SET savedPosition = (SELECT COALESCE(MIN(savedPosition), 0) - 1 FROM spotify_album)
        WHERE id = :id AND savedPosition IS NULL
        """
    )
    suspend fun saveFirst(id: String)

    @Query("UPDATE spotify_album SET savedPosition = NULL WHERE id = :id")
    suspend fun unsave(id: String)

    @Query("UPDATE spotify_album SET inLibrary = :inLibrary WHERE id = :id")
    suspend fun setInLibrary(id: String, inLibrary: Boolean)

    // Artists --------------------------------------------------------------------------------

    /** Followed artists in Spotify's order. */
    @Query("SELECT * FROM spotify_artist WHERE followedPosition IS NOT NULL ORDER BY followedPosition")
    fun followedArtists(): Flow<List<SpotifyArtistEntity>>

    @Query("SELECT * FROM spotify_artist")
    suspend fun allArtists(): List<SpotifyArtistEntity>

    @Query("SELECT * FROM spotify_artist WHERE id = :id")
    fun artist(id: String): Flow<SpotifyArtistEntity?>

    @Query("SELECT * FROM spotify_artist WHERE id = :id")
    suspend fun artistNow(id: String): SpotifyArtistEntity?

    /** A followed artist of this name (the library's artists have no Spotify ID on the phone). */
    @Query("SELECT * FROM spotify_artist WHERE followedPosition IS NOT NULL AND lower(name) = lower(:name) LIMIT 1")
    fun followedNamed(name: String): Flow<SpotifyArtistEntity?>

    /**
     * The Spotify artist of this name a library artist's Follow is for: a followed one, else the
     * only one the app knows. Of several unfollowed ones of the name (choosing a picture keeps
     * them all) none: Follow could follow a stranger. Those of whom only the name is left
     * ([KeptDao.clearSpotify]) don't count beside one with a picture or genres.
     */
    @Query(
        """
        WITH named AS (
            SELECT *, imageUrl IS NOT NULL OR genres <> '' AS detailed
            FROM spotify_artist WHERE lower(name) = lower(:name)
        )
        SELECT id, name, imageUrl, genres, followedPosition, releasesReadAt, releasesTotal FROM named
        WHERE followedPosition IS NOT NULL
          OR (detailed = (SELECT MAX(detailed) FROM named)
            AND (SELECT COUNT(*) FROM named other WHERE other.detailed = named.detailed) = 1)
        ORDER BY followedPosition IS NULL, followedPosition LIMIT 1
        """
    )
    fun knownNamed(name: String): Flow<SpotifyArtistEntity?>

    /** Followed just now: first, as Spotify lists them. */
    @Query(
        """
        UPDATE spotify_artist SET followedPosition = (SELECT COALESCE(MIN(followedPosition), 0) - 1 FROM spotify_artist)
        WHERE id = :id AND followedPosition IS NULL
        """
    )
    suspend fun followFirst(id: String)

    @Query("UPDATE spotify_artist SET followedPosition = NULL WHERE id = :id")
    suspend fun unfollow(id: String)

    @Upsert
    suspend fun upsertArtists(artists: List<SpotifyArtistEntity>)

    @Query("UPDATE spotify_artist SET followedPosition = NULL")
    suspend fun clearFollowed()

    @Transaction
    suspend fun replaceFollowed(artists: List<SpotifyArtistEntity>) {
        clearFollowed()
        upsertArtists(artists)
    }

    @Query("UPDATE spotify_artist SET releasesReadAt = :readAt, releasesTotal = :total WHERE id = :id")
    suspend fun setReleasesRead(id: String, readAt: Long, total: Int)

    // Releases ------------------------------------------------------------------------------

    @Query(
        """
        SELECT a.* FROM spotify_artist_release r JOIN spotify_album a ON a.id = r.albumId
        WHERE r.artistId = :artistId ORDER BY r.position
        """
    )
    fun releases(artistId: String): Flow<List<SpotifyAlbumEntity>>

    @Query("SELECT COUNT(*) FROM spotify_artist_release WHERE artistId = :artistId")
    suspend fun releaseCount(artistId: String): Int

    @Query("DELETE FROM spotify_artist_release WHERE artistId = :artistId")
    suspend fun clearReleases(artistId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReleases(releases: List<SpotifyArtistReleaseEntity>)

    // Kept answers (version 20) --------------------------------------------------------------

    @Query("SELECT * FROM spotify_album_songs WHERE albumId = :albumId")
    suspend fun albumSongs(albumId: String): SpotifyAlbumSongsEntity?

    @Upsert
    suspend fun saveAlbumSongs(songs: SpotifyAlbumSongsEntity)

    @Query("SELECT * FROM spotify_track_links WHERE trackId = :trackId")
    suspend fun trackLinks(trackId: String): SpotifyTrackLinksEntity?

    @Upsert
    suspend fun saveTrackLinks(links: SpotifyTrackLinksEntity)

    // The library, for the same release -------------------------------------------------------

    @Query(
        """
        SELECT al.key, al.title, al.year, al.trackCount,
               (SELECT MIN(t.barcode) FROM album_track at JOIN track t ON t.id = at.trackId
                WHERE at.albumKey = al.key AND t.barcode IS NOT NULL AND t.barcode != '') AS barcode
        FROM album al
        """
    )
    suspend fun libraryAlbumFacts(): List<LibraryAlbumFactsRow>

    @Query("SELECT * FROM album_artist ORDER BY albumKey, position")
    suspend fun libraryAlbumArtists(): List<AlbumArtistEntity>

    // The account ---------------------------------------------------------------------------

    @Query("DELETE FROM spotify_album")
    suspend fun deleteAlbums()

    /** Only the artists' names stay: the statistics need them ([StatsDao.artistNames]). */
    @Query(
        """
        UPDATE spotify_artist SET imageUrl = NULL, genres = '', followedPosition = NULL,
          releasesReadAt = NULL, releasesTotal = NULL
        """
    )
    suspend fun forgetArtists()

    @Query("DELETE FROM spotify_artist_release")
    suspend fun deleteReleases()

    @Transaction
    suspend fun forgetAccount() {
        deleteReleases()
        deleteAlbums()
        forgetArtists()
    }
}
