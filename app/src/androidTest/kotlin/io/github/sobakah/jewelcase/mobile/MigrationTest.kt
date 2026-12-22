package io.github.sobakah.jewelcase.mobile

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The migrations since the first release, from the exported schemas (app/schemas). */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LibraryDatabase::class.java
    )

    /** The oldest a release made (0.1.0), all the way. */
    @Test
    fun version18ToNowKeepsThePlaylists() {
        helper.createDatabase(DB18, 18).use { db ->
            db.execSQL("INSERT INTO local_playlist (id, name, created, modified, syncId) VALUES (1, 'Mine', 1, 1, 'p')")
        }
        helper.runMigrationsAndValidate(DB18, 26, true).use { db ->
            db.query("SELECT name FROM local_playlist").use {
                it.moveToFirst()
                assertEquals("Mine", it.getString(0))
            }
        }
    }

    @Test
    fun version19To20AddsWhatIsKeptAndLeavesTheRest() {
        helper.createDatabase(DB20, 19).use { db ->
            db.execSQL("INSERT INTO local_playlist (id, name, created, modified, syncId) VALUES (1, 'Mine', 1, 1, 'p')")
        }
        helper.runMigrationsAndValidate(DB20, 20, true).use { db ->
            db.execSQL("INSERT INTO spotify_album_songs (albumId, songs, readAt) VALUES ('a', '[]', 1)")
            db.execSQL("INSERT INTO spotify_track_links (trackId, albumId, artists) VALUES ('t', NULL, '[]')")
            db.execSQL("INSERT INTO auto_romanized (`key`, lines, checkedAt) VALUES ('k', NULL, 1)")
            db.query("SELECT name FROM local_playlist").use {
                it.moveToFirst()
                assertEquals("Mine", it.getString(0))
            }
        }
    }

    @Test
    fun version20To21GivesKeptLinksNoTime() {
        helper.createDatabase(DB21, 20).use { db ->
            db.execSQL("INSERT INTO spotify_track_links (trackId, albumId, artists) VALUES ('t', NULL, '[]')")
        }
        helper.runMigrationsAndValidate(DB21, 21, true).use { db ->
            db.query("SELECT keptAt FROM spotify_track_links").use {
                it.moveToFirst()
                assertEquals(0L, it.getLong(0))
            }
        }
    }

    @Test
    fun version22To23AddsPopularSongsAndKeepsThePlayLog() {
        helper.createDatabase(DB23, 22).use { db ->
            db.execSQL(
                "INSERT INTO play_log (played, msPlayed, durationMs, trackId, spotifyUri, title, artist, album, " +
                    "albumArtist, genre, imageUrl, remoteId) VALUES (1, 30000, 60000, NULL, 'spotify:track:x', 'X', " +
                    "'A', NULL, 'A', NULL, NULL, NULL)"
            )
        }
        helper.runMigrationsAndValidate(DB23, 23, true).use { db ->
            db.execSQL("INSERT INTO deezer_artist (`key`, deezerId, checkedAt) VALUES ('name:a', 7, 1)")
            db.execSQL("INSERT INTO deezer_popular (deezerArtistId, songs, readAt) VALUES (7, '[]', 1)")
            db.execSQL(
                "INSERT INTO deezer_spotify_match (deezerSongId, uri, title, artists, album, durationMs, imageUrl, " +
                    "keptAt) VALUES (3, 'spotify:track:y', 'Y', 'A', NULL, 1000, NULL, 1)"
            )
            db.query("SELECT title FROM play_log").use {
                it.moveToFirst()
                assertEquals("X", it.getString(0))
            }
        }
    }

    @Test
    fun version23To24AddsPicturesFoundForPlaysAndKeepsTheLog() {
        helper.createDatabase(DB24, 23).use { db ->
            db.execSQL(
                "INSERT INTO play_log (played, msPlayed, durationMs, trackId, spotifyUri, title, artist, album, " +
                    "albumArtist, genre, imageUrl, remoteId) VALUES (1, 30000, 60000, NULL, 'spotify:track:x', 'X', " +
                    "'A', NULL, 'A', NULL, 'u', NULL)"
            )
        }
        helper.runMigrationsAndValidate(DB24, 24, true).use { db ->
            db.execSQL("INSERT INTO play_song_found (uri, imageUrl, durationMs, keptAt) VALUES ('s', NULL, 0, 1)")
            db.execSQL("INSERT INTO play_artist_found (name, imageUrl, keptAt) VALUES ('A', 'u', 1)")
            db.query("SELECT imageUrl FROM play_log").use {
                it.moveToFirst()
                assertEquals("u", it.getString(0))
            }
        }
    }

    /** 1.3.0's namesakes from a search go; followed artists and those with releases kept stay. */
    @Test
    fun version24To25ForgetsSpotifyArtistsNeitherFollowedNorOpened() {
        helper.createDatabase(DB25, 24).use { db ->
            for ((id, followed) in listOf("searched" to "NULL", "followed" to "0", "opened" to "NULL")) {
                db.execSQL(
                    "INSERT INTO spotify_artist (id, name, imageUrl, genres, followedPosition, releasesReadAt, " +
                        "releasesTotal) VALUES ('$id', 'Emp', 'u', '[]', $followed, NULL, NULL)"
                )
            }
            db.execSQL("INSERT INTO spotify_artist_release (artistId, position, albumId) VALUES ('opened', 0, 'a')")
        }
        helper.runMigrationsAndValidate(DB25, 25, true).use { db ->
            db.query("SELECT id FROM spotify_artist ORDER BY id").use {
                val ids = buildList { while (it.moveToNext()) add(it.getString(0)) }
                assertEquals(listOf("followed", "opened"), ids)
            }
        }
    }

    @Test
    fun version25To26KeepsTheQueue() {
        helper.createDatabase(DB26, 25).use { db ->
            db.execSQL("INSERT INTO queue_entry (position, kind, localTrackId, artists) VALUES (0, 'local', 7, '')")
        }
        helper.runMigrationsAndValidate(DB26, 26, true).use { db ->
            db.query("SELECT localTrackId, nextUp, place FROM queue_entry").use {
                it.moveToFirst()
                assertEquals(listOf(7, 0), listOf(it.getInt(0), it.getInt(1)))
                assertEquals(true, it.isNull(2))
            }
        }
    }

    private companion object {
        const val DB18 = "migration-test-18"
        const val DB20 = "migration-test-20"
        const val DB21 = "migration-test-21"
        const val DB23 = "migration-test-23"
        const val DB24 = "migration-test-24"
        const val DB25 = "migration-test-25"
        const val DB26 = "migration-test-26"
    }
}
