package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction

/**
 * What's kept from online sources, counted and cleared by kind (Settings → *Kept on This
 * Phone*, `KeptData`). The user's own stays: saved albums, followed artists, pictures chosen by
 * hand, playlists.
 */
@Dao
interface KeptDao {
    /** Albums' songs, songs' links, and the artists whose releases are kept. */
    @Query(
        """
        SELECT (SELECT COUNT(*) FROM spotify_album_songs) + (SELECT COUNT(*) FROM spotify_track_links)
             + (SELECT COUNT(DISTINCT artistId) FROM spotify_artist_release)
        """
    )
    suspend fun spotifyCount(): Int

    @Query("DELETE FROM spotify_album_songs")
    suspend fun deleteAlbumSongs()

    @Query("DELETE FROM spotify_track_links")
    suspend fun deleteTrackLinks()

    @Query("DELETE FROM spotify_artist_release")
    suspend fun deleteReleases()

    @Query("UPDATE spotify_artist SET releasesReadAt = NULL, releasesTotal = NULL")
    suspend fun forgetReleasesRead()

    @Transaction
    suspend fun clearSpotify() {
        deleteAlbumSongs()
        deleteTrackLinks()
        deleteReleases()
        forgetReleasesRead()
    }

    @Query("SELECT COUNT(*) FROM online_lyrics")
    suspend fun lyricsCount(): Int

    @Query("DELETE FROM online_lyrics")
    suspend fun clearLyrics()

    @Query("SELECT COUNT(*) FROM auto_romanized")
    suspend fun romanizedCount(): Int

    @Query("DELETE FROM auto_romanized")
    suspend fun clearRomanized()

    @Query("SELECT COUNT(*) FROM artist_about")
    suspend fun aboutCount(): Int

    @Query("DELETE FROM artist_about")
    suspend fun clearAbout()

    /** Pictures found automatically (Deezer's, and misses); chosen ones stay. */
    @Query("SELECT COUNT(*) FROM artist_picture WHERE pinned = 0")
    suspend fun pictureCount(): Int

    @Query("DELETE FROM artist_picture WHERE pinned = 0")
    suspend fun clearPictures()

    @Query("SELECT * FROM auto_romanized WHERE `key` = :key")
    suspend fun romanized(key: String): AutoRomanizedEntity?

    @androidx.room.Upsert
    suspend fun saveRomanized(romanized: AutoRomanizedEntity)
}
