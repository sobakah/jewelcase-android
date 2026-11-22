package io.github.sobakah.jewelcase.mobile

import android.app.Application
import io.github.sobakah.jewelcase.mobile.settings.Settings
import io.github.sobakah.jewelcase.mobile.spotify.AppRemoteSpike
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAuth
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyLogin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/** Holds the [AppContainer]; no DI framework (DESIGN.md §3.1). */
class JewelcaseApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Builds the app's long-lived objects by plain constructor injection. */
class AppContainer(application: Application) {
    /** Work that outlives a screen (a login finishing after the browser closed). */
    val scope = CoroutineScope(SupervisorJob())
    val settings = Settings(application)
    val spotifyLogin = SpotifyLogin(SpotifyAuth(), scope)
    val appRemoteSpike = AppRemoteSpike(application)
}
