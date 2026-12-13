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

/** Every migration, from the exported schemas (app/schemas). */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LibraryDatabase::class.java
    )

    @Test
    fun version1To2KeepsTheLibraryAndAddsTheQueue() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL(
                """
                INSERT INTO track (id, relativePath, documentUri, lastModified, size, added, coverKey, title,
                    artist, album, albumArtist, albumArtists, albumArtistSort, disc, number, year, genres,
                    mbAlbumId, mbReleaseGroupId, mbAlbumArtistIds, releaseComment, releaseType, compilation,
                    isrc, barcode, gainTrackDb, gainAlbumDb, peakTrack, peakAlbum, hasLyrics, lyricsSynced,
                    hasCover, durationMs, format, bitrate, sampleRate, bitDepth, channels)
                VALUES (7, 'A/B/01.flac', 'doc:1', 1, 2, 3, NULL, 'Song', 'A', 'B', 'A', '', NULL, 1, 1, 2020,
                    '', NULL, NULL, '', NULL, NULL, 0, NULL, NULL, -7.5, NULL, NULL, NULL, 0, 0, 0, 1000, 'FLAC',
                    NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
        }
        helper.runMigrationsAndValidate(DB, 2, true).use { db ->
            db.query("SELECT title FROM track WHERE id = 7").use {
                it.moveToFirst()
                assertEquals("Song", it.getString(0))
            }
            db.execSQL("INSERT INTO queue_entry VALUES (0, 'local', 7, NULL, 'album:x')")
            db.execSQL("INSERT INTO queue_state VALUES (0, 0, 1234, 0, 0)")
        }
    }

    @Test
    fun version2To3AddsTheArtists() {
        helper.createDatabase(DB3, 2).use { db ->
            db.execSQL("INSERT INTO queue_entry VALUES (0, 'local', 7, NULL, 'album:x')")
        }
        helper.runMigrationsAndValidate(DB3, 3, true).use { db ->
            db.query("SELECT localTrackId FROM queue_entry").use {
                it.moveToFirst()
                assertEquals(7L, it.getLong(0))
            }
            db.execSQL("INSERT INTO artist VALUES ('name:a', 'A', 'a')")
            db.execSQL("INSERT INTO artist_album VALUES ('name:a', 'k', 'credit', 0)")
            db.execSQL("INSERT INTO artist_track VALUES ('name:a', 7)")
        }
    }

    @Test
    fun version3To4AddsSpotifyAndMusicBrainz() {
        helper.createDatabase(DB4, 3).use { db ->
            db.execSQL("INSERT INTO artist VALUES ('name:a', 'A', 'a')")
        }
        helper.runMigrationsAndValidate(DB4, 4, true).use { db ->
            db.query("SELECT name FROM artist").use {
                it.moveToFirst()
                assertEquals("A", it.getString(0))
            }
            db.execSQL("INSERT INTO spotify_playlist VALUES ('p', 'P', 'me', 1, 0, 's', NULL, 3, NULL, 0, 0)")
            db.execSQL(
                "INSERT INTO playlist_item VALUES ('p', 0, 'spotify:track:x', 'T', 'A', 'X', 1000, NULL, NULL, NULL, 0, 1)"
            )
            db.execSQL("INSERT INTO spotify_match VALUES ('spotify:track:x', 7, 1)")
            db.execSQL("INSERT INTO match_decision VALUES ('spotify:track:x', NULL, 'spotify')")
            db.execSQL("INSERT INTO mb_release VALUES ('r', 1, 1)")
            db.execSQL("INSERT INTO mb_isrc VALUES ('r', 1, 1, 'ABC000000001')")
        }
    }

    @Test
    fun version4To5RereadsFilesWithAnIsrcAndAsksMusicBrainzAgain() {
        helper.createDatabase(DB5, 4).use { db ->
            for ((id, isrc) in listOf(1 to "'ABC000000001'", 2 to "NULL")) {
                db.execSQL(
                    """
                    INSERT INTO track (id, relativePath, documentUri, lastModified, size, added, coverKey, title,
                        artist, album, albumArtist, albumArtists, albumArtistSort, disc, number, year, genres,
                        mbAlbumId, mbReleaseGroupId, mbAlbumArtistIds, releaseComment, releaseType, compilation,
                        isrc, barcode, gainTrackDb, gainAlbumDb, peakTrack, peakAlbum, hasLyrics, lyricsSynced,
                        hasCover, durationMs, format, bitrate, sampleRate, bitDepth, channels)
                    VALUES ($id, 'A/B/0$id.flac', 'doc:$id', 1000, 2, 3, NULL, 'Song', 'A', 'B', 'A', '', NULL, 1,
                        $id, 2020, '', 'r', NULL, '', NULL, NULL, 0, $isrc, NULL, NULL, NULL, NULL, NULL, 0, 0, 0,
                        1000, 'FLAC', NULL, NULL, NULL, NULL)
                    """.trimIndent()
                )
            }
            db.execSQL("INSERT INTO mb_release VALUES ('r', 1, 1)")
            db.execSQL("INSERT INTO mb_isrc VALUES ('r', 1, 2, 'ABC000000002')")
        }
        helper.runMigrationsAndValidate(DB5, 5, true).use { db ->
            db.query("SELECT id, lastModified, isrcs FROM track ORDER BY id").use {
                val rows =
                    buildList { while (it.moveToNext()) add(Triple(it.getLong(0), it.getLong(1), it.getString(2))) }
                // Only the file with an ISRC is read again.
                assertEquals(listOf(Triple(1L, -1L, ""), Triple(2L, 1000L, "")), rows)
            }
            for (table in listOf("mb_release", "mb_isrc")) {
                db.query("SELECT COUNT(*) FROM $table").use {
                    it.moveToFirst()
                    assertEquals(table, 0, it.getInt(0))
                }
            }
            // Several ISRCs for one song.
            db.execSQL("INSERT INTO mb_isrc VALUES ('r', 1, 2, 'ABC000000002')")
            db.execSQL("INSERT INTO mb_isrc VALUES ('r', 1, 2, 'ABC000000022')")
        }
    }

    @Test
    fun version5To6KeepsTheQueueAndTakesSpotifySongs() {
        helper.createDatabase(DB6, 5).use { db ->
            db.execSQL("INSERT INTO queue_entry VALUES (0, 'local', 7, NULL, 'album:x')")
        }
        helper.runMigrationsAndValidate(DB6, 6, true).use { db ->
            db.query("SELECT localTrackId, title, artists FROM queue_entry").use {
                it.moveToFirst()
                assertEquals(7L, it.getLong(0))
                assertEquals(true, it.isNull(1))
                assertEquals("", it.getString(2))
            }
            db.execSQL(
                """
                INSERT INTO queue_entry (position, kind, localTrackId, spotifyUri, origin, title, artists, album,
                    durationMs, imageUrl)
                VALUES (1, 'spotify', NULL, 'spotify:track:x', 'playlist:p', 'T', 'A', 'X', 1000, 'https://i.scdn.co/x')
                """.trimIndent()
            )
        }
    }

    @Test
    fun version6To7AddsTheLrclibCache() {
        helper.createDatabase(DB7, 6).use { db ->
            db.execSQL(
                "INSERT INTO queue_entry (position, kind, localTrackId, spotifyUri, origin) VALUES (0, 'local', 7, NULL, NULL)"
            )
        }
        helper.runMigrationsAndValidate(DB7, 7, true).use { db ->
            db.execSQL("INSERT INTO online_lyrics VALUES ('spotify:track:x', 1, 1, '[00:01.00]Hi', 'Hi', 0)")
            db.query("SELECT COUNT(*) FROM queue_entry").use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0))
            }
        }
    }

    @Test
    fun version7To8KeepsLrclibsAnswersAndAddsTheRomanization() {
        helper.createDatabase(DB8, 7).use { db ->
            db.execSQL("INSERT INTO online_lyrics VALUES ('spotify:track:x', 1, 1, '[00:01.00]夜', NULL, 0)")
        }
        helper.runMigrationsAndValidate(DB8, 8, true).use { db ->
            db.query("SELECT synced, romanized, romanizationChecked FROM online_lyrics").use {
                it.moveToFirst()
                assertEquals("[00:01.00]夜", it.getString(0))
                assertEquals(true, it.isNull(1) && it.isNull(2))
            }
        }
    }

    @Test
    fun version8To9AddsSpotifysAlbumsAndArtists() {
        helper.createDatabase(DB9, 8).use { db ->
            db.execSQL("INSERT INTO online_lyrics VALUES ('spotify:track:x', 1, 1, NULL, 'Hi', 0, NULL, NULL)")
        }
        helper.runMigrationsAndValidate(DB9, 9, true).use { db ->
            db.execSQL(
                "INSERT INTO spotify_album (id, name, artists, artistIds, year, albumType, trackCount, imageUrl, " +
                    "largeImageUrl, upc, savedPosition) VALUES ('a', 'A', 'X', 'x', 2024, 'album', 10, NULL, NULL, NULL, 0)"
            )
            db.query("SELECT inLibrary FROM spotify_album").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0))
            }
            db.execSQL(
                "INSERT INTO spotify_artist (id, name, imageUrl, genres, followedPosition) VALUES ('x', 'X', NULL, '', 0)"
            )
            db.execSQL("INSERT INTO spotify_artist_release VALUES ('x', 0, 'a')")
        }
    }

    @Test
    fun version9To10AddsArtistPictures() {
        helper.createDatabase(DB10, 9).use { db ->
            db.execSQL("INSERT INTO artist VALUES ('name:ive', 'IVE', 'ive')")
        }
        helper.runMigrationsAndValidate(DB10, 10, true).use { db ->
            db.execSQL("INSERT INTO artist_picture VALUES ('name:ive', 'https://x', 'deezer', 1)")
            db.query("SELECT a.name, p.url FROM artist a JOIN artist_picture p ON p.artistKey = a.key").use {
                it.moveToFirst()
                assertEquals("IVE", it.getString(0))
                assertEquals("https://x", it.getString(1))
            }
        }
    }

    @Test
    fun version10To11KeepsPicturesAndAddsTheChoice() {
        helper.createDatabase(DB11, 10).use { db ->
            db.execSQL("INSERT INTO artist_picture VALUES ('name:ive', 'https://x', 'deezer', 1)")
        }
        helper.runMigrationsAndValidate(DB11, 11, true).use { db ->
            db.query("SELECT url, pinned FROM artist_picture").use {
                it.moveToFirst()
                assertEquals("https://x", it.getString(0))
                assertEquals(0, it.getInt(1))
            }
        }
    }

    @Test
    fun version11To12AddsThePlayLog() {
        helper.createDatabase(DB12, 11).use { db ->
            db.execSQL("INSERT INTO artist VALUES ('name:ive', 'IVE', 'ive')")
        }
        helper.runMigrationsAndValidate(DB12, 12, true).use { db ->
            db.execSQL(
                "INSERT INTO play_log (played, msPlayed, durationMs, trackId, spotifyUri, title, artist, album, " +
                    "albumArtist, genre, imageUrl) VALUES (100, 30000, 180000, NULL, 'spotify:track:x', 'T', 'A', " +
                    "NULL, NULL, NULL, NULL)"
            )
            db.query("SELECT title, msPlayed FROM play_log").use {
                it.moveToFirst()
                assertEquals("T", it.getString(0))
                assertEquals(30000, it.getInt(1))
            }
        }
    }

    @Test
    fun version12To13AddsLocalPlaylists() {
        helper.createDatabase(DB13, 12).use { db ->
            db.execSQL("INSERT INTO artist VALUES ('name:ive', 'IVE', 'ive')")
        }
        helper.runMigrationsAndValidate(DB13, 13, true).use { db ->
            db.execSQL("INSERT INTO local_playlist (id, name, created, modified) VALUES (1, 'Mine', 1, 1)")
            db.execSQL(
                "INSERT INTO local_playlist_item (playlistId, position, trackId, spotifyUri, title, artists, album, " +
                    "durationMs, imageUrl, added) VALUES (1, 0, NULL, 'spotify:track:x', 'T', 'A', NULL, 1000, NULL, 1)"
            )
            db.query("SELECT p.name, i.title FROM local_playlist p JOIN local_playlist_item i ON i.playlistId = p.id")
                .use {
                    it.moveToFirst()
                    assertEquals("Mine", it.getString(0))
                    assertEquals("T", it.getString(1))
                }
        }
    }

    @Test
    fun version13To14KeepsChoicesPlaysAndPlaylistsForTheSync() {
        helper.createDatabase(DB14, 13).use { db ->
            db.execSQL("INSERT INTO match_decision VALUES ('spotify:track:x', NULL, 'spotify')")
            db.execSQL("INSERT INTO local_playlist (id, name, created, modified) VALUES (1, 'Mine', 1, 1)")
        }
        helper.runMigrationsAndValidate(DB14, 14, true).use { db ->
            db.query("SELECT at FROM match_decision").use {
                it.moveToFirst()
                assertEquals(0L, it.getLong(0))
            }
            db.query("SELECT syncId FROM local_playlist").use {
                it.moveToFirst()
                assertEquals("", it.getString(0))
            }
            db.execSQL("INSERT INTO forgotten_choice VALUES ('spotify:track:y', 5)")
            db.execSQL("INSERT INTO skipped_play VALUES ('desk:1')")
            db.execSQL("INSERT INTO local_playlist_deleted VALUES ('p', 5)")
        }
    }

    @Test
    fun version14To15KeepsPlaylistsWithoutACover() {
        helper.createDatabase(DB15, 14).use { db ->
            db.execSQL("INSERT INTO local_playlist (id, name, created, modified, syncId) VALUES (1, 'Mine', 1, 1, 'p')")
        }
        helper.runMigrationsAndValidate(DB15, 15, true).use { db ->
            db.query("SELECT name, cover FROM local_playlist").use {
                it.moveToFirst()
                assertEquals("Mine", it.getString(0))
                assertTrue(it.isNull(1))
            }
        }
    }

    @Test
    fun version15To16AddsTheOutboxAndKeepsPlaylists() {
        helper.createDatabase(DB16, 15).use { db ->
            db.execSQL(
                "INSERT INTO spotify_playlist (id, name, ownerName, owned, collaborative, snapshotId, " +
                    "readSnapshotId, total, imageUrl, itemsHidden, position) VALUES ('p', 'P', 'O', 1, 0, 's', 's', 0, NULL, 0, 0)"
            )
        }
        helper.runMigrationsAndValidate(DB16, 16, true).use { db ->
            db.query("SELECT name, ownerId FROM spotify_playlist").use {
                it.moveToFirst()
                assertEquals("P", it.getString(0))
                assertTrue(it.isNull(1))
            }
            db.execSQL("INSERT INTO spotify_outbox (playlistId, op, created) VALUES ('p', '{}', 1)")
        }
    }

    @Test
    fun version16To17AddsTheSpotifyVersions() {
        helper.createDatabase(DB17, 16).close()
        helper.runMigrationsAndValidate(DB17, 17, true).use { db ->
            db.execSQL(
                "INSERT INTO spotify_version (trackId, uri, sure, title, artists, album, durationMs, " +
                    "imageUrl, checked) VALUES (1, NULL, 0, NULL, '', NULL, 0, NULL, 5)"
            )
        }
    }

    @Test
    fun version17To18LinksNoPlaylistYet() {
        helper.createDatabase(DB18, 17).use { db ->
            db.execSQL("INSERT INTO local_playlist (id, name, created, modified, syncId) VALUES (1, 'Mine', 1, 1, 'p')")
        }
        helper.runMigrationsAndValidate(DB18, 18, true).use { db ->
            db.query("SELECT spotifyId, spotifySnapshot FROM local_playlist").use {
                it.moveToFirst()
                assertTrue(it.isNull(0) && it.isNull(1))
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

    private companion object {
        const val DB = "migration-test"
        const val DB3 = "migration-test-3"
        const val DB4 = "migration-test-4"
        const val DB5 = "migration-test-5"
        const val DB6 = "migration-test-6"
        const val DB7 = "migration-test-7"
        const val DB8 = "migration-test-8"
        const val DB9 = "migration-test-9"
        const val DB10 = "migration-test-10"
        const val DB11 = "migration-test-11"
        const val DB12 = "migration-test-12"
        const val DB13 = "migration-test-13"
        const val DB14 = "migration-test-14"
        const val DB15 = "migration-test-15"
        const val DB16 = "migration-test-16"
        const val DB17 = "migration-test-17"
        const val DB18 = "migration-test-18"
        const val DB20 = "migration-test-20"
        const val DB21 = "migration-test-21"
        const val DB23 = "migration-test-23"
        const val DB24 = "migration-test-24"
        const val DB25 = "migration-test-25"
    }
}
