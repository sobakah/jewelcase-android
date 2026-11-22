package io.github.sobakah.jewelcase.mobile

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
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
        // A scan at start and whenever the app comes back to the foreground (DESIGN.md §4.2).
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = container.library.scanIfDue()
            }
        )
    }
}

/** Builds the app's long-lived objects by plain constructor injection. */
class AppContainer(application: Application) {
    /** Work that outlives a screen (a login finishing after the browser closed). */
    val scope = CoroutineScope(SupervisorJob())
    val settings = Settings(application)
    val library = Library(application, scope, settings, LibraryDatabase.open(application))
    val spotifyLogin = SpotifyLogin(SpotifyAuth(), scope)
    val appRemoteSpike = AppRemoteSpike(application)
}
