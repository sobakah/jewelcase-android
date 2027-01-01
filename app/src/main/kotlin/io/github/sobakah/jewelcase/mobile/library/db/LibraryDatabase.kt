package io.github.sobakah.jewelcase.mobile.library.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.sobakah.jewelcase.mobile.core.splitStreamedArtists
import java.util.Locale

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
    version = 31,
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
        AutoMigration(from = 27, to = 28, spec = LibraryDatabase.ReadFilesAgain::class),
        // 29: a play's artists one by one (a new column); the plays so far get theirs once.
        AutoMigration(from = 28, to = 29, spec = LibraryDatabase.SplitArtists::class),
        // 30: no new columns; Spotify's artists of whom only the name was left go.
        AutoMigration(from = 29, to = 30, spec = LibraryDatabase.ForgetBareNames::class),
        // 31: no new columns; names with a comma that 29 split, though plays tell them.
        AutoMigration(from = 30, to = 31, spec = LibraryDatabase.KeepSoloNames::class)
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

    /**
     * 28 → 29: Spotify songs' plays had their artists only joined with commas. Those Spotify's
     * lists are still kept for get them; the others are split once, with the names known now
     * ("Tyler, The Creator" stays one), as those names needn't stay. A list met later corrects
     * them ([StatsDao.takeSpotifysLists]).
     */
    class SplitArtists : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            fun strings(sql: String) =
                db.query(sql).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            for (kept in listOf(SPOTIFYS, MAYBE_JOINED)) {
                db.execSQL(
                    "UPDATE play_log SET artists = s.artists FROM ($kept) s WHERE play_log.artists = '' " +
                        "AND play_log.spotifyUri = s.uri AND play_log.artist = replace(s.artists, char(31), ', ')"
                )
            }
            val known = strings(
                "SELECT name FROM artist UNION SELECT name FROM spotify_artist UNION " +
                    "SELECT albumArtist FROM play_log WHERE spotifyUri IS NOT NULL " +
                    "AND substr(artist, 1, length(albumArtist) + 2) = albumArtist || ', '"
            ).map { it.lowercase(Locale.ROOT) }
            val credits = strings(
                "SELECT DISTINCT artist FROM play_log WHERE spotifyUri IS NOT NULL AND artists = '' AND artist <> ''"
            )
            credits.zip(splitStreamedArtists(credits, known)).forEach { (credit, artists) ->
                db.execSQL(
                    "UPDATE play_log SET artists = ? WHERE spotifyUri IS NOT NULL AND artists = '' AND artist = ?",
                    arrayOf(Converters().fromList(artists), credit)
                )
            }
        }

        private companion object {
            const val SPOTIFYS =
                "SELECT uri, artists FROM playlist_item WHERE artists <> '' " +
                    "UNION SELECT uri, artists FROM spotify_version WHERE artists <> '' " +
                    "UNION SELECT uri, artists FROM deezer_spotify_match WHERE artists <> ''"

            /** Lists that may be Jewelcase's from a sync file, which up to 1.5.1 wrote several artists as one. */
            const val MAYBE_JOINED =
                "SELECT spotifyUri AS uri, artists FROM local_playlist_item WHERE instr(artists, char(31)) > 0 " +
                    "UNION SELECT spotifyUri, artists FROM recently_played WHERE instr(artists, char(31)) > 0 " +
                    "UNION SELECT spotifyUri, artists FROM queue_entry WHERE instr(artists, char(31)) > 0"
        }
    }

    /**
     * 29 → 30: 1.5.1 kept the names of Spotify's artists when their pictures and genres were
     * cleared. They'd pass for artists without a picture; asked for again when opened.
     */
    class ForgetBareNames : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) = db.execSQL(
            "DELETE FROM spotify_artist WHERE followedPosition IS NULL AND imageUrl IS NULL AND genres = '' " +
                "AND id NOT IN (SELECT artistId FROM spotify_artist_release)"
        )
    }

    /**
     * 30 → 31: 29 took "Tyler, The Creator" for two where only songs without a guest played. This
     * phone logged a song's first artist as the album's, so the same text in both is one name.
     */
    class KeepSoloNames : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            fun strings(sql: String) =
                db.query(sql).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            val solo = strings(
                "SELECT DISTINCT artist FROM play_log WHERE spotifyUri IS NOT NULL AND remoteId IS NULL " +
                    "AND artist = albumArtist AND instr(artist, ', ') > 0"
            )
            if (solo.isEmpty()) return
            val credits = strings("SELECT DISTINCT artist FROM play_log WHERE spotifyUri IS NOT NULL AND artist <> ''")
                .filter { credit -> solo.any { ", $credit, ".contains(", $it, ") } }
            val known = (solo + strings("SELECT name FROM artist UNION SELECT name FROM spotify_artist"))
                .map { it.lowercase(Locale.ROOT) }
            credits.zip(splitStreamedArtists(credits, known)).forEach { (credit, artists) ->
                db.execSQL(
                    "UPDATE play_log SET artists = ? WHERE spotifyUri IS NOT NULL AND artist = ?",
                    arrayOf(Converters().fromList(artists), credit)
                )
            }
        }
    }

    companion object {
        fun open(context: Context): LibraryDatabase =
            Room.databaseBuilder(context, LibraryDatabase::class.java, "library.db").build()
    }
}
