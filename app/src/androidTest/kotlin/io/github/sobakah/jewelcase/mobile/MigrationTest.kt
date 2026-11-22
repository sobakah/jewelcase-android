package io.github.sobakah.jewelcase.mobile

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import org.junit.Assert.assertEquals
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

    private companion object {
        const val DB = "migration-test"
        const val DB3 = "migration-test-3"
    }
}
