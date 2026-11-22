package io.github.sobakah.jewelcase.mobile.library.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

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
        MbIsrcEntity::class
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [
        // 2: the play queue (new tables only).
        AutoMigration(from = 1, to = 2),
        // 3: album artists by Jewelcase's model (new tables only).
        AutoMigration(from = 2, to = 3),
        // 4: Spotify playlists, matches, decisions, MusicBrainz ISRCs (new tables only).
        AutoMigration(from = 3, to = 4)
    ]
)
@TypeConverters(Converters::class)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao

    abstract fun spotifyDao(): SpotifyDao

    companion object {
        fun open(context: Context): LibraryDatabase =
            Room.databaseBuilder(context, LibraryDatabase::class.java, "library.db").build()
    }
}
