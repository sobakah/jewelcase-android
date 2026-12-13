package io.github.sobakah.jewelcase.mobile.library.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The library database (DESIGN.md §4.3). Every schema change is a new version with a new
 * migration; a migration is never edited once a build has run it (CLAUDE.md).
 */
@Database(
    entities = [
        TrackEntity::class,
        AlbumEntity::class,
        AlbumTrackEntity::class,
        AlbumArtistEntity::class,
        QueueEntryEntity::class,
        QueueStateEntity::class,
        ArtistEntity::class,
        ArtistAlbumEntity::class,
        ArtistTrackEntity::class,
        SpotifyPlaylistEntity::class,
        PlaylistItemEntity::class,
        SpotifyMatchEntity::class,
        MatchDecisionEntity::class,
        MbReleaseEntity::class,
        MbIsrcEntity::class,
        OnlineLyricsEntity::class,
        SpotifyAlbumEntity::class,
        SpotifyArtistEntity::class,
        SpotifyArtistReleaseEntity::class,
        ArtistPictureEntity::class,
        PlayLogEntity::class,
        LocalPlaylistEntity::class,
        LocalPlaylistItemEntity::class,
        ForgottenChoiceEntity::class,
        SkippedPlayEntity::class,
        LocalPlaylistDeletedEntity::class,
        SpotifyOutboxEntity::class,
        SpotifyVersionEntity::class,
        ArtistAboutEntity::class,
        SpotifyAlbumSongsEntity::class,
        SpotifyTrackLinksEntity::class,
        AutoRomanizedEntity::class,
        SongLanguageEntity::class,
        DeezerArtistEntity::class,
        DeezerPopularEntity::class,
        DeezerSpotifyMatchEntity::class,
        PlaySongFoundEntity::class,
        PlayArtistFoundEntity::class
    ],
    version = 25,
    exportSchema = true,
    autoMigrations = [
        // 2: the play queue (new tables only).
        AutoMigration(from = 1, to = 2),
        // 3: album artists by Jewelcase's model (new tables only).
        AutoMigration(from = 2, to = 3),
        // 4: Spotify playlists, matches, decisions, MusicBrainz ISRCs (new tables only).
        AutoMigration(from = 3, to = 4),
        // 5: every ISRC of a song (track.isrcs, mb_isrc by ISRC too).
        AutoMigration(from = 4, to = 5, spec = LibraryDatabase.AllIsrcs::class),
        // 6: Spotify songs in the saved queue, with their details (new columns only).
        AutoMigration(from = 5, to = 6),
        // 7: LRCLIB's answers for Spotify songs (a new table only).
        AutoMigration(from = 6, to = 7),
        // 8: a romanization from LRCLIB's other versions (new columns only).
        AutoMigration(from = 7, to = 8),
        // 9: Spotify's saved albums, followed artists and their releases (new tables only).
        AutoMigration(from = 8, to = 9),
        // 10: artists' pictures found online (a new table only).
        AutoMigration(from = 9, to = 10),
        // 11: an artist's picture chosen by hand (a new column only).
        AutoMigration(from = 10, to = 11),
        // 12: the play log for the listening statistics (a new table only).
        AutoMigration(from = 11, to = 12),
        // 13: playlists kept on the phone (new tables only).
        AutoMigration(from = 12, to = 13),
        // 14: what the desktop sync needs (choices' times, others' plays, playlists' UUIDs; new
        // columns and tables only).
        AutoMigration(from = 13, to = 14),
        // 15: a local playlist's own cover (a new column only).
        AutoMigration(from = 14, to = 15),
        // 16: changes to Spotify playlists waiting to be sent, and the owner's id (a new table
        // and column only).
        AutoMigration(from = 15, to = 16),
        // 17: library songs' Spotify versions, for adding them to Spotify playlists (a new table).
        AutoMigration(from = 16, to = 17),
        // 18: a local playlist linked with a Spotify playlist (new columns only).
        AutoMigration(from = 17, to = 18),
        // 19: an artist's text and links found online (a new table only).
        AutoMigration(from = 18, to = 19),
        // 20: Spotify albums' songs, songs' links and automatic romanizations kept (new tables
        // only).
        AutoMigration(from = 19, to = 20),
        // 21: when a song's links were kept, for Settings → Clear Older Data (a new column only).
        AutoMigration(from = 20, to = 21),
        // 22: how a song's Chinese lyrics read, chosen by the user (a new table only).
        AutoMigration(from = 21, to = 22),
        // 23: artist pages' popular songs from Deezer, and those found on Spotify (new tables only).
        AutoMigration(from = 22, to = 23),
        // 24: what Spotify told about songs and artists met only in plays (new tables only).
        AutoMigration(from = 23, to = 24),
        // 25: the Spotify artists 1.3.0 kept from a search by name for the statistics, which
        // may be namesakes (no change to the tables).
        AutoMigration(from = 24, to = 25, spec = LibraryDatabase.ForgetNamesakes::class)
    ]
)
@TypeConverters(Converters::class)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao

    abstract fun spotifyDao(): SpotifyDao

    abstract fun shelfDao(): ShelfDao

    abstract fun statsDao(): StatsDao

    abstract fun localPlaylistDao(): LocalPlaylistDao

    abstract fun keptDao(): KeptDao

    abstract fun popularDao(): PopularDao

    /**
     * 4 → 5 (Jewelcase's migration 034): files with an ISRC are read again, so their other ISRCs
     * get filled in; MusicBrainz is asked again (one request per release), as only the first
     * ISRC of a recording was kept.
     */
    class AllIsrcs : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE track SET lastModified = -1 WHERE isrc IS NOT NULL")
            db.execSQL("DELETE FROM mb_isrc")
            db.execSQL("DELETE FROM mb_release")
        }
    }

    /**
     * 24 → 25: 1.3.0 kept Spotify's first artist of a name met in plays, who may be a namesake,
     * and *Go to Artist*, the statistics' picture and *Follow* took them for the song's artist.
     * Those can't be told from artists opened before, so every artist neither followed nor with
     * releases kept goes: opened again, they're asked about again (one request).
     */
    class ForgetNamesakes : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "DELETE FROM spotify_artist WHERE followedPosition IS NULL " +
                    "AND id NOT IN (SELECT artistId FROM spotify_artist_release)"
            )
        }
    }

    companion object {
        fun open(context: Context): LibraryDatabase =
            Room.databaseBuilder(context, LibraryDatabase::class.java, "library.db").build()
    }
}
