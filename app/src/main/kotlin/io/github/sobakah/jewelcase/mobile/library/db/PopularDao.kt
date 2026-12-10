package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

/** What artist pages' Popular sections keep of Deezer's answers and Spotify's songs (`library/PopularSongs`). */
@Dao
interface PopularDao {
    @Query("SELECT * FROM deezer_artist WHERE `key` = :key")
    suspend fun deezerArtist(key: String): DeezerArtistEntity?

    @Upsert
    suspend fun saveDeezerArtist(artist: DeezerArtistEntity)

    @Query("SELECT * FROM deezer_popular WHERE deezerArtistId = :deezerArtistId")
    suspend fun top(deezerArtistId: Long): DeezerPopularEntity?

    @Upsert
    suspend fun saveTop(top: DeezerPopularEntity)

    @Query("SELECT * FROM deezer_spotify_match WHERE deezerSongId IN (:deezerSongIds)")
    suspend fun matches(deezerSongIds: List<Long>): List<DeezerSpotifyMatchEntity>

    @Upsert
    suspend fun saveMatch(match: DeezerSpotifyMatchEntity)
}
