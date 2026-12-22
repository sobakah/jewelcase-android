package io.github.sobakah.jewelcase.mobile

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import io.github.sobakah.jewelcase.mobile.library.AboutStore
import io.github.sobakah.jewelcase.mobile.library.ArtistAboutLookup
import io.github.sobakah.jewelcase.mobile.library.ArtistPictures
import io.github.sobakah.jewelcase.mobile.library.Deezer
import io.github.sobakah.jewelcase.mobile.library.KeptData
import io.github.sobakah.jewelcase.mobile.library.KeptFiles
import io.github.sobakah.jewelcase.mobile.library.KeptKind
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.library.LocalPlaylists
import io.github.sobakah.jewelcase.mobile.library.OwnArtistPictures
import io.github.sobakah.jewelcase.mobile.library.PlayPictures
import io.github.sobakah.jewelcase.mobile.library.PlaylistCovers
import io.github.sobakah.jewelcase.mobile.library.PopularSongs
import io.github.sobakah.jewelcase.mobile.library.RoomArtistPictureStore
import io.github.sobakah.jewelcase.mobile.library.RoomPlayPictureStore
import io.github.sobakah.jewelcase.mobile.library.SpotifyKeep
import io.github.sobakah.jewelcase.mobile.library.Wikimedia
import io.github.sobakah.jewelcase.mobile.library.db.ArtistAboutEntity
import io.github.sobakah.jewelcase.mobile.library.db.AutoRomanizedEntity
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.lyrics.AndroidRomanizer
import io.github.sobakah.jewelcase.mobile.lyrics.KeptRomanizations
import io.github.sobakah.jewelcase.mobile.lyrics.Lrclib
import io.github.sobakah.jewelcase.mobile.lyrics.LyricsFinder
import io.github.sobakah.jewelcase.mobile.lyrics.RomanizationStore
import io.github.sobakah.jewelcase.mobile.lyrics.RoomOnlineLyricsStore
import io.github.sobakah.jewelcase.mobile.lyrics.SafLyricsFolder
import io.github.sobakah.jewelcase.mobile.lyrics.SpotifyLyrics
import io.github.sobakah.jewelcase.mobile.matching.IsrcLookup
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import io.github.sobakah.jewelcase.mobile.matching.MusicBrainz
import io.github.sobakah.jewelcase.mobile.matching.RoomIsrcStore
import io.github.sobakah.jewelcase.mobile.matching.RoomMatchStore
import io.github.sobakah.jewelcase.mobile.nas.NasPassword
import io.github.sobakah.jewelcase.mobile.nas.NasPull
import io.github.sobakah.jewelcase.mobile.nas.NasSyncFolder
import io.github.sobakah.jewelcase.mobile.nas.WebDav
import io.github.sobakah.jewelcase.mobile.playback.PlayLog
import io.github.sobakah.jewelcase.mobile.playback.PlaybackStatus
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.settings.AppIcons
import io.github.sobakah.jewelcase.mobile.settings.NasSettings
import io.github.sobakah.jewelcase.mobile.settings.Settings
import io.github.sobakah.jewelcase.mobile.spotify.KeystoreTokenStore
import io.github.sobakah.jewelcase.mobile.spotify.LinkedPlaylists
import io.github.sobakah.jewelcase.mobile.spotify.RoomEditStore
import io.github.sobakah.jewelcase.mobile.spotify.RoomLinkStore
import io.github.sobakah.jewelcase.mobile.spotify.RoomSpotifyStore
import io.github.sobakah.jewelcase.mobile.spotify.RoomVersionStore
import io.github.sobakah.jewelcase.mobile.spotify.ShelfMemory
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAccount
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyApi
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAuth
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyDevice
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyEdits
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyPlaylists
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyRemote
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyRemoval
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySearch
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyShelves
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySync
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyVersions
import io.github.sobakah.jewelcase.mobile.sync.SyncController
import io.github.sobakah.jewelcase.mobile.ui.LibraryLinks
import io.github.sobakah.jewelcase.mobile.ui.SongLinks
import io.github.sobakah.jewelcase.mobile.ui.covers.CoverFetcher
import io.github.sobakah.jewelcase.mobile.ui.covers.CoverThumbnails
import io.github.sobakah.jewelcase.mobile.ui.covers.forgetCovers
import io.github.sobakah.jewelcase.mobile.updates.ApkInstaller
import io.github.sobakah.jewelcase.mobile.updates.GitHubReleases
import io.github.sobakah.jewelcase.mobile.updates.UpdateMemory
import io.github.sobakah.jewelcase.mobile.updates.Updates
import io.github.sobakah.jewelcase.mobile.updates.Version
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Holds the [AppContainer]; no DI framework (DESIGN.md §3.1). */
class JewelcaseApplication :
    Application(),
    SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Unplugged (from the computer, maybe, after its sync over USB): the desktop's file read
        // at once while the app runs (DESIGN.md §10.3).
        ContextCompat.registerReceiver(
            this,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = container.desktopSync.syncAfterUnplugging()
            },
            IntentFilter(Intent.ACTION_POWER_DISCONNECTED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        // A scan at start and whenever the app comes back to the foreground (DESIGN.md §4.2).
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    container.library.scanIfDue()
                    container.playlists.syncIfDue()
                    container.desktopSync.syncIfDue()
                    // Changes to Spotify playlists left from before (offline, the app left).
                    container.spotifyEdits.schedule()
                    container.expireSpotify()
                    container.updates.checkIfDue()
                }

                // What changed while open goes to the desktop's side when the app is left.
                override fun onStop(owner: LifecycleOwner) = container.desktopSync.syncNow()
            }
        )
    }

    /** Coil, with the library's covers (embedded pictures and cover.jpg documents). */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(CoverFetcher.Factory(contentResolver) { container.coverThumbnails })
            add(CoverFetcher.CoverKeyer())
        }
        .build()
}

/** Builds the app's long-lived objects by plain constructor injection. */
class AppContainer(private val application: Application) {
    /** Work that outlives a screen (a login finishing after the browser closed). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val settings = Settings(application)
    val appIcons = AppIcons(application)
    private val db = LibraryDatabase.open(application)

    /** Small copies of the covers in songs, for the grids and lists (the scan forgets changed ones). */
    val coverThumbnails = CoverThumbnails(File(application.cacheDir, "cover-thumbnails"))
    val library = Library(application, scope, settings, db, forgetCovers = { keys ->
        forgetCovers(keys, coverThumbnails, SingletonImageLoader.get(application).memoryCache)
    })
    val spotifyDao = db.spotifyDao()
    val playbackStatus = MutableStateFlow(PlaybackStatus())
    val player = PlayerConnection(application, scope, playbackStatus)

    private val spotifyAuth = SpotifyAuth()
    private val tokens = KeystoreTokenStore(File(application.noBackupFilesDir, "spotify-tokens.bin"))
    private val spotifyApi = SpotifyApi(
        tokens,
        spotifyAuth,
        onBlock = { kind, until -> scope.launch { settings.addSpotifyBlock(kind, until) } },
        keptBlocks = { runBlocking { settings.spotifyBlocks.first() } },
        log = { Log.w("JcSpotify", it) }
    )
    val spotifyAccount = SpotifyAccount(spotifyAuth, tokens, settings, scope, words = { it.words(application) })
    val shelfDao = db.shelfDao()
    private val keptDao = db.keptDao()
    val shelves = SpotifyShelves(
        spotifyApi,
        shelfDao,
        object : ShelfMemory {
            override suspend fun savedAlbumsSignature() = settings.savedAlbumsSignature.first()

            override suspend fun setSavedAlbumsSignature(signature: String?) =
                settings.setSavedAlbumsSignature(signature)
        },
        aliases = { settings.artistAliases.first() }
    )
    val songLinks = SongLinks(
        object : LibraryLinks {
            override suspend fun albumKeyOf(trackId: Long) = library.dao.albumKeyOf(trackId)

            override suspend fun creditedArtistKey(albumKey: String) = library.dao.creditedArtistKey(albumKey)

            override suspend fun artistKeyNamed(name: String) = library.dao.artistKeyNamed(name)
        },
        shelves,
        spotifyApi
    )
    private val musicBrainz = MusicBrainz(userAgent())
    private val lrclib = Lrclib(userAgent())
    private val deezer = Deezer(userAgent())
    private val wikimedia = Wikimedia(userAgent())

    /** Artists' text and links (*About* on their pages), with Online on. */
    val artistAbout = ArtistAboutLookup(
        object : AboutStore {
            override suspend fun about(key: String) = library.dao.aboutNow(key)

            override suspend fun save(about: ArtistAboutEntity) = library.dao.saveAbout(about)
        },
        musicBrainz,
        wikimedia,
        scope
    )
    val ownArtistPictures = OwnArtistPictures(application)
    val statsDao = db.statsDao()
    val localPlaylists = LocalPlaylists(db.localPlaylistDao(), library.dao)
    val playlistCovers =
        PlaylistCovers(java.io.File(application.filesDir, "playlist-covers"), application.contentResolver)

    /** Newer releases of the app itself (DESIGN.md §3.3). */
    val updates = Updates(
        scope,
        GitHubReleases(userAgent()),
        object : UpdateMemory {
            override val checks = settings.checkUpdates

            override suspend fun answer() = settings.updateAnswer.first()

            override suspend fun keep(at: Long, answer: String?) = settings.setUpdateAnswer(at, answer)

            override val skipped = settings.skippedUpdate

            override suspend fun skip(version: String) = settings.setSkippedUpdate(version)
        },
        ApkInstaller(application),
        installed = Version.parse(version()),
        supported = !debuggable,
        words = { it.words(application) },
        log = { Log.i("JcUpdates", it) }
    )

    /** The pull from the NAS (DESIGN.md §4.4). */
    val nasPull = NasPull(application, scope, settings, NasPassword(application), library)
    val desktopSync = SyncController(application, scope, settings, db, playlistCovers, nasFolder = {
        settings.nas.first()?.let { withContext(Dispatchers.IO) { NasSyncFolder(nasPull.dav(it), it.syncFolder) } }
    })
    val playLog = PlayLog(
        scope,
        enabled = { settings.listeningStats.first() },
        track = { library.dao.tracksById(listOf(it)).firstOrNull() },
        save = statsDao::log
    )
    val artistPictures = ArtistPictures(
        deezer,
        RoomArtistPictureStore(library.dao),
        online = { settings.onlineLookups.first() == true }
    )

    /** Pictures missing in the statistics and *Your Most Played*. */
    val playPictures = PlayPictures(
        RoomPlayPictureStore(statsDao, shelfDao),
        connected = { spotifyAccount.state.value is SpotifyAccount.State.Connected },
        song = spotifyApi::song,
        artist = shelves::pictureNamed,
        online = { settings.onlineLookups.first() == true }
    )

    val lyrics = LyricsFinder(
        folder = { settings.musicFolder.first()?.let { SafLyricsFolder(application.contentResolver, it.toUri()) } },
        track = { library.dao.tracksById(listOf(it)).firstOrNull() },
        spotify = SpotifyLyrics(
            lrclib,
            RoomOnlineLyricsStore(spotifyDao),
            enabled = { settings.onlineLookups.first() == true && settings.lyricsLrclib.first() },
            log = { Log.i("JcLyrics", it) }
        ),
        romanize = AndroidRomanizer()::romanize,
        kept = KeptRomanizations(
            object : RomanizationStore {
                override suspend fun entry(key: String) = keptDao.romanized(key)

                override suspend fun save(entry: AutoRomanizedEntity) = keptDao.saveRomanized(entry)
            }
        ),
        log = { Log.w("JcLyrics", it) }
    )

    /** Settings → *Kept on This Phone*. */
    val kept = KeptData(
        keptDao,
        thumbnails = KeptFiles { coverThumbnails.folder },
        images = KeptFiles { SingletonImageLoader.get(application).diskCache?.directory?.toFile() },
        clearAllImages = {
            SingletonImageLoader.get(application).let { loader ->
                loader.diskCache?.clear()
                loader.memoryCache?.clear()
            }
        },
        forget = { kind ->
            when (kind) {
                KeptKind.Spotify -> {
                    shelves.forgetKept()
                    songLinks.forgetKept()
                }

                KeptKind.Lyrics, KeptKind.Romanized -> lyrics.forgetKept()

                KeptKind.ArtistPictures -> artistPictures.forgetKept()

                else -> Unit
            }
        }
    )

    /** Spotify's older answers and pictures go, as long as Settings → Online keeps them. */
    fun expireSpotify() {
        scope.launch { expireSpotify(settings.spotifyKeep.first()) }
    }

    private suspend fun expireSpotify(keep: SpotifyKeep) {
        val gone = kept.expireSpotify(keep)
        if (gone == 0) return
        Log.i("JcKept", "Removed $gone of Spotify's answers and pictures kept longer than ${keep.days} days")
    }

    init {
        // A shorter time chosen: at once (the start and coming back are the observer's).
        scope.launch { settings.spotifyKeep.drop(1).collect { expireSpotify(it) } }
    }

    val matcher = Matcher(RoomMatchStore(spotifyDao)) { settings.artistAliases.first() }

    /** Artist pages' Popular section: Deezer's top lists, and their songs found on Spotify when played. */
    val popularSongs = PopularSongs(
        deezer,
        db.popularDao(),
        searchSpotify = { query ->
            spotifyApi.searchSongs(query).also {
                spotifyApi.takeRequestCounts()?.let { counts -> Log.i("JcSpotify", "popular song: $counts") }
            }
        },
        compare = matcher::compare
    )

    private val spotifySync = SpotifySync(spotifyApi, RoomSpotifyStore(spotifyDao))

    /** Changes to the account's own Spotify playlists (DESIGN.md §5.5). */
    val spotifyEdits = SpotifyEdits(spotifyApi, RoomEditStore(spotifyDao), scope)
    val playlists = SpotifyPlaylists(
        scope,
        settings,
        spotifyAccount,
        spotifyApi,
        spotifyDao,
        spotifySync,
        IsrcLookup(RoomIsrcStore(spotifyDao), musicBrainz),
        matcher,
        shelves,
        words = { it.words(application) }
    )

    /** A library song's Spotify version, for adding it to a Spotify playlist (DESIGN.md §5.5). */
    val spotifyVersions = SpotifyVersions(spotifyApi, matcher, RoomVersionStore(spotifyDao))

    /** *Remove from Spotify…* (DESIGN.md §5.5). */
    val spotifyRemoval = SpotifyRemoval(spotifyApi, spotifyDao, spotifyEdits, spotifySync, localPlaylists)

    /** Local playlists linked with Spotify playlists (*Create on Spotify…*, DESIGN.md §5.5). */
    val linkedPlaylists = LinkedPlaylists(
        RoomLinkStore(db.localPlaylistDao(), spotifyDao),
        spotifyApi,
        spotifyEdits,
        spotifyVersions,
        user = { settings.spotifyUser.first() }
    )

    private companion object {
        const val DEVICE_CHECK_DELAY_MS = 2_000L
    }

    /** The client ID as last set, for App Remote (which connects outside a coroutine). */
    @Volatile
    private var clientId: String? = null

    val spotifyRemote = SpotifyRemote(application) { clientId }
    val spotifySearch = SpotifySearch(
        spotifyApi,
        matcher,
        libraryAlbums = shelves::libraryAlbumKeys,
        libraryArtist = { library.dao.artistKeyNamed(it) }
    )

    init {
        // Spotify follows also when the page or sheet that made the edit is gone.
        localPlaylists.afterEdit = { id -> scope.runToEnd { linkedPlaylists.localChanged(id) } }
        spotifyEdits.afterSend = linkedPlaylists::refresh
        playlists.afterSync = linkedPlaylists::refresh
        spotifyEdits.afterCover = { playlists.refresh() }
    }

    init {
        player.onPlayOnThisPhone = ::playOnThisPhone
        library.onChanged = playlists::libraryChanged
        scope.launch {
            settings.spotifyClientId.collect {
                clientId = it
                spotifyApi.clientId = it
            }
        }
    }

    /**
     * Which device Spotify plays on (DESIGN.md §6.1): one request, when the queue starts a
     * Spotify song after starting or resuming; never polled. Older logins lack
     * the permission and ask nothing.
     */
    fun checkSpotifyDevice() {
        scope.launch {
            if (SpotifyAuth.PLAYBACK_STATE !in settings.spotifyScopes.first().orEmpty()) {
                playbackStatus.update { it.copy(device = null, deviceUnknown = true) }
                return@launch
            }
            // Spotify's Web API learns of the new song a moment after App Remote does.
            delay(DEVICE_CHECK_DELAY_MS)
            val device = try {
                withContext(Dispatchers.IO) { spotifyApi.player() }
            } catch (e: IOException) {
                Log.w("JcSpotify", "which device Spotify plays on: ${e.message}")
                return@launch
            }
            spotifyApi.takeRequestCounts()?.let { Log.i("JcSpotify", "requests: $it") }
            val elsewhere = device?.takeUnless { isThisPhone(it) }
            Log.i(
                "JcSpotify",
                "Spotify plays on ${if (elsewhere == null) "this phone" else "another device (${elsewhere.type})"}"
            )
            playbackStatus.update { it.copy(device = elsewhere?.name, deviceUnknown = false) }
        }
    }

    /** Spotify Connect: Spotify's playback moves to this phone. */
    fun playOnThisPhone() {
        spotifyRemote.switchToThisPhone()
        playbackStatus.update { it.copy(device = null) }
    }

    /** Spotify names a phone by its device name (Settings → About), else its model. */
    private fun isThisPhone(device: SpotifyDevice): Boolean {
        if (!device.type.equals("Smartphone", ignoreCase = true)) return false
        val name = android.provider.Settings.Global.getString(
            application.contentResolver,
            android.provider.Settings.Global.DEVICE_NAME
        )
        return device.name == name || device.name == Build.MODEL
    }

    /**
     * Debug builds only: a NAS for an end-to-end check on the emulator (CLAUDE.md, Testing),
     * set without the dialog; [certificateFile] names a file in the app's external files folder
     * (adb can put it there).
     */
    fun useTestNas(address: String, user: String, password: String, certificateFile: String?) {
        if (!debuggable) return
        scope.launch {
            val pem = certificateFile?.let { name ->
                withContext(Dispatchers.IO) {
                    File(application.getExternalFilesDir(null), name).takeIf { it.isFile }?.readText()
                }
            }
            settings.setNas(NasSettings(address, user))
            settings.setNasCertificates(pem?.let(WebDav::certificateBlocks))
            withContext(Dispatchers.IO) { nasPull.password.save(password) }
            Log.w("JcNasPull", "using the test NAS $address")
        }
    }

    /**
     * Debug builds only: Spotify, MusicBrainz, LRCLIB, Deezer, Wikimedia and GitHub (the app's
     * releases) at a stand-in server (`http://10.0.2.2:<port>` from the emulator; CLAUDE.md, Testing), until the app stops. Started with
     * `adb shell am start … --es stand_in <url>`.
     */
    fun useStandIn(base: String) {
        if (!debuggable) return
        Log.w("JcSpotify", "using the stand-in server $base")
        spotifyAuth.accountsBase = base
        spotifyAuth.apiBase = base
        spotifyApi.apiBase = base
        musicBrainz.base = base
        lrclib.base = base
        deezer.base = base
        wikimedia.wikidata = base
        wikimedia.wikipedia = { host -> "$base/wikipedia/$host" }
        updates.useStandIn(base)
        updates.checkIfDue()
    }

    private val debuggable get() = application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    private fun version() = application.packageManager.getPackageInfo(application.packageName, 0).versionName.orEmpty()

    /** MusicBrainz, LRCLIB, Deezer and GitHub get the app, its version and where it's from; nothing about the user. */
    private fun userAgent() = "JewelcaseMobile/${version()} ( https://github.com/sobakah/jewelcase-android )"
}
