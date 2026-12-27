package io.github.sobakah.jewelcase.mobile

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.ui.player.FullPlayer
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.player.MiniPlayer
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Both players say that Spotify hasn't the song playing yet, and stop saying so once it has. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class WaitingForSpotifyTest {
    @get:Rule
    val compose = createComposeRule()

    private val song = PlayerConnection.Song(
        0,
        "stream:spotify:track:x@test",
        "A title",
        "An artist",
        "An album",
        null,
        60_000,
        isStream = true
    )
    private var state by mutableStateOf(
        PlayerConnection.State(listOf(song), song, showsPause = true, waiting = true, durationMs = 60_000)
    )

    @Test
    fun theMiniPlayerSaysSoInTheArtistsPlace() {
        compose.setContent { JewelcaseTheme { MiniPlayer(state, { 0 }, {}, {}, {}) } }
        saysSoUntilItPlays()
        compose.onNodeWithText("An artist").assertIsDisplayed()
    }

    @Test
    fun thePlayerSaysSoAboveTheSeekBar() {
        val player = ApplicationProvider.getApplicationContext<JewelcaseApplication>().container.player
        compose.setContent {
            JewelcaseTheme {
                CompositionLocalProvider(LocalPlayer provides player) {
                    FullPlayer(state, { 0 }, player, onClose = {}, lyricsOpen = false, onLyricsOpen = {})
                }
            }
        }
        saysSoUntilItPlays()
    }

    private fun saysSoUntilItPlays() {
        compose.waitUntilAtLeastOneExists(hasText(WAITING), 5_000)
        compose.onNodeWithText(WAITING).assertIsDisplayed()
        state = state.copy(waiting = false, isPlaying = true)
        compose.waitUntilDoesNotExist(hasText(WAITING), 5_000)
    }

    private companion object {
        const val WAITING = "Waiting for Spotify…"
    }
}
