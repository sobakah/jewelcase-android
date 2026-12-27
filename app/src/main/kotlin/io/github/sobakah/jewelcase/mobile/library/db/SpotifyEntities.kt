package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One of the account's Spotify playlists, or Liked Songs (id [LIKED_SONGS]), as
 * `GET /me/playlists` lists it (DESIGN.md §4.3, §5.3).
 */
@Entity(tableName = "spotify_playlist")
data class SpotifyPlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val ownerName: String?,
    /** The account's own (or collaborative): Spotify shares its songs with apps. */
    val owned: Boolean,
    val collaborative: Boolean,
    /** As listed. For Liked Songs: the total, the newest song's time and URI. */
    val snapshotId: String,
    /** The snapshot whose songs are stored (or that answered 403); `null`: never read. */
    val readSnapshotId: String?,
    /** Songs on Spotify, as listed. */
    val total: Int,
    val imageUrl: String?,
    /** Spotify answered 403 for its songs (others' playlists in Development Mode). */
    val itemsHidden: Boolean,
    /** Spotify's order; Liked Songs comes first (−1). */
    val position: Int,
    /** The owner's Spotify id (version 16): only the owner renames it; null: not known yet. */
    val ownerId: String? = null
) {
    companion object {
        const val LIKED_SONGS = "liked"
    }
}

/**
 * A change to a Spotify playlist waiting to be sent (DESIGN.md §5.5; Jewelcase's
 * `spotify_outbox`): [op] is its JSON (`SpotifyEdits.Op`), sent in [id] order.
 */
@Entity(tableName = "spotify_outbox", indices = [Index("playlistId")])
data class SpotifyOutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: String,
    val op: String,
    val created: Long
)

/** A song in a playlist: what Spotify says about it, for showing and matching. */
@Entity(
    tableName = "playlist_item",
    primaryKeys = ["playlistId", "position"],
    indices = [Index("uri")]
)
data class PlaylistItemEntity(
    val playlistId: String,
    /** Spotify's position (episodes and other non-songs are left out, so gaps may occur). */
    val position: Int,
    /** `spotify:track:…`, or `spotify:local:…` for a local file in the Spotify app. */
    val uri: String,
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val isrc: String?,
    /** The album image closest to 300 px. */
    val imageUrl: String?,
    /** When it was added (Unix seconds). */
    val addedAt: Long?,
    /** A local file in the user's Spotify app: it can't be streamed. */
    val isLocal: Boolean,
    /** `false` when Spotify can't play it in the account's country. */
    val isPlayable: Boolean
)

/** The best library copy of a Spotify song (Rust `LibraryIndex`), redone after every change. */
@Entity(tableName = "spotify_match")
data class SpotifyMatchEntity(@PrimaryKey val uri: String, val trackId: Long, val sure: Boolean)

/**
 * The user's answer for a Spotify song (DESIGN.md §5.4), kept across re-reads: [LIBRARY] with
 * the file to play (a *Likely* match confirmed, or *Use Library File…*), or [SPOTIFY]
 * (*Keep Streaming*, *Always Stream From Spotify*).
 */
@Entity(tableName = "match_decision")
data class MatchDecisionEntity(
    @PrimaryKey val uri: String,
    val trackId: Long?,
    val decision: String,
    /** When it was made (Unix ms; the desktop sync's latest wins, docs/SYNC.md; version 14). */
    @ColumnInfo(defaultValue = "0") val at: Long = 0
) {
    companion object {
        const val LIBRARY = "library"
        const val SPOTIFY = "spotify"
    }
}

/** A MusicBrainz release looked up for its ISRCs (DESIGN.md §5.4): asked again after half a year. */
@Entity(tableName = "mb_release")
data class MbReleaseEntity(
    @PrimaryKey val releaseId: String,
    /** Unix milliseconds. */
    val fetchedAt: Long,
    /** `false`: MusicBrainz doesn't know the release. */
    val ok: Boolean
)

/**
 * A song's ISRC by MusicBrainz, joined to `track` by release ID, disc and number; one row per
 * ISRC, as a recording often has several. Never written to files.
 */
@Entity(tableName = "mb_isrc", primaryKeys = ["releaseId", "disc", "number", "isrc"])
data class MbIsrcEntity(val releaseId: String, val disc: Int, val number: Int, val isrc: String)

/**
 * What LRCLIB answered for a Spotify song (DESIGN.md §8), kept so it's asked once: the lyrics,
 * or that it had none ([found] false, asked again after 30 days).
 */
@Entity(tableName = "online_lyrics")
data class OnlineLyricsEntity(
    @PrimaryKey val uri: String,
    /** When LRCLIB was asked (Unix ms). */
    val checked: Long,
    val found: Boolean,
    val synced: String?,
    val plain: String?,
    val instrumental: Boolean,
    /** Another LRCLIB version's text that romanizes these lyrics (version 8). */
    val romanized: String? = null,
    /** When LRCLIB's other versions were looked through for a romanization (Unix ms). */
    val romanizationChecked: Long? = null
)

/**
 * A Spotify album (CONCEPT.md §9.8): saved ([savedPosition], Spotify's order, newest first), or
 * a release on an artist's page. [inLibrary]: the library has the same release (Rust
 * `library_albums_for`), so the shelf leaves it out.
 */
@Entity(tableName = "spotify_album")
data class SpotifyAlbumEntity(
    @PrimaryKey val id: String,
    val name: String,
    val artists: List<String>,
    val artistIds: List<String>,
    val year: Int?,
    /** "album", "single" or "compilation". */
    val albumType: String,
    val trackCount: Int,
    val imageUrl: String?,
    val largeImageUrl: String?,
    val upc: String?,
    val savedPosition: Int?,
    @ColumnInfo(defaultValue = "0") val inLibrary: Boolean = false
)

/**
 * A Spotify artist: followed ([followedPosition]), or opened from a Spotify album. Their
 * releases are read a page at a time and kept a week ([releasesReadAt], Unix ms; [releasesTotal]
 * is Spotify's count while only some are kept). Clearing what's kept leaves the name and takes the
 * picture and genres ([KeptDao.clearSpotify]).
 */
@Entity(tableName = "spotify_artist")
data class SpotifyArtistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val imageUrl: String?,
    val genres: List<String>,
    val followedPosition: Int?,
    val releasesReadAt: Long? = null,
    val releasesTotal: Int? = null
)

/** An artist's releases in Spotify's order (albums first), as far as read. */
@Entity(tableName = "spotify_artist_release", primaryKeys = ["artistId", "position"])
data class SpotifyArtistReleaseEntity(val artistId: String, val position: Int, val albumId: String)

/** A choice forgotten (back to the match's own answer), when: the desktop sync passes it on (version 14). */
@Entity(tableName = "forgotten_choice")
data class ForgottenChoiceEntity(@PrimaryKey val uri: String, val at: Long)

/**
 * A library song's Spotify version, as found for adding it to a Spotify playlist (DESIGN.md
 * §5.5; Jewelcase's `spotify_track`): [uri] null when none was found (asked again after 30 days);
 * [sure] false for a likely one, which the user confirms. With the song's details for the playlist.
 */
@Entity(tableName = "spotify_version")
data class SpotifyVersionEntity(
    @PrimaryKey val trackId: Long,
    val uri: String?,
    val sure: Boolean,
    val title: String?,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val imageUrl: String?,
    /** When it was looked for (Unix ms). */
    val checked: Long
)

/**
 * A Spotify album's songs as read (`GET /albums/{id}`; JSON of the album's songs, written by
 * `AlbumSongsJson`), kept 90 days so an album page opened again asks nothing (version 20).
 */
@Entity(tableName = "spotify_album_songs")
data class SpotifyAlbumSongsEntity(
    @PrimaryKey val albumId: String,
    val songs: String,
    /** Unix ms. */
    val readAt: Long
)

/**
 * A Spotify song's album and artists (`GET /tracks/{id}`, for *Go to Album* and *Go to Artist*),
 * kept until cleared: they don't change (version 20). [artists]: JSON `[[id, name], …]`.
 */
@Entity(tableName = "spotify_track_links")
data class SpotifyTrackLinksEntity(
    @PrimaryKey val trackId: String,
    val albumId: String?,
    val artists: String,
    /** Unix ms, for *Clear Older Data* (version 21; 0 for those kept before). */
    @ColumnInfo(defaultValue = "0") val keptAt: Long = 0
)

/**
 * A Spotify song's image and length, asked for because its plays (another device's) have none;
 * apart from the play log, so it goes when Spotify's data does. [imageUrl] null: Spotify has
 * none, or no longer the song (version 24).
 */
@Entity(tableName = "play_song_found")
data class PlaySongFoundEntity(
    @PrimaryKey val uri: String,
    val imageUrl: String?,
    val durationMs: Long,
    /** Unix ms. */
    val keptAt: Long
)

/**
 * The picture of an artist met only in plays, by name: Spotify's first artist of that name. Not
 * one of the known artists ([SpotifyArtistEntity]), as it may be a namesake. [imageUrl] null:
 * none found (version 24).
 */
@Entity(tableName = "play_artist_found")
data class PlayArtistFoundEntity(
    @PrimaryKey @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val imageUrl: String?,
    /** Unix ms. */
    val keptAt: Long
)
