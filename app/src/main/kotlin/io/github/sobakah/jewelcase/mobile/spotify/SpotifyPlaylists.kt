package io.github.sobakah.jewelcase.mobile.spotify

import android.util.Log
import io.github.sobakah.jewelcase.mobile.library.db.MatchDecisionEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyDao
import io.github.sobakah.jewelcase.mobile.matching.IsrcLookup
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import io.github.sobakah.jewelcase.mobile.plainMessage
import io.github.sobakah.jewelcase.mobile.settings.Settings
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The Playlists tab's data (DESIGN.md §5.3, §5.4): reads Spotify at start (at most hourly) and
 * on pull-to-refresh, then matches every song against the library, looks up missing ISRCs on
 * MusicBrainz (with *Online* on) and matches again when it found some. A library scan that
 * changed something does the same without reading Spotify.
 */
class SpotifyPlaylists(
    private val scope: CoroutineScope,
    private val settings: Settings,
    private val account: SpotifyAccount,
    private val api: SpotifyApi,
    private val dao: SpotifyDao,
    private val sync: SpotifySync,
    private val isrcs: IsrcLookup,
    private val matcher: Matcher,
    private val shelves: SpotifyShelves,
    /** A failure as the user reads it. */
    private val words: (Throwable) -> String = ::plainMessage,
    private val log: (priority: Int, String) -> Unit = { priority, text -> Log.println(priority, TAG, text) }
) {
    sealed interface State {
        data object Idle : State
        data object Syncing : State

        /** The last sync failed; the playlists shown are from before. */
        data class Failed(val problem: Problem) : State
    }

    sealed interface Problem {
        data object Offline : Problem

        /** Spotify asks to wait until [until] (Unix ms). */
        data class RateLimited(val until: Long) : Problem
        data class Other(val reason: String) : Problem
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val syncing = Mutex()

    /** Apart from the sync: one release a second takes minutes, and a refresh must not wait for it. */
    private val lookingUp = Mutex()

    init {
        account.onConnected = { refresh() }
        account.onForget = {
            dao.forgetAccount()
            shelves.forget()
            // The matches went too; the phone's playlists still need theirs.
            matcher.run()
        }
        // However a Spotify song came into one of the phone's playlists (added, imported, synced,
        // kept from a Spotify playlist): its file is looked for.
        scope.launch {
            dao.localStreams().distinctUntilChanged().conflate().collect { if (it.isNotEmpty()) matcher.run() }
        }
    }

    /** At start and when the app comes back: read Spotify if the last read is an hour ago. */
    fun syncIfDue() {
        scope.launch {
            val last = settings.spotifyLastSync.first()
            if (System.currentTimeMillis() - last >= SYNC_EVERY_MS) syncNow()
        }
    }

    /** Pull-to-refresh, and right after a login. */
    fun refresh() {
        scope.launch { syncNow() }
    }

    /** A scan changed the library: ISRCs for new albums, then match again. */
    fun libraryChanged() {
        scope.launch {
            match()
            shelves.markInLibrary()
            lookUp()
        }
    }

    /** *Online* was turned on: look up what's missing. */
    fun onlineTurnedOn() = libraryChanged()

    fun playFromLibrary(uri: String, trackId: Long) {
        scope.launch {
            dao.setDecision(MatchDecisionEntity(uri, trackId, MatchDecisionEntity.LIBRARY, System.currentTimeMillis()))
        }
    }

    fun keepStreaming(uri: String) {
        scope.launch {
            dao.setDecision(MatchDecisionEntity(uri, null, MatchDecisionEntity.SPOTIFY, System.currentTimeMillis()))
        }
    }

    /** Back to the match's own answer. */
    fun forgetDecision(uri: String) {
        scope.launch { dao.clearDecision(uri) }
    }

    private suspend fun syncNow() {
        if (account.state.value !is SpotifyAccount.State.Connected) {
            // Starting: the stored login is still being read.
            if (account.state.value != SpotifyAccount.State.Starting) return
            val state = account.state.first { it != SpotifyAccount.State.Starting }
            if (state !is SpotifyAccount.State.Connected) return
        }
        val user = account.state.value as? SpotifyAccount.State.Connected ?: return
        syncing.withLock {
            api.clientId = settings.spotifyClientId.first()
            _state.value = State.Syncing
            val started = System.currentTimeMillis()
            try {
                val result = try {
                    sync.sync(user.userId)
                } catch (e: SpotifyException.RateLimited) {
                    // The wait is for one kind of request: the saved albums and artists are others.
                    shelves.sync()
                    throw e
                }
                val shelf = shelves.sync()
                settings.setSpotifyLastSync(System.currentTimeMillis())
                log(
                    Log.INFO,
                    "sync: ${result.playlists} playlists, ${result.read} read, ${result.hidden} hidden, " +
                        "Liked Songs ${if (result.likedRead) "read" else "unchanged"}, " +
                        "${shelf.savedAlbums} saved albums ${if (shelf.albumsRead) "read" else "unchanged"}, " +
                        "${shelf.followedArtists ?: "no permission for the"} followed artists " +
                        "in ${System.currentTimeMillis() - started} ms; requests: ${api.takeRequestCounts()}"
                )
                _state.value = State.Idle
            } catch (e: SpotifyException.LoggedOut) {
                log(Log.WARN, "sync: logged out")
                account.loggedOut()
                _state.value = State.Idle
            } catch (e: SpotifyException.RateLimited) {
                log(Log.WARN, "sync: ${e.message}; requests: ${api.takeRequestCounts()}")
                // Counts as read, or every return to the app would ask for the rest again.
                settings.setSpotifyLastSync(System.currentTimeMillis())
                _state.value = State.Failed(Problem.RateLimited(System.currentTimeMillis() + e.waitSeconds * 1000))
            } catch (e: SpotifyException) {
                log(Log.WARN, "sync: ${e.message}")
                // Refused (4xx) would be refused again; a failure at Spotify (5xx) may pass soon.
                if ((e as? SpotifyException.Status)?.status !in 500..599) {
                    settings.setSpotifyLastSync(System.currentTimeMillis())
                }
                _state.value = State.Failed(Problem.Other(words(e)))
            } catch (e: IOException) {
                log(Log.WARN, "sync: offline? ${e.message}")
                _state.value = State.Failed(Problem.Offline)
            } catch (e: org.json.JSONException) {
                log(Log.WARN, "sync: unexpected answer: ${e.message}")
                _state.value = State.Failed(Problem.Other(words(e)))
            }
            match()
            afterSync()
        }
        lookUp()
    }

    /** Told after each sync (linked playlists take Spotify's newer versions in). */
    var afterSync: suspend () -> Unit = {}

    /** Songs added to a playlist here get their library copies (no request to Spotify). */
    fun matchAgain() {
        scope.launch { matcher.run() }
    }

    /** ISRCs for albums without them, and the matches they make. */
    private suspend fun lookUp() = lookingUp.withLock {
        if (settings.onlineLookups.first() != true) return@withLock
        val found = isrcs.run()
        if (found.releases > 0 || found.stopped != null) {
            log(
                Log.INFO,
                "MusicBrainz: ${found.releases} releases, ${found.isrcs} ISRCs" +
                    (found.stopped?.let { "; stopped: $it" } ?: "")
            )
        }
        if (found.isrcs > 0) match()
    }

    private suspend fun match() {
        val started = System.currentTimeMillis()
        val matched = matcher.run()
        log(
            Log.INFO,
            "match: ${matched.songs} Spotify songs, ${matched.sure} sure, ${matched.likely} likely " +
                "in ${System.currentTimeMillis() - started} ms"
        )
    }

    private companion object {
        const val TAG = "JcSpotify"
        const val SYNC_EVERY_MS = 60 * 60 * 1000L
    }
}
