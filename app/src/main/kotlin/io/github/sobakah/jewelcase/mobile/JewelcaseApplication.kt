package io.github.sobakah.jewelcase.mobile

import android.app.Application
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.matching.IsrcLookup
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import io.github.sobakah.jewelcase.mobile.matching.MusicBrainz
import io.github.sobakah.jewelcase.mobile.matching.RoomIsrcStore
import io.github.sobakah.jewelcase.mobile.matching.RoomMatchStore
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.settings.Settings
import io.github.sobakah.jewelcase.mobile.spotify.KeystoreTokenStore
import io.github.sobakah.jewelcase.mobile.spotify.RoomSpotifyStore
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAccount
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyApi
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAuth
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyPlaylists
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySync
import io.github.sobakah.jewelcase.mobile.ui.covers.CoverFetcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Holds the [AppContainer]; no DI framework (DESIGN.md §3.1). */
class JewelcaseApplication :
    Application(),
    SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // A scan at start and whenever the app comes back to the foreground (DESIGN.md §4.2).
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    container.library.scanIfDue()
                    container.playlists.syncIfDue()
                }
            }
        )
    }

    /** Coil, with the library's covers (embedded pictures and cover.jpg documents). */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(CoverFetcher.Factory(contentResolver))
            add(CoverFetcher.CoverKeyer())
        }
        .build()
}

/** Builds the app's long-lived objects by plain constructor injection. */
class AppContainer(private val application: Application) {
    /** Work that outlives a screen (a login finishing after the browser closed). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val settings = Settings(application)
    private val db = LibraryDatabase.open(application)
    val library = Library(application, scope, settings, db)
    val spotifyDao = db.spotifyDao()
    val player = PlayerConnection(application, scope)

    private val spotifyAuth = SpotifyAuth()
    private val tokens = KeystoreTokenStore(application)
    private val spotifyApi = SpotifyApi(
        tokens,
        spotifyAuth,
        onBlock = { kind, until -> scope.launch { settings.addSpotifyBlock(kind, until) } },
        log = { Log.w("JcSpotify", it) }
    )
    val spotifyAccount = SpotifyAccount(spotifyAuth, tokens, settings, scope)
    private val musicBrainz = MusicBrainz(userAgent())
    val playlists = SpotifyPlaylists(
        scope,
        settings,
        spotifyAccount,
        spotifyApi,
        spotifyDao,
        SpotifySync(spotifyApi, RoomSpotifyStore(spotifyDao)),
        IsrcLookup(RoomIsrcStore(spotifyDao), musicBrainz),
        Matcher(RoomMatchStore(spotifyDao))
    )

    init {
        library.onChanged = playlists::libraryChanged
    }

    /**
     * Debug builds only: Spotify and MusicBrainz at a stand-in server (`http://10.0.2.2:<port>`
     * from the emulator; CLAUDE.md, Testing), until the app stops. Started with
     * `adb shell am start … --es stand_in <url>`.
     */
    fun useStandIn(base: String) {
        if (application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        Log.w("JcSpotify", "using the stand-in server $base")
        spotifyAuth.accountsBase = base
        spotifyAuth.apiBase = base
        spotifyApi.apiBase = base
        musicBrainz.base = base
    }

    /** MusicBrainz asks for the app, its version and where it's from; nothing about the user. */
    private fun userAgent(): String {
        val version = application.packageManager.getPackageInfo(application.packageName, 0).versionName
        return "JewelcaseMobile/$version ( https://github.com/sobakah/jewelcase-android )"
    }
}
