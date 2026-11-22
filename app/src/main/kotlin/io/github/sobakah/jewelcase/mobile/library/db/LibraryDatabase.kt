package io.github.sobakah.jewelcase.mobile.library.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * The library database (DESIGN.md §4.3). Every schema change is a new version with a new
 * migration; a migration is never edited once a build has run it (CLAUDE.md).
 */
@Database(
    entities = [TrackEntity::class, AlbumEntity::class, AlbumTrackEntity::class, AlbumArtistEntity::class],
    version = 1,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao

    companion object {
        fun open(context: Context): LibraryDatabase =
            Room.databaseBuilder(context, LibraryDatabase::class.java, "library.db").build()
    }
}
