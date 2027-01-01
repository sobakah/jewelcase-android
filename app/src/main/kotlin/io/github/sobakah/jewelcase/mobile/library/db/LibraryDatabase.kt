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
        RecentlyPlayedEntity::class,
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
    version = 28,
    exportSchema = true,
    autoMigrations = [
        // From 18, the first release's (0.1.0): only the owner's debug builds had older ones.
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
        AutoMigration(from = 24, to = 25, spec = LibraryDatabase.ForgetNamesakes::class),
        // 26: the queue's unshuffled order and its Next Up songs (new columns only).
        AutoMigration(from = 25, to = 26),
        // 27: the songs played lately, above the queue (a new table only).
        AutoMigration(from = 26, to = 27),
        // 28: a file's artists one by one (new columns), for which every file is read again.
        AutoMigration(from = 27, to = 28, spec = LibraryDatabase.ReadFilesAgain::class)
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

    /**
     * 27 → 28: of several artists, composers or release types only the first was read, and the
     * database can't tell which files have more.
     */
    class ReadFilesAgain : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE track SET readAgain = 1")
        }
    }

    companion object {
        fun open(context: Context): LibraryDatabase =
            Room.databaseBuilder(context, LibraryDatabase::class.java, "library.db").build()
    }
}
