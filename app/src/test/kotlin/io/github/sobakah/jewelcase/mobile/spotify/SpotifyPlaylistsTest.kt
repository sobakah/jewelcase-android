package io.github.sobakah.jewelcase.mobile.spotify

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.sobakah.jewelcase.mobile.library.db.MatchSongRow
import io.github.sobakah.jewelcase.mobile.library.db.MbIsrcEntity
import io.github.sobakah.jewelcase.mobile.library.db.MbReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.RemoteSongRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyDao
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyMatchEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.matching.IsrcLookup
import io.github.sobakah.jewelcase.mobile.matching.IsrcStore
import io.github.sobakah.jewelcase.mobile.matching.MatchStore
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import io.github.sobakah.jewelcase.mobile.matching.MusicBrainz
import io.github.sobakah.jewelcase.mobile.settings.Settings
import java.lang.reflect.Proxy
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The account and the sync as a whole against [FakeSpotify], with settings in a temporary file. */
class SpotifyPlaylistsTest {
    private val spotify = FakeSpotify()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val folder = Files.createTempDirectory("settings").toFile()
    private val settings =
        Settings(PreferenceDataStoreFactory.create(scope = scope) { folder.resolve("s.preferences_pb") })
    private var stored: StoredTokens? = StoredTokens("AT", "RT", Long.MAX_VALUE)
    private val tokens = object : TokenStore {
        override fun load() = stored

        override fun save(tokens: StoredTokens) {
            stored = tokens
        }

        override fun clear() {
            stored = null
        }
    }
    private val auth = SpotifyAuth(accountsBase = spotify.base, apiBase = spotify.base)
    private val api = SpotifyApi(tokens, auth, apiBase = spotify.base, sleep = {})
    private val shelfDao = FakeShelfDao()

    @After
    fun stop() {
        scope.cancel()
        spotify.close()
        folder.deleteRecursively()
    }

    private suspend fun account(): SpotifyAccount {
        settings.setSpotifyUser("me", "Me", emptySet())
        return SpotifyAccount(auth, tokens, settings, scope).also { account ->
            account.state.first { it is SpotifyAccount.State.Connected }
        }
    }

    private fun playlists(account: SpotifyAccount, isrcs: IsrcStore = NoReleases): SpotifyPlaylists {
        val dao = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SpotifyDao::class.java)) { _, method, _ ->
            if (method.name == "localStreams") emptyFlow<List<String>>() else error("not used: ${method.name}")
        } as SpotifyDao
        val memory = object : ShelfMemory {
            override suspend fun savedAlbumsSignature() = null

            override suspend fun setSavedAlbumsSignature(signature: String?) = Unit
        }
        return SpotifyPlaylists(
            scope, settings, account, api, dao, SpotifySync(api, NoPlaylists),
            IsrcLookup(isrcs, MusicBrainz("test", base = "http://127.0.0.1:1")), Matcher(NoSongs),
            SpotifyShelves(api, shelfDao, memory), log = { _, _ -> }
        )
    }

    private object NoReleases : IsrcStore {
        override suspend fun releasesToLookUp(since: Long) = emptyList<String>()

        override suspend fun saveRelease(release: MbReleaseEntity, isrcs: List<MbIsrcEntity>) = Unit
    }

    private object NoSongs : MatchStore {
        override suspend fun matchSongs() = emptyList<MatchSongRow>()

        override suspend fun remoteSongs() = emptyList<RemoteSongRow>()

        override suspend fun replaceMatches(matches: List<SpotifyMatchEntity>) = Unit
    }

    private object NoPlaylists : SpotifyStore {
        override suspend fun playlists() = emptyList<SpotifyPlaylistEntity>()

        override suspend fun savePlaylists(playlists: List<SpotifyPlaylistEntity>) = Unit

        override suspend fun deletePlaylists(ids: List<String>) = Unit

        override suspend fun replaceItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>) = Unit
    }

    /** Refreshes and waits until the sync's own part is over. */
    private suspend fun SpotifyPlaylists.refreshed() {
        val done = CompletableDeferred<Unit>()
        afterSync = { done.complete(Unit) }
        refresh()
        withTimeout(10_000) { done.await() }
    }

    @Test
    fun aWaitForThePlaylistsStillReadsTheAlbumsAndIsntAskedAgainWithinTheHour() = runBlocking {
        spotify.interruptsFor["/v1/me/playlists"] = 429 to 3600L
        spotify.savedAlbums += FakeSpotify.album("s1", "Saved")
        val playlists = playlists(account())
        playlists.refreshed()
        assertTrue("${playlists.state.value}", playlists.state.value is SpotifyPlaylists.State.Failed)
        assertEquals(listOf("s1"), shelfDao.saved().map { it.id })
        assertTrue(settings.spotifyLastSync.first() > 0)
    }

    @Test
    fun aRefreshDoesntWaitForMusicBrainz() = runBlocking {
        settings.setOnlineLookups(true)
        val lookingUp = CompletableDeferred<Unit>()
        val slow = object : IsrcStore by NoReleases {
            override suspend fun releasesToLookUp(since: Long): List<String> {
                lookingUp.complete(Unit)
                CompletableDeferred<Unit>().await()
                return emptyList()
            }
        }
        val playlists = playlists(account(), slow)
        playlists.refreshed()
        withTimeout(10_000) { lookingUp.await() }
        playlists.refreshed()
    }

    @Test
    fun givingUpConnectAgainKeepsTheLogin() = runBlocking {
        val account = account()
        account.begin("0".repeat(32))
        account.cancelIfWaiting()
        assertEquals(SpotifyAccount.State.Connected("me", "Me"), account.state.value)
    }

    @Test
    fun aFailedConnectAgainKeepsTheLoginAndSaysWhy() = runBlocking {
        val account = account()
        account.begin("0".repeat(32))
        account.finish("${SpotifyAuth.REDIRECT_URI}?error=access_denied")
        val state = withTimeout(10_000) { account.state.first { it is SpotifyAccount.State.Connected } }
        assertTrue((state as SpotifyAccount.State.Connected).problem != null)
        assertEquals("RT", stored?.refreshToken)
    }

    @Test
    fun anAnswerNobodyWaitsForLeavesTheLogin() = runBlocking {
        val account = account()
        account.finish("${SpotifyAuth.REDIRECT_URI}?code=old&state=old")
        assertEquals(SpotifyAccount.State.Connected("me", "Me"), account.state.value)
    }
}
