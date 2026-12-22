package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.sobakah.jewelcase.mobile.lyrics.OnlineLyricsStore
import io.github.sobakah.jewelcase.mobile.matching.IsrcStore
import io.github.sobakah.jewelcase.mobile.matching.MatchStore
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import kotlinx.coroutines.flow.Flow

/** A playlist on the Playlists tab: how many of its songs play from the library. */
data class PlaylistRow(
    @Embedded val playlist: SpotifyPlaylistEntity,
    /** Songs stored (what Spotify shared). */
    val songCount: Int,
    val librarySongs: Int,
    /** *Likely* matches not answered yet. */
    val likelySongs: Int
)

/**
 * A playlist song with what decides where it plays from ([io.github.sobakah.jewelcase.mobile.matching.Source]):
 * the user's decision, the match, and the library song they point to (`track*`, `null` when none).
 */
data class PlaylistItemRow(
    val position: Int,
    val uri: String,
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val imageUrl: String?,
    val isLocal: Boolean,
    val isPlayable: Boolean,
    val decision: String?,
    val matchSure: Boolean?,
    val trackId: Long?,
    val trackTitle: String?,
    val trackArtist: String?,
    val trackAlbum: String?,
    val trackDurationMs: Long?,
    val trackCoverKey: String?,
    val trackFormat: String?,
    val albumKey: String?,
    /** When it was added to the playlist (Unix seconds); the file's disc and number. */
    val addedAt: Long? = null,
    val trackDisc: Int? = null,
    val trackNumber: Int? = null
)

/** A library song for matching (Rust `LocalSong`): the file's ISRCs, else MusicBrainz's. */
data class MatchSongRow(
    val id: Long,
    val title: String?,
    val artist: String?,
    val albumArtist: String?,
    val album: String?,
    val durationMs: Long,
    val isrcs: List<String>,
    val format: String
)

/** A Spotify song for matching (Rust `RemoteSong`), once per URI. */
data class RemoteSongRow(
    val uri: String,
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val isrc: String?
)

/** A library song offered by *Use Library File…*. */
data class SongChoiceRow(
    val id: Long,
    val title: String?,
    val artist: String?,
    val albumTitle: String?,
    val durationMs: Long,
    val coverKey: String?,
    val format: String
)

private const val LOCAL_TRACK =
    "CASE WHEN d.decision = 'library' THEN d.trackId WHEN d.decision IS NULL THEN m.trackId END"

/** Library songs as the matching compares them, with their ISRCs (the file's, else MusicBrainz's). */
private const val MATCH_SONGS = """
    SELECT t.id, t.title, t.artist, t.albumArtist, t.album, t.durationMs,
           COALESCE(
               NULLIF(t.isrcs, ''),
               t.isrc,
               (SELECT group_concat(mi.isrc, char(31)) FROM mb_isrc mi
                WHERE mi.releaseId = t.mbAlbumId AND mi.disc = COALESCE(t.disc, 1) AND mi.number = t.number),
               ''
           ) AS isrcs,
           t.format
    FROM track t
    """

@Dao
interface SpotifyDao :
    MatchStore,
    IsrcStore,
    OnlineLyricsStore {
    // Playlists ---------------------------------------------------------------------------

    /**
     * The playlists that play this library file (a sure match or the user's choice), in the
     * Playlists tab's order: Details. Liked Songs has no name of its own.
     */
    @Query(
        """
        SELECT DISTINCT p.* FROM playlist_item i JOIN spotify_playlist p ON p.id = i.playlistId
        LEFT JOIN match_decision d ON d.uri = i.uri LEFT JOIN spotify_match m ON m.uri = i.uri
        WHERE (d.decision = 'library' AND d.trackId = :trackId)
           OR (d.decision IS NULL AND m.sure AND m.trackId = :trackId)
        ORDER BY p.position
        """
    )
    suspend fun playlistsWith(trackId: Long): List<SpotifyPlaylistEntity>

    /** The playlists that have this Spotify song (Details of a song streamed from Spotify). */
    @Query(
        """
        SELECT DISTINCT p.* FROM playlist_item i JOIN spotify_playlist p ON p.id = i.playlistId
        WHERE i.uri = :uri ORDER BY p.position
        """
    )
    suspend fun playlistsWithUri(uri: String): List<SpotifyPlaylistEntity>

    /**
     * Of these library files, those a playlist has, as Details lists them: the phone's by the
     * file, a Spotify one where the file plays its song (a sure match or the user's choice).
     * Liked Songs doesn't count: the album pages' dot is for songs added to a playlist.
     */
    @Query(
        """
        SELECT trackId FROM local_playlist_item WHERE trackId IN (:trackIds)
        UNION
        SELECT $LOCAL_TRACK FROM playlist_item i
        LEFT JOIN match_decision d ON d.uri = i.uri LEFT JOIN spotify_match m ON m.uri = i.uri
        WHERE i.playlistId != '${SpotifyPlaylistEntity.LIKED_SONGS}'
          AND ((d.decision = 'library' AND d.trackId IN (:trackIds))
            OR (d.decision IS NULL AND m.sure AND m.trackId IN (:trackIds)))
        """
    )
    fun filesInPlaylists(trackIds: List<Long>): Flow<List<Long>>

    /** Of these Spotify songs, those a playlist has (the phone's or a Spotify one, not Liked Songs). */
    @Query(
        """
        SELECT uri FROM playlist_item WHERE uri IN (:uris) AND playlistId != '${SpotifyPlaylistEntity.LIKED_SONGS}'
        UNION
        SELECT spotifyUri FROM local_playlist_item WHERE spotifyUri IN (:uris)
        """
    )
    fun songsInPlaylists(uris: List<String>): Flow<List<String>>

    /**
     * How many of these songs each Spotify playlist has (*Add to Playlist…*, as the desktop's
     * tooltip): a library file where it plays the playlist's song (a sure match or the user's
     * choice), a Spotify song by its URI.
     */
    @Query(
        """
        SELECT i.playlistId AS playlistId,
               COUNT(DISTINCT CASE WHEN i.uri IN (:uris) THEN i.uri ELSE $LOCAL_TRACK END) AS songs
        FROM playlist_item i
        LEFT JOIN match_decision d ON d.uri = i.uri LEFT JOIN spotify_match m ON m.uri = i.uri
        WHERE i.uri IN (:uris)
           OR (d.decision = 'library' AND d.trackId IN (:trackIds))
           OR (d.decision IS NULL AND m.sure AND m.trackId IN (:trackIds))
        GROUP BY i.playlistId
        """
    )
    suspend fun holding(trackIds: List<Long>, uris: List<String>): List<SpotifyHolding>

    /** Whether Liked Songs have [song]. */
    suspend fun likes(song: QueueSong): Boolean = positionsHolding(
        SpotifyPlaylistEntity.LIKED_SONGS,
        listOfNotNull((song as? QueueSong.Library)?.trackId),
        listOfNotNull((song as? QueueSong.Stream)?.uri)
    ).isNotEmpty()

    /** Where playlist [playlistId] has these songs (as [holding] counts them), last first. */
    @Query(
        """
        SELECT i.position FROM playlist_item i
        LEFT JOIN match_decision d ON d.uri = i.uri LEFT JOIN spotify_match m ON m.uri = i.uri
        WHERE i.playlistId = :playlistId AND (
              i.uri IN (:uris)
           OR (d.decision = 'library' AND d.trackId IN (:trackIds))
           OR (d.decision IS NULL AND m.sure AND m.trackId IN (:trackIds)))
        ORDER BY i.position DESC
        """
    )
    suspend fun positionsHolding(playlistId: String, trackIds: List<Long>, uris: List<String>): List<Int>

    @Query("SELECT * FROM spotify_playlist")
    suspend fun playlists(): List<SpotifyPlaylistEntity>

    @Upsert
    suspend fun upsertPlaylists(playlists: List<SpotifyPlaylistEntity>)

    @Query("DELETE FROM spotify_playlist WHERE id IN (:ids)")
    suspend fun deletePlaylistRows(ids: List<String>)

    @Query("DELETE FROM playlist_item WHERE playlistId IN (:ids)")
    suspend fun deleteItemsOf(ids: List<String>)

    @Query("UPDATE local_playlist SET spotifyId = NULL, spotifySnapshot = NULL WHERE spotifyId IN (:ids)")
    suspend fun unlinkLocal(ids: List<String>)

    /** Gone from Spotify: their songs too, and local playlists linked with them are linked no more. */
    @Transaction
    suspend fun deletePlaylists(ids: List<String>) {
        deleteItemsOf(ids)
        deletePlaylistRows(ids)
        unlinkLocal(ids)
    }

    @Insert
    suspend fun insertItems(items: List<PlaylistItemEntity>)

    /** A playlist's songs as read, and the snapshot they belong to. */
    @Transaction
    suspend fun replaceItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>) {
        deleteItemsOf(listOf(playlist.id))
        insertItems(items)
        upsertPlaylists(listOf(playlist))
    }

    /** Everything Spotify's, when the account is disconnected (decisions stay: they're about songs). */
    @Transaction
    suspend fun forgetAccount() {
        clearItems()
        clearPlaylists()
        clearMatches()
        clearVersions()
        clearOutbox()
    }

    /** Changes not sent yet are for playlists that are gone with the account. */
    @Query("DELETE FROM spotify_outbox")
    suspend fun clearOutbox()

    @Query("DELETE FROM spotify_version")
    suspend fun clearVersions()

    @Query("DELETE FROM playlist_item")
    suspend fun clearItems()

    @Query("DELETE FROM spotify_playlist")
    suspend fun clearPlaylists()

    @Query(
        """
        SELECT p.*,
          (SELECT COUNT(*) FROM playlist_item i WHERE i.playlistId = p.id) AS songCount,
          (SELECT COUNT(*) FROM playlist_item i
             LEFT JOIN match_decision d ON d.uri = i.uri LEFT JOIN spotify_match m ON m.uri = i.uri
             JOIN track t ON t.id = $LOCAL_TRACK
           WHERE i.playlistId = p.id AND (d.decision = 'library' OR m.sure)) AS librarySongs,
          (SELECT COUNT(*) FROM playlist_item i
             LEFT JOIN match_decision d ON d.uri = i.uri LEFT JOIN spotify_match m ON m.uri = i.uri
             JOIN track t ON t.id = $LOCAL_TRACK
           WHERE i.playlistId = p.id AND d.decision IS NULL AND NOT m.sure) AS likelySongs
        FROM spotify_playlist p ORDER BY p.position
        """
    )
    fun playlistRows(): Flow<List<PlaylistRow>>

    @Query("SELECT * FROM spotify_playlist WHERE id = :id")
    fun playlist(id: String): Flow<SpotifyPlaylistEntity?>

    @Query(
        """
        SELECT i.position, i.uri, i.title, i.artists, i.album, i.durationMs, i.imageUrl, i.isLocal,
               i.isPlayable, d.decision, m.sure AS matchSure, t.id AS trackId, t.title AS trackTitle,
               t.artist AS trackArtist, t.album AS trackAlbum, t.durationMs AS trackDurationMs,
               t.coverKey AS trackCoverKey, t.format AS trackFormat,
               (SELECT at.albumKey FROM album_track at WHERE at.trackId = t.id LIMIT 1) AS albumKey,
               i.addedAt, t.disc AS trackDisc, t.number AS trackNumber
        FROM playlist_item i
        LEFT JOIN match_decision d ON d.uri = i.uri
        LEFT JOIN spotify_match m ON m.uri = i.uri
        LEFT JOIN track t ON t.id = $LOCAL_TRACK
        WHERE i.playlistId = :id ORDER BY i.position
        """
    )
    fun items(id: String): Flow<List<PlaylistItemRow>>

    // Matching ----------------------------------------------------------------------------

    @Query(MATCH_SONGS)
    override suspend fun matchSongs(): List<MatchSongRow>

    /** One of [matchSongs]. */
    @Query("$MATCH_SONGS WHERE t.id = :trackId")
    suspend fun matchSong(trackId: Long): MatchSongRow?

    /**
     * Every Spotify song to find a file for, once: those in Spotify's playlists, and those in the
     * phone's ([localStreams]). `MAX` takes the row that has an ISRC, if one has.
     */
    @Query(
        """
        SELECT uri, title, artists, album, durationMs, MAX(isrc) AS isrc FROM (
            SELECT uri, title, artists, album, durationMs, isrc FROM playlist_item
            UNION ALL
            SELECT spotifyUri AS uri, title, artists, album, durationMs, isrc FROM local_playlist_item
            WHERE spotifyUri IS NOT NULL AND trackId IS NULL
        ) GROUP BY uri
        """
    )
    override suspend fun remoteSongs(): List<RemoteSongRow>

    /** The Spotify songs in the phone's playlists that have no file of their own there. */
    @Query(
        "SELECT DISTINCT spotifyUri FROM local_playlist_item WHERE spotifyUri IS NOT NULL AND trackId IS NULL " +
            "ORDER BY spotifyUri"
    )
    fun localStreams(): Flow<List<String>>

    @Query("DELETE FROM spotify_match")
    suspend fun clearMatches()

    @Query("SELECT * FROM spotify_match")
    suspend fun allMatches(): List<SpotifyMatchEntity>

    @Query("DELETE FROM spotify_match WHERE uri IN (:uris)")
    suspend fun deleteMatches(uris: List<String>)

    @Upsert
    suspend fun upsertMatches(matches: List<SpotifyMatchEntity>)

    /** A decision for a file that's gone (moved, deleted) is dropped: the song is matched anew. */
    @Query("DELETE FROM match_decision WHERE decision = 'library' AND trackId NOT IN (SELECT id FROM track)")
    suspend fun dropDanglingDecisions()

    /**
     * Keeps [matches] as the matches: writes only those that are new or changed and deletes
     * those that went. A run that changes nothing writes nothing, so the playlist screens that
     * read the matches aren't queried and drawn again (Room re-runs them on any write to the
     * table; as Jewelcase's rematch, 8a891fb).
     */
    @Transaction
    override suspend fun replaceMatches(matches: List<SpotifyMatchEntity>) {
        dropDanglingDecisions()
        val kept = allMatches().associateBy { it.uri }
        val wanted = matches.associateBy { it.uri }
        // SQLite's limit on bound values.
        (kept.keys - wanted.keys).chunked(900).forEach { deleteMatches(it) }
        val changed = wanted.values.filter { kept[it.uri] != it }
        if (changed.isNotEmpty()) upsertMatches(changed)
    }

    @Upsert
    suspend fun upsertDecision(decision: MatchDecisionEntity)

    @Query("DELETE FROM match_decision WHERE uri = :uri")
    suspend fun deleteDecision(uri: String)

    @Upsert
    suspend fun upsertForgotten(forgotten: ForgottenChoiceEntity)

    @Query("DELETE FROM forgotten_choice WHERE uri = :uri")
    suspend fun deleteForgotten(uri: String)

    /** The user's choice, when it was made (for the desktop sync, docs/SYNC.md). */
    @Transaction
    suspend fun setDecision(decision: MatchDecisionEntity) {
        deleteForgotten(decision.uri)
        upsertDecision(decision)
    }

    /** Back to the match's own answer; remembered as forgotten [at], so the desktop forgets it too. */
    @Transaction
    suspend fun clearDecision(uri: String, at: Long = System.currentTimeMillis()) {
        deleteDecision(uri)
        upsertForgotten(ForgottenChoiceEntity(uri, at))
    }

    @Query("SELECT * FROM match_decision")
    suspend fun allDecisions(): List<MatchDecisionEntity>

    @Query("SELECT * FROM forgotten_choice")
    suspend fun allForgotten(): List<ForgottenChoiceEntity>

    /** For *Use Library File…*: songs whose title, artist or album contain [query]. */
    @Query(
        """
        SELECT t.id, t.title, t.artist, a.title AS albumTitle, t.durationMs, t.coverKey, t.format
        FROM track t LEFT JOIN album_track at ON at.trackId = t.id LEFT JOIN album a ON a.key = at.albumKey
        WHERE instr(lower(t.title), lower(:query)) > 0 OR instr(lower(t.artist), lower(:query)) > 0
           OR instr(lower(t.album), lower(:query)) > 0
        GROUP BY t.id ORDER BY t.title LIMIT 50
        """
    )
    fun searchSongs(query: String): Flow<List<SongChoiceRow>>

    // LRCLIB (DESIGN.md §8) ------------------------------------------------------------------

    @Query("SELECT * FROM online_lyrics WHERE uri = :uri")
    override suspend fun onlineLyrics(uri: String): OnlineLyricsEntity?

    @Upsert
    override suspend fun saveOnlineLyrics(lyrics: OnlineLyricsEntity)

    // MusicBrainz ISRCs (DESIGN.md §5.4) --------------------------------------------------

    /** Releases with songs lacking an ISRC, not looked up since [since] (Unix ms). */
    @Query(
        """
        SELECT DISTINCT t.mbAlbumId FROM track t
        WHERE t.mbAlbumId IS NOT NULL AND t.mbAlbumId != '' AND t.isrc IS NULL
          AND t.mbAlbumId NOT IN (SELECT releaseId FROM mb_release WHERE fetchedAt > :since)
        ORDER BY t.mbAlbumId
        """
    )
    override suspend fun releasesToLookUp(since: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIsrcs(isrcs: List<MbIsrcEntity>)

    @Upsert
    suspend fun upsertRelease(release: MbReleaseEntity)

    @Query("DELETE FROM mb_isrc WHERE releaseId = :releaseId")
    suspend fun deleteIsrcsOf(releaseId: String)

    @Query("SELECT * FROM mb_release")
    suspend fun allReleases(): List<MbReleaseEntity>

    @Query("SELECT * FROM mb_isrc")
    suspend fun allIsrcs(): List<MbIsrcEntity>

    @Query("SELECT * FROM online_lyrics")
    suspend fun allOnlineLyrics(): List<OnlineLyricsEntity>

    @Transaction
    override suspend fun saveRelease(release: MbReleaseEntity, isrcs: List<MbIsrcEntity>) {
        deleteIsrcsOf(release.releaseId)
        insertIsrcs(isrcs)
        upsertRelease(release)
    }

    // Changes to Spotify playlists (DESIGN.md §5.5) -----------------------------------------

    @Query("SELECT * FROM spotify_outbox WHERE playlistId = :playlistId ORDER BY id")
    suspend fun ops(playlistId: String): List<SpotifyOutboxEntity>

    @Insert
    suspend fun queueOp(op: SpotifyOutboxEntity): Long

    @Query("UPDATE spotify_outbox SET op = :op WHERE id = :id")
    suspend fun updateOp(id: Long, op: String)

    @Query("DELETE FROM spotify_outbox WHERE id IN (:ids)")
    suspend fun deleteOps(ids: List<Long>)

    @Query("SELECT DISTINCT playlistId FROM spotify_outbox ORDER BY id")
    suspend fun pendingPlaylists(): List<String>

    /** How many changes wait per playlist (the page says so). */
    @Query("SELECT playlistId, COUNT(*) AS waiting FROM spotify_outbox GROUP BY playlistId")
    fun waiting(): Flow<List<WaitingChanges>>

    @Query("SELECT * FROM playlist_item WHERE playlistId = :playlistId ORDER BY position")
    suspend fun itemsNow(playlistId: String): List<PlaylistItemEntity>

    @Query("SELECT * FROM spotify_playlist WHERE id = :id")
    suspend fun playlistNow(id: String): SpotifyPlaylistEntity?

    /** Its songs to be read again at the next sync (a link from the desktop, DESIGN.md §5.5). */
    @Query("UPDATE spotify_playlist SET readSnapshotId = NULL WHERE id = :id")
    suspend fun forgetRead(id: String)

    // A library song's Spotify version (DESIGN.md §5.5) ----------------------------------------

    @Query("SELECT * FROM spotify_version WHERE trackId = :trackId")
    suspend fun version(trackId: Long): SpotifyVersionEntity?

    @Upsert
    suspend fun saveVersion(version: SpotifyVersionEntity)

    /** A URI known to be this file: the user's choice, else a sure match. */
    @Query(
        """
        SELECT uri FROM match_decision WHERE trackId = :trackId AND decision = 'library'
        UNION ALL SELECT uri FROM spotify_match WHERE trackId = :trackId AND sure = 1
        LIMIT 1
        """
    )
    suspend fun knownUri(trackId: Long): String?

    @Query("SELECT * FROM playlist_item WHERE uri = :uri LIMIT 1")
    suspend fun itemWithUri(uri: String): PlaylistItemEntity?
}

/** Changes waiting to be sent to one Spotify playlist. */
data class WaitingChanges(val playlistId: String, val waiting: Int)

/** How many of the songs asked about a Spotify playlist has ([SpotifyDao.holding]). */
data class SpotifyHolding(val playlistId: String, val songs: Int)
