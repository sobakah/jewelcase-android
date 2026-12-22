package io.github.sobakah.jewelcase.mobile

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.spotify.SpotifyAlbumScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Spotify's pages without a login: nothing is asked of Spotify, and the page says what's wrong. */
@RunWith(AndroidJUnit4::class)
class SpotifyPagesTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun anAlbumThatCantBeReadSaysWhy() {
        val app = ApplicationProvider.getApplicationContext<JewelcaseApplication>()
        compose.setContent {
            CompositionLocalProvider(LocalPlayer provides app.container.player) {
                SpotifyAlbumScreen("not-kept", open = {}, back = {})
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(
                "Spotify can't be asked right now",
                substring = true
            ).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
