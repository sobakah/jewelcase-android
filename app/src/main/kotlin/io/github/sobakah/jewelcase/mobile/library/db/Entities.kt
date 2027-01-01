package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/** One audio file below the music folder, with its tags (DESIGN.md §4.3). */
@Entity(tableName = "track", indices = [Index(value = ["relativePath"], unique = true)])
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** "Artist/Album/01 Song.flac": the file's identity across scans. */
    val relativePath: String,
    val documentUri: String,
    val lastModified: Long,
    val size: Long,
    /** When the file was first seen (Unix seconds). */
    val added: Long,
    /** "e:<document>" (embedded picture) or "f:<document>" (cover.jpg in the album folder). */
    val coverKey: String?,
    val title: String?,
    val artist: String?,
    /** Several ARTIST values, one by one; empty: [artist] is all there is (version 28). */
    @ColumnInfo(defaultValue = "") val artists: List<String> = emptyList(),
    val album: String?,
    val albumArtist: String?,
    val albumArtists: List<String>,
    val albumArtistSort: String?,
    val disc: Int?,
    val number: Int?,
    val year: Int?,
    val genres: List<String>,
    val mbAlbumId: String?,
    val mbReleaseGroupId: String?,
    val mbAlbumArtistIds: List<String>,
    val releaseComment: String?,
    val releaseType: String?,
    val compilation: Boolean,
    /** The first of [isrcs]: shown, and what Spotify is asked for. */
    val isrc: String?,
    /** Every ISRC of the file (a recording often has several); any of them matches. */
    @ColumnInfo(defaultValue = "") val isrcs: List<String> = emptyList(),
    val barcode: String?,
    val gainTrackDb: Double?,
    val gainAlbumDb: Double?,
    val peakTrack: Double?,
    val peakAlbum: Double?,
    val hasLyrics: Boolean,
    val lyricsSynced: Boolean,
    val hasCover: Boolean,
    val durationMs: Long,
    val format: String,
    val bitrate: Int?,
    val sampleRate: Int?,
    val bitDepth: Int?,
    val channels: Int?,
    /** To be read at the next scan although the file is the same: an update reads more of it (version 28). */
    @ColumnInfo(defaultValue = "0") val readAgain: Boolean = false
)

/** An album, derived from its tracks by Jewelcase's rules (Rust `group_albums`). */
@Entity(tableName = "album", indices = [Index("groupKey")])
data class AlbumEntity(
    @PrimaryKey val key: String,
    /** Editions of one album share it; the grid shows the album whose key it is. */
    val groupKey: String,
    val title: String,
    val sortTitle: String,
    val edition: String?,
    val artistCredit: String,
    val artistSort: String,
    val year: Int?,
    /** "album", "ep" or "single". */
    val releaseType: String,
    val soundtrack: Boolean,
    val compilation: Boolean,
    val mbAlbumId: String?,
    val durationMs: Long,
    val trackCount: Int,
    val coverKey: String?,
    val added: Long
)

/** The album's tracks in play order. */
@Entity(
    tableName = "album_track",
    primaryKeys = ["albumKey", "position"],
    indices = [Index("trackId")]
)
data class AlbumTrackEntity(val albumKey: String, val position: Int, val trackId: Long, val disc: Int)

/** One entry per album artist: what the Artists list is made of (CONCEPT.md §3.3). */
@Entity(
    tableName = "album_artist",
    primaryKeys = ["albumKey", "position"],
    indices = [Index("name")]
)
data class AlbumArtistEntity(
    val albumKey: String,
    val position: Int,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String
)

/**
 * One entry of the play queue, kept so it comes back at start (DESIGN.md §4.3). `kind` is
 * "local" (a library track) or "spotify" (a stream).
 */
@Entity(tableName = "queue_entry")
data class QueueEntryEntity(
    @PrimaryKey val position: Int,
    val kind: String,
    val localTrackId: Long?,
    val spotifyUri: String?,
    /** Where it was started from: "album:<key>", "playlist:<id>", … (for automatic ReplayGain). */
    val origin: String?,
    // A Spotify song's details, so the restored queue can show it without asking Spotify (version 6).
    val title: String? = null,
    @ColumnInfo(defaultValue = "") val artists: List<String> = emptyList(),
    val album: String? = null,
    val durationMs: Long? = null,
    val imageUrl: String? = null,
    /** Added with Play Next or Add to Queue (version 26). */
    @ColumnInfo(defaultValue = "0") val nextUp: Boolean = false,
    /** Where it goes when shuffle is turned off; null: not shuffled (version 26). */
    val place: Int? = null
)

/**
 * A song played lately, for *Recently Played* above the queue (Jewelcase's `play_history`): only
 * the newest are kept. Apart from the statistics' log, which can be off and is never trimmed.
 * A library song is only its ID; a Spotify song has its details, as in the queue (version 27).
 */
@Entity(tableName = "recently_played")
data class RecentlyPlayedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val localTrackId: Long?,
    val spotifyUri: String? = null,
    val title: String? = null,
    val artists: List<String> = emptyList(),
    val album: String? = null,
    val durationMs: Long? = null,
    val imageUrl: String? = null
)

/** A song played lately with its file's row; a library song without one is gone. */
data class RecentlyPlayedRow(
    @Embedded val played: RecentlyPlayedEntity,
    @Relation(parentColumn = "localTrackId", entityColumn = "id") val track: TrackEntity?
)

/** Where the queue was: one row. */
@Entity(tableName = "queue_state")
data class QueueStateEntity(
    @PrimaryKey val id: Int = 0,
    val currentIndex: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    /** Media3's repeat mode: 0 off, 1 one, 2 all. */
    val repeatMode: Int
)

/** An album artist by Jewelcase's model (Rust `build_library`, CONCEPT.md §3.3). */
@Entity(tableName = "artist")
data class ArtistEntity(
    /** `name:<lowercase name>`, plus `#<mbid>` for homonyms. */
    @PrimaryKey val key: String,
    /** The most frequent spelling. */
    val name: String,
    val sortName: String
)

/** An artist's album: "credit" (an album artist) or "collaboration" (part of a joint credit). */
@Entity(tableName = "artist_album", primaryKeys = ["artistKey", "albumKey"], indices = [Index("albumKey")])
data class ArtistAlbumEntity(val artistKey: String, val albumKey: String, val role: String, val position: Int)

/**
 * An artist's picture looked up online (Deezer), or chosen, by the library's artist key; kept
 * across scans. [url] null: none found (asked again after a week; a found one after 30 days).
 */
@Entity(tableName = "artist_picture")
data class ArtistPictureEntity(
    @PrimaryKey val artistKey: String,
    val url: String?,
    /** "deezer", "spotify" or "own" (a photo chosen on the phone), for the credit on the artist page. */
    val source: String?,
    val checkedAt: Long,
    /** Chosen by hand: shown before any other, never looked up again (version 11). */
    @ColumnInfo(defaultValue = "0") val pinned: Boolean = false
)

/** An artist's song on another artist's album ("Appears on"). */
@Entity(tableName = "artist_track", primaryKeys = ["artistKey", "trackId"])
data class ArtistTrackEntity(val artistKey: String, val trackId: Long)

/**
 * A play for the listening statistics (Jewelcase's `play_log`, CONCEPT.md §6.3): never trimmed;
 * what played is copied in, so the statistics outlive rescans and removed songs.
 */
@Entity(tableName = "play_log", indices = [Index("played"), Index(value = ["remoteId"], unique = true)])
data class PlayLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Unix seconds, when the song was left. */
    val played: Long,
    val msPlayed: Long,
    /** The song's length (a Spotify song played again from the statistics needs it). */
    val durationMs: Long,
    /** A library song's, else null. */
    val trackId: Long?,
    /** A Spotify song's, else null. */
    val spotifyUri: String?,
    val title: String,
    val artist: String?,
    val album: String?,
    /** A Spotify song's first artist. */
    val albumArtist: String?,
    val genre: String?,
    /** A Spotify song's album image (the statistics' covers). */
    val imageUrl: String?,
    /** A play read from another device's sync file ("<device>:<row>"); null: this phone's (version 14). */
    val remoteId: String? = null,
    /**
     * The artists one by one: every Spotify song's, and a file's that lists several; empty:
     * [artist] is all there is (version 29).
     */
    @ColumnInfo(defaultValue = "") val artists: List<String> = emptyList()
)

/** Plays from other devices deleted with *Delete Statistics*: not read again (version 14). */
@Entity(tableName = "skipped_play")
data class SkippedPlayEntity(@PrimaryKey val remoteId: String)

/** A playlist kept on the phone (the owner: local ones first; Jewelcase's local playlists). */
@Entity(tableName = "local_playlist")
data class LocalPlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val created: Long,
    /** When it last changed (ms): the Playlists tab lists the latest first. */
    val modified: Long,
    /** The same playlist on every device (a UUID; the desktop sync, version 14); empty: not given yet. */
    @ColumnInfo(defaultValue = "") val syncId: String = "",
    /** A picture chosen for it, a file in the app's `playlist-covers` (version 15); null: the mosaic. */
    val cover: String? = null,
    /**
     * The Spotify playlist it is linked with (*Create on Spotify…*, DESIGN.md §5.5; version 18):
     * its songs with a Spotify URI are that playlist's, in order; the others are only here.
     */
    val spotifyId: String? = null,
    /** The Spotify playlist's snapshot this one last followed (a newer one is taken in). */
    val spotifySnapshot: String? = null
)

/** A local playlist deleted, when: the desktop sync deletes it there too (version 14). */
@Entity(tableName = "local_playlist_deleted")
data class LocalPlaylistDeletedEntity(@PrimaryKey val syncId: String, val at: Long)

/**
 * A local playlist's song, in order: a library file ([trackId]) or a Spotify song ([spotifyUri]),
 * with what it is copied in (shown when a file is gone; a Spotify song needs it to play).
 */
@Entity(
    tableName = "local_playlist_item",
    indices = [Index("playlistId")],
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = LocalPlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = androidx.room.ForeignKey.CASCADE
        )
    ]
)
data class LocalPlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val position: Int,
    val trackId: Long?,
    val spotifyUri: String?,
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val imageUrl: String?,
    val added: Long,
    /** A library song's path below the music folder and ISRC: the desktop finds its file by them (version 14). */
    val path: String? = null,
    val isrc: String? = null
)

/**
 * An artist's text and links found online (`ArtistAboutLookup`, version 19), by key: a library
 * artist's (`library:<artist key>`) or a Spotify artist's (`spotify:<id>`). Nothing found: the
 * IDs are null (asked again after a week; a found one after 30 days, or in another language).
 */
@Entity(tableName = "artist_about")
data class ArtistAboutEntity(
    @PrimaryKey val key: String,
    val mbid: String?,
    val wikidataId: String?,
    val spotifyId: String?,
    val website: String?,
    val wikipediaUrl: String?,
    /** Wikipedia's summary, in [language] or English. */
    val bio: String?,
    val language: String,
    val checkedAt: Long
)

/**
 * How a song's Chinese lyrics read, as the user chose over the lyrics (version 22): [language]
 * "zh" (Mandarin) or "yue" (Cantonese); [song] a Spotify URI, or `file:` and the path in the
 * music folder. A choice, not something kept: *Clear Older Data* leaves it.
 */
@Entity(tableName = "song_language")
data class SongLanguageEntity(@PrimaryKey val song: String, val language: String, val chosenAt: Long)

/**
 * Lyrics romanized on the phone (`autoRomanized`), by a hash of their lines and the romanizer's
 * version, so the same lyrics aren't romanized again (version 20). [lines]: JSON, a romanized
 * line or null for each line; null: nothing to romanize.
 */
@Entity(tableName = "auto_romanized")
data class AutoRomanizedEntity(@PrimaryKey val key: String, val lines: String?, val checkedAt: Long)

/**
 * The Deezer artist an artist page's Popular section reads (version 23; Jewelcase's
 * `deezer_artist`): [key] is a Spotify artist's ID, else "name:" and the name in lower case.
 * [deezerId] null: none clearly theirs (looked for again after a week).
 */
@Entity(tableName = "deezer_artist")
data class DeezerArtistEntity(@PrimaryKey val key: String, val deezerId: Long?, val checkedAt: Long)

/**
 * A Deezer artist's most popular songs (version 23; Jewelcase's `deezer_popular`): [songs] is
 * JSON (`DeezerTop`), read at [readAt]; read again after a day, kept on while Deezer can't be asked.
 */
@Entity(tableName = "deezer_popular")
data class DeezerPopularEntity(@PrimaryKey val deezerArtistId: Long, val songs: String, val readAt: Long)

/**
 * A Deezer song found on Spotify, to stream (version 23; Jewelcase's `deezer_spotify_match`):
 * Spotify's data, so it goes after *Keep Spotify's Data* ([keptAt]). A miss isn't kept.
 */
@Entity(tableName = "deezer_spotify_match")
data class DeezerSpotifyMatchEntity(
    @PrimaryKey val deezerSongId: Long,
    val uri: String,
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val imageUrl: String?,
    val keptAt: Long
)
