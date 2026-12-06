package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

/** How many entries of a kind, and about how many bytes their text takes. */
data class KeptRows(val count: Int, val bytes: Long)

/**
 * What's kept from online sources, counted and cleared by kind (Settings → *Kept on This
 * Phone*, `KeptData`), all of it or what was kept before a time ([before], Unix ms; everything:
 * `Long.MAX_VALUE`). The user's own stays: saved albums, followed artists, pictures chosen by
 * hand, playlists. The bytes are the text's (`LENGTH(CAST(… AS BLOB))`), not the file's pages.
 */
@Dao
interface KeptDao {
    @Query(
        """
        SELECT COUNT(*) AS count, IFNULL(SUM(LENGTH(albumId) + LENGTH(CAST(songs AS BLOB))), 0) AS bytes
        FROM spotify_album_songs WHERE readAt < :before
        """
    )
    suspend fun albumSongs(before: Long): KeptRows

    @Query(
        """
        SELECT COUNT(*) AS count,
               IFNULL(SUM(LENGTH(trackId) + IFNULL(LENGTH(albumId), 0) + LENGTH(CAST(artists AS BLOB))), 0) AS bytes
        FROM spotify_track_links WHERE keptAt < :before
        """
    )
    suspend fun trackLinks(before: Long): KeptRows

    /** Artists whose releases are kept (counted once each). */
    @Query(
        """
        SELECT COUNT(DISTINCT r.artistId) AS count, IFNULL(SUM(LENGTH(r.artistId) + LENGTH(r.albumId) + 4), 0) AS bytes
        FROM spotify_artist_release r LEFT JOIN spotify_artist a ON a.id = r.artistId
        WHERE IFNULL(a.releasesReadAt, 0) < :before
        """
    )
    suspend fun releases(before: Long): KeptRows

    @Query("DELETE FROM spotify_album_songs WHERE readAt < :before")
    suspend fun deleteAlbumSongs(before: Long)

    @Query("DELETE FROM spotify_track_links WHERE keptAt < :before")
    suspend fun deleteTrackLinks(before: Long)

    @Query(
        """
        DELETE FROM spotify_artist_release WHERE artistId NOT IN
            (SELECT id FROM spotify_artist WHERE releasesReadAt IS NOT NULL AND releasesReadAt >= :before)
        """
    )
    suspend fun deleteReleases(before: Long)

    @Query("UPDATE spotify_artist SET releasesReadAt = NULL, releasesTotal = NULL WHERE releasesReadAt < :before")
    suspend fun forgetReleasesRead(before: Long)

    /** Albums' songs, songs' links and artists' releases; saved albums and followed artists stay. */
    @Transaction
    suspend fun clearSpotify(before: Long) {
        deleteAlbumSongs(before)
        deleteTrackLinks(before)
        deleteReleases(before)
        forgetReleasesRead(before)
    }

    @Query(
        """
        SELECT COUNT(*) AS count, IFNULL(SUM(LENGTH(uri) + IFNULL(LENGTH(CAST(synced AS BLOB)), 0)
               + IFNULL(LENGTH(CAST(plain AS BLOB)), 0) + IFNULL(LENGTH(CAST(romanized AS BLOB)), 0)), 0) AS bytes
        FROM online_lyrics WHERE checked < :before
        """
    )
    suspend fun lyrics(before: Long): KeptRows

    @Query("DELETE FROM online_lyrics WHERE checked < :before")
    suspend fun clearLyrics(before: Long)

    @Query(
        """
        SELECT COUNT(*) AS count, IFNULL(SUM(LENGTH(`key`) + IFNULL(LENGTH(CAST(lines AS BLOB)), 0)), 0) AS bytes
        FROM auto_romanized WHERE checkedAt < :before
        """
    )
    suspend fun romanizedRows(before: Long): KeptRows

    @Query("DELETE FROM auto_romanized WHERE checkedAt < :before")
    suspend fun clearRomanized(before: Long)

    @Query(
        """
        SELECT COUNT(*) AS count, IFNULL(SUM(LENGTH(`key`) + LENGTH(language) + IFNULL(LENGTH(mbid), 0)
               + IFNULL(LENGTH(wikidataId), 0) + IFNULL(LENGTH(spotifyId), 0) + IFNULL(LENGTH(website), 0)
               + IFNULL(LENGTH(wikipediaUrl), 0) + IFNULL(LENGTH(CAST(bio AS BLOB)), 0)), 0) AS bytes
        FROM artist_about WHERE checkedAt < :before
        """
    )
    suspend fun about(before: Long): KeptRows

    @Query("DELETE FROM artist_about WHERE checkedAt < :before")
    suspend fun clearAbout(before: Long)

    /** Pictures found automatically (Deezer's, and misses); chosen ones stay. */
    @Query(
        """
        SELECT COUNT(*) AS count,
               IFNULL(SUM(LENGTH(artistKey) + IFNULL(LENGTH(url), 0) + IFNULL(LENGTH(source), 0)), 0) AS bytes
        FROM artist_picture WHERE pinned = 0 AND checkedAt < :before
        """
    )
    suspend fun pictures(before: Long): KeptRows

    @Query("DELETE FROM artist_picture WHERE pinned = 0 AND checkedAt < :before")
    suspend fun clearPictures(before: Long)

    @Query("SELECT * FROM auto_romanized WHERE `key` = :key")
    suspend fun romanized(key: String): AutoRomanizedEntity?

    @Upsert
    suspend fun saveRomanized(romanized: AutoRomanizedEntity)
}
