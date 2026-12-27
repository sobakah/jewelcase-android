package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.sobakah.jewelcase.mobile.lyrics.RomanizationStore

/** How many entries of a kind, and about how many bytes their text takes. */
data class KeptRows(val count: Int, val bytes: Long)

/**
 * What's kept from online sources, counted and cleared by kind (Settings → *Kept on This
 * Phone*, `KeptData`), all of it or what was kept before a time ([before], Unix ms; everything:
 * `Long.MAX_VALUE`). The user's own stays: saved albums, followed artists, pictures chosen by
 * hand, playlists. The bytes are the text's (`LENGTH(CAST(… AS BLOB))`), not the file's pages.
 */
@Dao
interface KeptDao : RomanizationStore {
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

    /** Deezer's popular songs found on Spotify (artist pages' Popular sections). */
    @Query(
        """
        SELECT COUNT(*) AS count, IFNULL(SUM(8 + LENGTH(uri) + LENGTH(CAST(title AS BLOB))
               + LENGTH(CAST(artists AS BLOB)) + IFNULL(LENGTH(CAST(album AS BLOB)), 0)
               + IFNULL(LENGTH(imageUrl), 0)), 0) AS bytes
        FROM deezer_spotify_match WHERE keptAt < :before
        """
    )
    suspend fun popularMatches(before: Long): KeptRows

    @Query("DELETE FROM deezer_spotify_match WHERE keptAt < :before")
    suspend fun deletePopularMatches(before: Long)

    /** Songs' and artists' pictures looked up for the listening statistics. */
    @Query(
        """
        SELECT COUNT(*) AS count, IFNULL(SUM(bytes), 0) AS bytes FROM (
            SELECT LENGTH(uri) + IFNULL(LENGTH(imageUrl), 0) AS bytes FROM play_song_found WHERE keptAt < :before
            UNION ALL SELECT LENGTH(CAST(name AS BLOB)) + IFNULL(LENGTH(imageUrl), 0)
                FROM play_artist_found WHERE keptAt < :before
        )
        """
    )
    suspend fun playPictures(before: Long): KeptRows

    @Query("DELETE FROM play_song_found WHERE keptAt < :before")
    suspend fun deleteSongsFound(before: Long)

    @Query("DELETE FROM play_artist_found WHERE keptAt < :before")
    suspend fun deleteArtistsFound(before: Long)

    /** Library songs' Spotify versions, found for adding them to a Spotify playlist. */
    @Query(
        """
        SELECT COUNT(*) AS count, IFNULL(SUM(8 + IFNULL(LENGTH(uri), 0) + IFNULL(LENGTH(CAST(title AS BLOB)), 0)
               + LENGTH(CAST(artists AS BLOB)) + IFNULL(LENGTH(CAST(album AS BLOB)), 0)
               + IFNULL(LENGTH(imageUrl), 0)), 0) AS bytes
        FROM spotify_version WHERE checked < :before
        """
    )
    suspend fun versions(before: Long): KeptRows

    @Query("DELETE FROM spotify_version WHERE checked < :before")
    suspend fun deleteVersions(before: Long)

    /** Albums neither saved nor among an artist's releases, and without their songs: nothing leads to them. */
    @Query(
        """
        DELETE FROM spotify_album WHERE savedPosition IS NULL
          AND id NOT IN (SELECT albumId FROM spotify_artist_release)
          AND id NOT IN (SELECT albumId FROM spotify_album_songs)
        """
    )
    suspend fun deleteUnusedAlbums()

    /**
     * The pictures and genres of artists neither followed nor with releases kept. Their names stay
     * for good: the statistics need them to keep a joint name whole ([StatsDao.artistNames]).
     */
    @Query(
        """
        UPDATE spotify_artist SET imageUrl = NULL, genres = '' WHERE followedPosition IS NULL
          AND (imageUrl IS NOT NULL OR genres <> '')
          AND id NOT IN (SELECT artistId FROM spotify_artist_release)
        """
    )
    suspend fun forgetUnusedArtistsDetails()

    /**
     * Albums' songs, songs' links and versions, artists' releases, songs found for Deezer's and
     * pictures found for plays, then the albums only those needed and such artists' pictures and
     * genres (they have no time of their own); saved albums, followed artists and the plays themselves stay.
     */
    @Transaction
    suspend fun clearSpotify(before: Long) {
        deletePopularMatches(before)
        deleteSongsFound(before)
        deleteArtistsFound(before)
        deleteAlbumSongs(before)
        deleteTrackLinks(before)
        deleteReleases(before)
        forgetReleasesRead(before)
        deleteVersions(before)
        deleteUnusedAlbums()
        forgetUnusedArtistsDetails()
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

    /** Deezer's popular songs, by artist (counted once each), and which Deezer artist a page is. */
    @Query(
        """
        SELECT (SELECT COUNT(*) FROM deezer_popular WHERE readAt < :before) AS count,
               IFNULL((SELECT SUM(8 + LENGTH(CAST(songs AS BLOB))) FROM deezer_popular WHERE readAt < :before), 0)
               + IFNULL((SELECT SUM(8 + LENGTH(CAST(`key` AS BLOB))) FROM deezer_artist WHERE checkedAt < :before), 0)
               AS bytes
        """
    )
    suspend fun popular(before: Long): KeptRows

    @Query("DELETE FROM deezer_popular WHERE readAt < :before")
    suspend fun deletePopular(before: Long)

    @Query("DELETE FROM deezer_artist WHERE checkedAt < :before")
    suspend fun deleteDeezerArtists(before: Long)

    @Transaction
    suspend fun clearPopular(before: Long) {
        deletePopular(before)
        deleteDeezerArtists(before)
    }

    @Query("SELECT * FROM auto_romanized WHERE `key` = :key")
    override suspend fun romanized(key: String): AutoRomanizedEntity?

    @Upsert
    override suspend fun saveRomanized(romanized: AutoRomanizedEntity)
}
