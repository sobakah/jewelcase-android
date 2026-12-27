package io.github.sobakah.jewelcase.mobile.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.sobakah.jewelcase.mobile.library.AlbumSort
import io.github.sobakah.jewelcase.mobile.library.ArtistSort
import io.github.sobakah.jewelcase.mobile.library.PickerSort
import io.github.sobakah.jewelcase.mobile.library.PlaylistSongSort
import io.github.sobakah.jewelcase.mobile.library.PlaylistsSort
import io.github.sobakah.jewelcase.mobile.library.SpotifyKeep
import io.github.sobakah.jewelcase.mobile.library.withPlaylistSort
import io.github.sobakah.jewelcase.mobile.playback.ReplayGainMode
import io.github.sobakah.jewelcase.mobile.ui.stats.StatsPeriod
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** The app's settings (DataStore); a test may give a store of its own. */
class Settings(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.dataStore)

    /**
     * A setting as it changes: DataStore's flow emits on every write to any setting, so each one
     * passes only its own changes (a write to the sync's time reshuffled the queue, which acts on
     * *Shuffle Whole Albums* emitting).
     */
    private fun <T> setting(read: suspend (Preferences) -> T): Flow<T> = store.data.map(read).distinctUntilChanged()

    /** The Spotify client ID the user entered; never built into the app (DESIGN.md §5.2). */
    val spotifyClientId: Flow<String?> = setting { it[SPOTIFY_CLIENT_ID] }

    suspend fun setSpotifyClientId(clientId: String?) {
        store.edit {
            if (clientId.isNullOrBlank()) it.remove(SPOTIFY_CLIENT_ID) else it[SPOTIFY_CLIENT_ID] = clientId.trim()
        }
    }

    /** The music folder's document tree URI (DESIGN.md §4.1). */
    val musicFolder: Flow<String?> = setting { it[MUSIC_FOLDER] }

    suspend fun setMusicFolder(treeUri: String) {
        store.edit { it[MUSIC_FOLDER] = treeUri }
    }

    /** ReplayGain: Off / Automatic / Track / Album (DESIGN.md §6.2; Jewelcase's default: auto). */
    val replayGain: Flow<ReplayGainMode> = setting { ReplayGainMode.fromKey(it[REPLAY_GAIN]) }

    suspend fun setReplayGain(mode: ReplayGainMode) {
        store.edit { it[REPLAY_GAIN] = mode.key }
    }

    /** Each playlist's chosen sort, by playlist ID (the default sort when none was chosen). */
    val playlistSongSorts: Flow<Map<String, PlaylistSongSort>> = setting { prefs ->
        prefs[PLAYLIST_SONG_SORTS].orEmpty().associate {
            it.substringBeforeLast('=') to PlaylistSongSort.fromKey(it.substringAfterLast('='))
        }
    }

    /** A playlist's sort; choosing the default's sort makes it follow the default again. */
    suspend fun setPlaylistSongSort(playlistId: String, sort: PlaylistSongSort) {
        store.edit { prefs ->
            val default = PlaylistSongSort.fromKey(prefs[PLAYLIST_SONG_SORT_DEFAULT])
            prefs[PLAYLIST_SONG_SORTS] =
                withPlaylistSort(prefs[PLAYLIST_SONG_SORTS].orEmpty(), playlistId, sort, default)
        }
    }

    /** How playlists without a sort of their own are sorted (Settings; Spotify's order at first). */
    val playlistSongSortDefault: Flow<PlaylistSongSort> =
        setting { PlaylistSongSort.fromKey(it[PLAYLIST_SONG_SORT_DEFAULT]) }

    suspend fun setPlaylistSongSortDefault(sort: PlaylistSongSort) {
        store.edit { it[PLAYLIST_SONG_SORT_DEFAULT] = sort.key }
    }

    /**
     * The phone's own playlists: each one's sort, and the default for the others (the desktop's
     * `playlist-sort` beside `spotify-playlist-sort`; their own order at first).
     */
    val localPlaylistSongSorts: Flow<Map<String, PlaylistSongSort>> = setting { prefs ->
        prefs[LOCAL_PLAYLIST_SONG_SORTS].orEmpty().associate {
            it.substringBeforeLast('=') to PlaylistSongSort.fromKey(it.substringAfterLast('='))
        }
    }

    suspend fun setLocalPlaylistSongSort(playlistId: Long, sort: PlaylistSongSort) {
        store.edit { prefs ->
            val default = PlaylistSongSort.fromKey(prefs[LOCAL_PLAYLIST_SONG_SORT_DEFAULT])
            prefs[LOCAL_PLAYLIST_SONG_SORTS] =
                withPlaylistSort(prefs[LOCAL_PLAYLIST_SONG_SORTS].orEmpty(), playlistId.toString(), sort, default)
        }
    }

    val localPlaylistSongSortDefault: Flow<PlaylistSongSort> =
        setting { PlaylistSongSort.fromKey(it[LOCAL_PLAYLIST_SONG_SORT_DEFAULT]) }

    suspend fun setLocalPlaylistSongSortDefault(sort: PlaylistSongSort) {
        store.edit { it[LOCAL_PLAYLIST_SONG_SORT_DEFAULT] = sort.key }
    }

    /** The order of *Add to Playlist…* (the desktop's `playlist-picker-sort`; the latest changed first). */
    val pickerSort: Flow<PickerSort> = setting { PickerSort.fromKey(it[PICKER_SORT]) }

    suspend fun setPickerSort(sort: PickerSort) {
        store.edit { it[PICKER_SORT] = sort.key }
    }

    /** *Shuffle Whole Albums* (Jewelcase's `shuffle-albums`, off): albums in random order, each in order. */
    val shuffleAlbums: Flow<Boolean> = setting { it[SHUFFLE_ALBUMS] ?: false }

    suspend fun setShuffleAlbums(on: Boolean) {
        store.edit { it[SHUFFLE_ALBUMS] = on }
    }

    /** The last searches used, newest first (Jewelcase's `recent-searches`). */
    val recentSearches: Flow<List<String>> =
        setting { prefs ->
            prefs[RECENT_SEARCHES]?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
        }

    /** A search that was used (a result opened or played, or Search pressed): first in the list. */
    suspend fun rememberSearch(query: String) {
        store.edit { prefs ->
            val recent = prefs[RECENT_SEARCHES]?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
            prefs[RECENT_SEARCHES] = withRecentSearch(recent, query).joinToString("\n")
        }
    }

    suspend fun clearRecentSearches() {
        store.edit { it.remove(RECENT_SEARCHES) }
    }

    /**
     * The player's time after the seek bar: what is left (as at first) or the song's length (the
     * desktop's `show-remaining-time`, a tap on it switches).
     */
    val showRemainingTime: Flow<Boolean> = setting { it[SHOW_REMAINING_TIME] ?: true }

    suspend fun setShowRemainingTime(on: Boolean) {
        store.edit { it[SHOW_REMAINING_TIME] = on }
    }

    /** Whether the player shows the lyrics, kept across restarts (Jewelcase's `lyrics-pane-open`). */
    val lyricsOpen: Flow<Boolean> = setting { it[LYRICS_OPEN] ?: false }

    suspend fun setLyricsOpen(open: Boolean) {
        store.edit { it[LYRICS_OPEN] = open }
    }

    /** Restore the queue at start, paused where it was (on by default). */
    val restoreQueue: Flow<Boolean> = setting { it[RESTORE_QUEUE] ?: true }

    suspend fun setRestoreQueue(on: Boolean) {
        store.edit { it[RESTORE_QUEUE] = on }
    }

    /** The connected account: Spotify's user ID and display name (not secret; the tokens are elsewhere). */
    val spotifyUser: Flow<Pair<String, String>?> = setting {
        val id = it[SPOTIFY_USER_ID] ?: return@setting null
        id to (it[SPOTIFY_USER_NAME] ?: id)
    }

    /**
     * What the login granted (Spotify's `scope`), so a login from before a scope was added is
     * known (it asks to connect again); `null` for older logins.
     */
    val spotifyScopes: Flow<Set<String>?> = setting { it[SPOTIFY_SCOPES] }

    suspend fun setSpotifyUser(id: String?, name: String?, scopes: Set<String>? = null) {
        store.edit {
            if (id == null) {
                it.remove(SPOTIFY_USER_ID)
                it.remove(SPOTIFY_USER_NAME)
                it.remove(SPOTIFY_LAST_SYNC)
                it.remove(SPOTIFY_SCOPES)
            } else {
                scopes?.let { granted -> it[SPOTIFY_SCOPES] = granted }
                it[SPOTIFY_USER_ID] = id
                it[SPOTIFY_USER_NAME] = name ?: id
            }
        }
    }

    /** When the playlists were last read in full (Unix ms): at most hourly by themselves (DESIGN.md §5.3). */
    val spotifyLastSync: Flow<Long> = setting { it[SPOTIFY_LAST_SYNC] ?: 0L }

    suspend fun setSpotifyLastSync(millis: Long) {
        store.edit { it[SPOTIFY_LAST_SYNC] = millis }
    }

    /** Kinds of Spotify requests blocked by a long rate limit, and until when (Unix ms). */
    val spotifyBlocks: Flow<Map<String, Long>> = setting { prefs ->
        prefs[SPOTIFY_BLOCKS].orEmpty().mapNotNull { entry ->
            val (kind, until) = entry.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            until.toLongOrNull()?.let { kind to it }
        }.toMap()
    }

    suspend fun addSpotifyBlock(kind: String, until: Long) {
        store.edit { prefs ->
            val now = System.currentTimeMillis()
            val kept = prefs[SPOTIFY_BLOCKS].orEmpty().filter {
                val (k, u) = it.split('=', limit = 2).takeIf { p -> p.size == 2 } ?: return@filter false
                k != kind && (u.toLongOrNull() ?: 0) > now
            }
            prefs[SPOTIFY_BLOCKS] = kept.toSet() + "$kind=$until"
        }
    }

    /**
     * Look up ISRCs (MusicBrainz) and lyrics (LRCLIB) online (DESIGN.md §7.3).
     * `null` until the user answered once: off meanwhile.
     */
    val onlineLookups: Flow<Boolean?> = setting { it[ONLINE_LOOKUPS] }

    suspend fun setOnlineLookups(on: Boolean) {
        store.edit { it[ONLINE_LOOKUPS] = on }
    }

    /** Playlists showing *Only Songs in My Library* (remembered per playlist, as in Jewelcase). */
    val libraryOnlyPlaylists: Flow<Set<String>> = setting { it[LIBRARY_ONLY].orEmpty() }

    suspend fun setLibraryOnly(playlistId: String, on: Boolean) {
        store.edit {
            val now = it[LIBRARY_ONLY].orEmpty()
            it[LIBRARY_ONLY] = if (on) now + playlistId else now - playlistId
        }
    }

    /** Which of a dual line is large (Jewelcase's `lyrics-layout`). */
    val lyricsLayout: Flow<LyricsLayout> = setting { LyricsLayout.fromKey(it[LYRICS_LAYOUT]) }

    suspend fun setLyricsLayout(layout: LyricsLayout) {
        store.edit { it[LYRICS_LAYOUT] = layout.key }
    }

    /**
     * Lyrics from LRCLIB for Spotify songs (Jewelcase's `lyrics-lrclib`); with *Online* on. Off by
     * default: Spotify's Developer Policy (from 2027-01-07) forbids another service's lyrics with
     * its songs (the owner, 2026-12-10).
     */
    val lyricsLrclib: Flow<Boolean> = setting { it[LYRICS_LRCLIB] ?: false }

    suspend fun setLyricsLrclib(on: Boolean) {
        store.edit { it[LYRICS_LRCLIB] = on }
    }

    /**
     * How long Spotify's answers and pictures are kept (Jewelcase's `spotify-keep-days`, a month;
     * Spotify's Developer Terms forbid keeping them indefinitely). Settings → Online.
     */
    val spotifyKeep: Flow<SpotifyKeep> = setting { SpotifyKeep.fromDays(it[SPOTIFY_KEEP_DAYS]) }

    suspend fun setSpotifyKeep(keep: SpotifyKeep) {
        store.edit { it[SPOTIFY_KEEP_DAYS] = keep.days }
    }

    /**
     * Lyrics without a romanization get Android's (Korean, kana; the owner's choice, on): marked
     * *Romanized Automatically*.
     */
    val lyricsRomanize: Flow<Boolean> = setting { it[LYRICS_ROMANIZE] ?: true }

    suspend fun setLyricsRomanize(on: Boolean) {
        store.edit { it[LYRICS_ROMANIZE] = on }
    }

    /** The saved albums' first page when they were last read ([io.github.sobakah.jewelcase.mobile.spotify.SpotifyShelves]). */
    val savedAlbumsSignature: Flow<String?> = setting { it[SAVED_ALBUMS_SIGNATURE] }

    suspend fun setSavedAlbumsSignature(signature: String?) {
        store.edit {
            if (signature ==
                null
            ) {
                it.remove(SAVED_ALBUMS_SIGNATURE)
            } else {
                it[SAVED_ALBUMS_SIGNATURE] = signature
            }
        }
    }

    /** The shelves at the end of Albums and Artists are open (Jewelcase's `show-spotify-albums`, `-artists`: closed). */
    val showSpotifyAlbums: Flow<Boolean> = setting { it[SHOW_SPOTIFY_ALBUMS] ?: false }
    val showSpotifyArtists: Flow<Boolean> = setting { it[SHOW_SPOTIFY_ARTISTS] ?: false }

    suspend fun setShowSpotifyAlbums(on: Boolean) {
        store.edit { it[SHOW_SPOTIFY_ALBUMS] = on }
    }

    suspend fun setShowSpotifyArtists(on: Boolean) {
        store.edit { it[SHOW_SPOTIFY_ARTISTS] = on }
    }

    /** The sort orders (Jewelcase's `album-sort`, `artist-sort`) and the Playlists tab's. */
    val albumSort: Flow<AlbumSort> = setting { AlbumSort.fromKey(it[ALBUM_SORT]) }
    val artistSort: Flow<ArtistSort> = setting { ArtistSort.fromKey(it[ARTIST_SORT]) }
    val playlistsSort: Flow<PlaylistsSort> = setting { PlaylistsSort.fromKey(it[PLAYLISTS_SORT]) }

    suspend fun setAlbumSort(sort: AlbumSort) {
        store.edit { it[ALBUM_SORT] = sort.key }
    }

    suspend fun setArtistSort(sort: ArtistSort) {
        store.edit { it[ARTIST_SORT] = sort.key }
    }

    suspend fun setPlaylistsSort(sort: PlaylistsSort) {
        store.edit { it[PLAYLISTS_SORT] = sort.key }
    }

    /** Crossfade between library songs, in seconds (Jewelcase's `crossfade`: 0, off), and within albums too. */
    val crossfadeSeconds: Flow<Int> = setting { it[CROSSFADE] ?: 0 }
    val crossfadeAlbums: Flow<Boolean> = setting { it[CROSSFADE_ALBUMS] ?: false }

    suspend fun setCrossfadeSeconds(seconds: Int) {
        store.edit { it[CROSSFADE] = seconds }
    }

    suspend fun setCrossfadeAlbums(on: Boolean) {
        store.edit { it[CROSSFADE_ALBUMS] = on }
    }

    /** The desktop sync (docs/SYNC.md): the folder (a SAF tree), this phone's device ID, the last sync. */
    val syncFolder: Flow<String?> = setting { it[SYNC_FOLDER] }
    val syncDevice: Flow<String?> = setting { it[SYNC_DEVICE] }
    val lastSync: Flow<Long?> = setting { it[LAST_SYNC] }

    suspend fun setSyncFolder(uri: String?) {
        store.edit { if (uri == null) it.remove(SYNC_FOLDER) else it[SYNC_FOLDER] = uri }
    }

    suspend fun setSyncDevice(device: String) {
        store.edit { it[SYNC_DEVICE] = device }
    }

    suspend fun setLastSync(at: Long) {
        store.edit { it[LAST_SYNC] = at }
    }

    /**
     * The NAS (DESIGN.md §4.4): its WebDAV address, user, the music and sync folders on it, and
     * certificates to trust besides the system's (PEM). The password is apart (NasPassword).
     */
    val nas: Flow<NasSettings?> = setting { prefs ->
        val address = prefs[NAS_ADDRESS] ?: return@setting null
        NasSettings(
            address = address,
            user = prefs[NAS_USER].orEmpty(),
            musicFolder = prefs[NAS_MUSIC_FOLDER] ?: NasSettings.MUSIC,
            syncFolder = prefs[NAS_SYNC_FOLDER] ?: NasSettings.SYNC,
            certificates = prefs[NAS_CERTIFICATES].orEmpty()
        )
    }

    suspend fun setNas(nas: NasSettings?) {
        store.edit {
            if (nas == null) {
                listOf(NAS_ADDRESS, NAS_USER, NAS_MUSIC_FOLDER, NAS_SYNC_FOLDER).forEach(it::remove)
                it.remove(SYNC_THROUGH_NAS)
                it.remove(NAS_EXCLUDED)
            } else {
                // Paths in another music folder mean nothing in this one.
                if ((it[NAS_MUSIC_FOLDER] ?: NasSettings.MUSIC) != nas.musicFolder) it.remove(NAS_EXCLUDED)
                it[NAS_ADDRESS] = nas.address
                it[NAS_USER] = nas.user
                it[NAS_MUSIC_FOLDER] = nas.musicFolder
                it[NAS_SYNC_FOLDER] = nas.syncFolder
            }
        }
    }

    /** Folders of the NAS's music folder the pull leaves out, by their paths in it. */
    val nasExcluded: Flow<Set<String>> = setting { it[NAS_EXCLUDED].orEmpty() }

    suspend fun setNasExcluded(folders: Set<String>) {
        store.edit { if (folders.isEmpty()) it.remove(NAS_EXCLUDED) else it[NAS_EXCLUDED] = folders }
    }

    suspend fun setNasCertificates(pem: String?) {
        store.edit { if (pem.isNullOrEmpty()) it.remove(NAS_CERTIFICATES) else it[NAS_CERTIFICATES] = pem }
    }

    /** The sync files go through the NAS's sync folder instead of a folder on the phone. */
    val syncThroughNas: Flow<Boolean> = setting { it[SYNC_THROUGH_NAS] ?: false }

    /** Whether there is a place to sync at: a folder on the phone, or the NAS. */
    val syncReady: Flow<Boolean> = setting {
        it[SYNC_FOLDER] != null || (it[NAS_ADDRESS] != null && it[SYNC_THROUGH_NAS] == true)
    }

    suspend fun setSyncThroughNas(on: Boolean) {
        store.edit { it[SYNC_THROUGH_NAS] = on }
    }

    /** When the last pull from the NAS finished (Unix ms). */
    val lastPull: Flow<Long?> = setting { it[LAST_PULL] }

    suspend fun setLastPull(at: Long) {
        store.edit { it[LAST_PULL] = at }
    }

    /** The sync files' dates as the last sync left them (SyncController's JSON). */
    val syncSeen: Flow<String?> = setting { it[SYNC_SEEN] }

    suspend fun setSyncSeen(json: String) {
        store.edit { it[SYNC_SEEN] = json }
    }

    /** The other devices found at the last sync (SyncController's JSON). */
    val syncDevices: Flow<String?> = setting { it[SYNC_DEVICES] }

    /** The devices synced with (IDs): a device is read only once switched on (the owner, 2026-11-26). */
    val syncOn: Flow<Set<String>> = setting { it[SYNC_ON].orEmpty() }

    suspend fun setSyncDevices(json: String) {
        store.edit { it[SYNC_DEVICES] = json }
    }

    suspend fun setSyncOn(device: String, on: Boolean) {
        store.edit {
            val synced = it[SYNC_ON].orEmpty()
            it[SYNC_ON] = if (on) synced + device else synced - device
        }
    }

    /** lyrembed's artist aliases, from the desktop's sync file (docs/SYNC.md); empty: none. */
    val artistAliases: Flow<String> = setting { it[ARTIST_ALIASES].orEmpty() }

    suspend fun setArtistAliases(text: String) {
        store.edit { it[ARTIST_ALIASES] = text }
    }

    /** The aliases the library is grouped with (empty: none). */
    val groupedAliases: Flow<String> = setting { it[GROUPED_ALIASES].orEmpty() }

    suspend fun setGroupedAliases(text: String) {
        store.edit { it[GROUPED_ALIASES] = text }
    }

    /** The statistics' period (Jewelcase's `statistics-period`: month). */
    val statisticsPeriod: Flow<StatsPeriod> = setting { StatsPeriod.fromKey(it[STATISTICS_PERIOD]) }

    suspend fun setStatisticsPeriod(period: StatsPeriod) {
        store.edit { it[STATISTICS_PERIOD] = period.key }
    }

    /** Plays are logged for the listening statistics (Jewelcase's `listening-stats`: on). */
    val listeningStats: Flow<Boolean> = setting { it[LISTENING_STATS] ?: true }

    suspend fun setListeningStats(on: Boolean) {
        store.edit { it[LISTENING_STATS] = on }
    }

    /**
     * Artist pages' Popular section (Jewelcase's `popular-songs`): off by default on the phone
     * (the owner, 2026-12-10; the desktop's default is the songs played most).
     */
    val popularSongs: Flow<PopularMode> = setting { PopularMode.fromKey(it[POPULAR_SONGS]) }

    suspend fun setPopularSongs(mode: PopularMode) {
        store.edit { it[POPULAR_SONGS] = mode.key }
    }

    /** What a tap on a popular song does to the queue (the owner, 2026-12-22). */
    val popularTap: Flow<PopularTap> = setting { PopularTap.fromKey(it[POPULAR_TAP]) }

    suspend fun setPopularTap(tap: PopularTap) {
        store.edit { it[POPULAR_TAP] = tap.key }
    }

    /** Albums as a list instead of the cover grid (the owner's wish, as Artists). */
    val albumsAsList: Flow<Boolean> = setting { it[ALBUMS_AS_LIST] ?: false }

    suspend fun setAlbumsAsList(on: Boolean) {
        store.edit { it[ALBUMS_AS_LIST] = on }
    }

    /** Artists as a list (as at first) or a grid of pictures, as albums (the owner's wish). */
    val artistsAsList: Flow<Boolean> = setting { it[ARTISTS_AS_LIST] ?: true }

    suspend fun setArtistsAsList(on: Boolean) {
        store.edit { it[ARTISTS_AS_LIST] = on }
    }

    /** Others' playlists, folded at the end of the Playlists tab (Jewelcase's `show-followed-playlists`: closed). */
    val showFollowedPlaylists: Flow<Boolean> = setting { it[SHOW_FOLLOWED_PLAYLISTS] ?: false }

    suspend fun setShowFollowedPlaylists(on: Boolean) {
        store.edit { it[SHOW_FOLLOWED_PLAYLISTS] = on }
    }

    /** *Check for Updates* (Jewelcase's `check-updates`, on): a newer release on GitHub is offered. */
    val checkUpdates: Flow<Boolean> = setting { it[CHECK_UPDATES] ?: true }

    suspend fun setCheckUpdates(on: Boolean) {
        store.edit { it[CHECK_UPDATES] = on }
    }

    /** When GitHub last answered about releases (Unix ms), and the latest release it told of (its JSON). */
    val updateAnswer: Flow<Pair<Long, String?>> = setting { (it[UPDATE_CHECKED] ?: 0L) to it[UPDATE_ANSWER] }

    /** [answer] null: GitHub refused; what it told before stays. */
    suspend fun setUpdateAnswer(at: Long, answer: String?) {
        store.edit { prefs ->
            prefs[UPDATE_CHECKED] = at
            answer?.let { prefs[UPDATE_ANSWER] = it }
        }
    }

    /** The version *Skip This Version* was chosen for: not offered by itself any more. */
    val skippedUpdate: Flow<String?> = setting { it[SKIPPED_UPDATE] }

    suspend fun setSkippedUpdate(version: String) {
        store.edit { it[SKIPPED_UPDATE] = version }
    }

    private companion object {
        val CHECK_UPDATES = booleanPreferencesKey("check_updates")
        val UPDATE_CHECKED = longPreferencesKey("update_checked")
        val UPDATE_ANSWER = stringPreferencesKey("update_answer")
        val SKIPPED_UPDATE = stringPreferencesKey("skipped_update")
        val ALBUM_SORT = stringPreferencesKey("album_sort")
        val POPULAR_SONGS = stringPreferencesKey("popular_songs")
        val POPULAR_TAP = stringPreferencesKey("popular_tap")
        val ALBUMS_AS_LIST = booleanPreferencesKey("albums_as_list")
        val ARTISTS_AS_LIST = booleanPreferencesKey("artists_as_list")
        val LISTENING_STATS = booleanPreferencesKey("listening_stats")
        val STATISTICS_PERIOD = stringPreferencesKey("statistics_period")
        val CROSSFADE = intPreferencesKey("crossfade")
        val SPOTIFY_KEEP_DAYS = intPreferencesKey("spotify_keep_days")
        val ARTIST_ALIASES = stringPreferencesKey("artist_aliases")
        val GROUPED_ALIASES = stringPreferencesKey("grouped_aliases")
        val SYNC_FOLDER = stringPreferencesKey("sync_folder")
        val SYNC_DEVICE = stringPreferencesKey("sync_device")
        val LAST_SYNC = longPreferencesKey("last_sync")
        val SYNC_DEVICES = stringPreferencesKey("sync_devices")
        val SYNC_SEEN = stringPreferencesKey("sync_seen")

        val SYNC_ON = stringSetPreferencesKey("sync_on_devices")
        val CROSSFADE_ALBUMS = booleanPreferencesKey("crossfade_albums")
        val ARTIST_SORT = stringPreferencesKey("artist_sort")
        val PLAYLISTS_SORT = stringPreferencesKey("playlists_sort")
        val SHOW_FOLLOWED_PLAYLISTS = booleanPreferencesKey("show_followed_playlists")
        val SAVED_ALBUMS_SIGNATURE = stringPreferencesKey("saved_albums_signature")
        val SHOW_SPOTIFY_ALBUMS = booleanPreferencesKey("show_spotify_albums")
        val SHOW_SPOTIFY_ARTISTS = booleanPreferencesKey("show_spotify_artists")
        val LYRICS_ROMANIZE = booleanPreferencesKey("lyrics_romanize")
        val LYRICS_LAYOUT = stringPreferencesKey("lyrics_layout")
        val LYRICS_LRCLIB = booleanPreferencesKey("lyrics_lrclib")
        val SPOTIFY_CLIENT_ID = stringPreferencesKey("spotify_client_id")
        val MUSIC_FOLDER = stringPreferencesKey("music_folder")
        val REPLAY_GAIN = stringPreferencesKey("replay_gain")
        val RESTORE_QUEUE = booleanPreferencesKey("restore_queue")
        val SHUFFLE_ALBUMS = booleanPreferencesKey("shuffle_albums")
        val PLAYLIST_SONG_SORTS = stringSetPreferencesKey("playlist_song_sorts")
        val PLAYLIST_SONG_SORT_DEFAULT = stringPreferencesKey("playlist_song_sort_default")
        val LOCAL_PLAYLIST_SONG_SORTS = stringSetPreferencesKey("local_playlist_song_sorts")
        val LOCAL_PLAYLIST_SONG_SORT_DEFAULT = stringPreferencesKey("local_playlist_song_sort_default")
        val PICKER_SORT = stringPreferencesKey("playlist_picker_sort")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches")
        val LYRICS_OPEN = booleanPreferencesKey("lyrics_open")
        val SHOW_REMAINING_TIME = booleanPreferencesKey("show_remaining_time")
        val SPOTIFY_USER_ID = stringPreferencesKey("spotify_user_id")
        val SPOTIFY_USER_NAME = stringPreferencesKey("spotify_user_name")
        val SPOTIFY_LAST_SYNC = longPreferencesKey("spotify_last_sync")
        val SPOTIFY_BLOCKS = stringSetPreferencesKey("spotify_blocks")
        val SPOTIFY_SCOPES = stringSetPreferencesKey("spotify_scopes")
        val ONLINE_LOOKUPS = booleanPreferencesKey("online_lookups")
        val LIBRARY_ONLY = stringSetPreferencesKey("library_only_playlists")
        val NAS_ADDRESS = stringPreferencesKey("nas_address")
        val NAS_USER = stringPreferencesKey("nas_user")
        val NAS_MUSIC_FOLDER = stringPreferencesKey("nas_music_folder")
        val NAS_SYNC_FOLDER = stringPreferencesKey("nas_sync_folder")
        val NAS_EXCLUDED = stringSetPreferencesKey("nas_excluded")
        val NAS_CERTIFICATES = stringPreferencesKey("nas_certificates")
        val SYNC_THROUGH_NAS = booleanPreferencesKey("sync_through_nas")
        val LAST_PULL = longPreferencesKey("last_pull")
    }
}

/** The NAS's WebDAV server as Settings → NAS has it (Settings.nas). */
data class NasSettings(
    val address: String,
    val user: String,
    val musicFolder: String = MUSIC,
    val syncFolder: String = SYNC,
    val certificates: String = ""
) {
    companion object {
        /** The folders deploy/compose.yaml's WebDAV server shows (nas-services). */
        const val MUSIC = "Music"
        const val SYNC = "jewelcase-sync"
    }
}

/** Dual-line lyrics: which line is large, or the original only (Jewelcase's `lyrics-layout`). */
enum class LyricsLayout(val key: String) {
    OriginalTop("original-top"),
    RomanizationTop("romanization-top"),
    OriginalOnly("original-only")
    ;

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: OriginalTop
    }
}

/**
 * Artist pages' Popular section (Jewelcase's `popular-songs` choices): none, the songs played
 * most (the play log), or those and the artist's most popular songs on Deezer (with *Online* on).
 */
enum class PopularMode(val key: String) {
    Off("off"),
    Played("local"),
    WithDeezer("deezer")
    ;

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: Off
    }
}

/** A popular song tapped plays in the current song's place, or the popular songs become the queue. */
enum class PopularTap(val key: String) {
    KeepQueue("keep"),
    NewQueue("queue")
    ;

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: KeepQueue
    }
}

/** How many searches *Recent Searches* keeps (Jewelcase's). */
const val RECENT_SEARCHES = 5

/**
 * [recent] with [query] first: trimmed, once (case aside), at most [RECENT_SEARCHES]; a query
 * shorter than two characters isn't kept (Jewelcase's `remember`).
 */
fun withRecentSearch(recent: List<String>, query: String): List<String> {
    val q = query.trim().replace('\n', ' ')
    if (q.codePointCount(0, q.length) < 2) return recent
    return (listOf(q) + recent.filter { !it.equals(q, ignoreCase = true) }).take(RECENT_SEARCHES)
}
