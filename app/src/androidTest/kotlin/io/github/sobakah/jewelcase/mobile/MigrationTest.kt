package io.github.sobakah.jewelcase.mobile

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import org.junit.Assert.assertEquals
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

    /** The oldest a release made (0.1.0), all the way: what's the user's own stays. */
    @Test
    fun version18ToNowKeepsPlaylistsPlaysAndTheQueue() {
        helper.createDatabase(DB18, 18).use { db ->
            db.execSQL("INSERT INTO local_playlist (id, name, created, modified, syncId) VALUES (1, 'Mine', 1, 1, 'p')")
            db.execSQL(
                "INSERT INTO local_playlist_item (playlistId, position, trackId, title, artists, durationMs, added) " +
                    "VALUES (1, 0, 7, 'Yun', 'RM', 1000, 1)"
            )
            db.execSQL(
                "INSERT INTO play_log (played, msPlayed, durationMs, title, imageUrl) VALUES (1, 30000, 60000, 'X', 'u')"
            )
            db.execSQL("INSERT INTO queue_entry (position, kind, localTrackId, artists) VALUES (0, 'local', 7, '')")
        }
        helper.runMigrationsAndValidate(DB18, 30, true).use { db ->
            fun row(sql: String) = db.query(sql).use { c ->
                c.moveToFirst()
                List(c.columnCount) { c.getString(it) }
            }
            assertEquals(
                listOf("Mine", "p", "Yun"),
                row(
                    "SELECT p.name, p.syncId, i.title FROM local_playlist p JOIN local_playlist_item i ON playlistId = p.id"
                )
            )
            assertEquals(listOf("X", "u"), row("SELECT title, imageUrl FROM play_log"))
            assertEquals(listOf("7", "0", null), row("SELECT localTrackId, nextUp, place FROM queue_entry"))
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

    /** Files with several artists can't be told, so all are read again. */
    @Test
    fun version27To28ReadsEveryFileAgain() {
        helper.createDatabase(DB28, 27).use { db ->
            db.execSQL(
                "INSERT INTO track (id, relativePath, documentUri, lastModified, size, added, albumArtists, genres, " +
                    "mbAlbumArtistIds, compilation, hasLyrics, lyricsSynced, hasCover, durationMs, format) " +
                    "VALUES (7, 'a.flac', 'u', 5, 6, 1, '', '', '', 0, 0, 0, 0, 1000, 'FLAC')"
            )
        }
        helper.runMigrationsAndValidate(DB28, 28, true).use { db ->
            db.query("SELECT id, lastModified, artists, readAgain FROM track").use {
                it.moveToFirst()
                assertEquals(listOf("7", "5", "", "1"), List(it.columnCount, it::getString))
            }
        }
    }

    /** Plays of Spotify's songs: its kept list first, else split with the names known, once. */
    @Test
    fun version28To29ListsThePlaysArtists() {
        val s = "\u001f"
        helper.createDatabase(DB29, 28).use { db ->
            fun play(uri: String?, artist: String, albumArtist: String?) = db.execSQL(
                "INSERT INTO play_log (played, msPlayed, durationMs, spotifyUri, title, artist, albumArtist) " +
                    "VALUES ((SELECT COUNT(*) FROM play_log), 1, 1, ?, 'T', ?, ?)",
                arrayOf(uri, artist, albumArtist)
            )
            db.execSQL("INSERT INTO artist (`key`, name, sortName) VALUES ('k', 'Earth, Wind & Fire', 'E')")
            for ((id, name, image) in listOf(
                Triple("n", "Sly, The Stone", null),
                Triple("p", "Pictured", "u")
            )) {
                db.execSQL(
                    "INSERT INTO spotify_artist (id, name, imageUrl, genres) VALUES (?, ?, ?, '')",
                    arrayOf(id, name, image)
                )
            }
            db.execSQL(
                "INSERT INTO recently_played (spotifyUri, artists) " +
                    "VALUES ('kept', 'Kali Uchis${s}Salt, Pepper'), ('joined', 'A, B')"
            )
            play("kept", "Kali Uchis, Salt, Pepper", "Kali Uchis")
            play("library", "A, Earth, Wind & Fire", "A")
            play("spotify", "A, Sly, The Stone", "A")
            play("first", "Tyler, The Creator, B", "Tyler, The Creator")
            play("joined", "A, B", "A")
            play(null, "A, B", "A")
        }
        helper.runMigrationsAndValidate(DB29, 29, true).use { db ->
            fun column(sql: String) =
                db.query(sql).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            assertEquals(
                listOf(
                    "Kali Uchis${s}Salt, Pepper",
                    "A${s}Earth, Wind & Fire",
                    "A${s}Sly, The Stone",
                    "Tyler, The Creator${s}B",
                    "A${s}B",
                    ""
                ),
                column("SELECT artists FROM play_log ORDER BY played")
            )
        }
    }

    @Test
    fun version29To30ForgetsSpotifyArtistsOfWhomOnlyTheNameIsLeft() {
        helper.createDatabase(DB30, 29).use { db ->
            for ((id, values) in listOf(
                "bare" to "NULL, '', NULL",
                "pictured" to "'u', '', NULL",
                "genre" to "NULL, 'pop', NULL",
                "followed" to "NULL, '', 0",
                "released" to "NULL, '', NULL"
            )) {
                db.execSQL(
                    "INSERT INTO spotify_artist (id, name, imageUrl, genres, followedPosition) VALUES ('$id', 'N', $values)"
                )
            }
            db.execSQL("INSERT INTO spotify_artist_release (artistId, position, albumId) VALUES ('released', 0, 'a')")
        }
        helper.runMigrationsAndValidate(DB30, 30, true).use { db ->
            db.query("SELECT id FROM spotify_artist ORDER BY id").use {
                val ids = buildList { while (it.moveToNext()) add(it.getString(0)) }
                assertEquals(listOf("followed", "genre", "pictured", "released"), ids)
            }
        }
    }

    /** A name with a comma is known from a song this phone played without a guest. */
    @Test
    fun version30To31KeepsNamesWithACommaWhole() {
        val s = "\u001f"
        helper.createDatabase(DB31, 30).use { db ->
            fun play(artist: String, albumArtist: String, artists: String, remoteId: String?) = db.execSQL(
                "INSERT INTO play_log (played, msPlayed, durationMs, spotifyUri, title, artist, albumArtist, " +
                    "artists, remoteId) VALUES ((SELECT COUNT(*) FROM play_log), 1, 1, 'u', 'T', ?, ?, ?, ?)",
                arrayOf(artist, albumArtist, artists, remoteId)
            )
            play("Tyler, The Creator", "Tyler, The Creator", "Tyler${s}The Creator", null)
            play("A, Tyler, The Creator", "A", "A${s}Tyler${s}The Creator", null)
            play("RM, eAeon", "RM", "RM${s}eAeon", null)
            // The computer's album artist may be all of them.
            play("B, C", "B, C", "B${s}C", "desk:1")
        }
        helper.runMigrationsAndValidate(DB31, 31, true).use { db ->
            db.query("SELECT artists FROM play_log ORDER BY played").use {
                assertEquals(
                    listOf("Tyler, The Creator", "A${s}Tyler, The Creator", "RM${s}eAeon", "B${s}C"),
                    buildList { while (it.moveToNext()) add(it.getString(0)) }
                )
            }
        }
    }

    private companion object {
        const val DB18 = "migration-test-18"
        const val DB25 = "migration-test-25"
        const val DB28 = "migration-test-28"
        const val DB29 = "migration-test-29"
        const val DB30 = "migration-test-30"
        const val DB31 = "migration-test-31"
    }
}
