package io.github.sobakah.jewelcase.mobile

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAuth
import io.github.sobakah.jewelcase.mobile.ui.JewelcaseApp
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            handleIntent(intent)
            // At the app's start, a login lacking a permission added since says so (the owner,
            // 2026-11-26): Settings → Spotify offers Connect Again.
            lifecycleScope.launch {
                if ((application as JewelcaseApplication).container.spotifyAccount.needsConnectAgain()) {
                    Toast.makeText(this@MainActivity, R.string.spotify_reconnect_toast, Toast.LENGTH_LONG).show()
                }
            }
        }
        setContent {
            JewelcaseTheme {
                JewelcaseApp()
            }
        }
    }

    /** The player is connected while the app is visible. */
    override fun onStart() {
        super.onStart()
        (application as JewelcaseApplication).container.player.connect()
    }

    /** Back from the browser without an answer (its tab closed): the login didn't happen. */
    override fun onResume() {
        super.onResume()
        (application as JewelcaseApplication).container.spotifyAccount.cancelIfWaiting()
    }

    override fun onStop() {
        (application as JewelcaseApplication).container.player.disconnect()
        super.onStop()
    }

    /** singleTask: the Spotify redirect comes back here and closes the Custom Tab above. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        // Debug builds: `adb shell am start … --es stand_in <url>`, also while running.
        intent?.getStringExtra("stand_in")?.let { (application as JewelcaseApplication).container.useStandIn(it) }
        val uri = intent?.data ?: return
        if (uri.toString().startsWith(SpotifyAuth.REDIRECT_URI)) {
            (application as JewelcaseApplication).container.spotifyAccount.finish(uri.toString())
        }
    }
}
