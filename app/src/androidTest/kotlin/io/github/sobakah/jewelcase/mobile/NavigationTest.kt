package io.github.sobakah.jewelcase.mobile

import android.app.ActivityManager
import androidx.activity.BackEventCompat
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.playback.PlaybackService
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    /** The navigation bar's item, not a screen title of the same name. */
    private fun tab(label: String) =
        compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    @Test
    fun startsOnTheLibraryAndSwitchesDestinations() {
        compose.onNodeWithTag("screen_Library").assertIsDisplayed()
        tab("Library").assertIsSelected()

        tab("Playlists").performClick()
        compose.onNodeWithTag("screen_Playlists").assertIsDisplayed()
        tab("Playlists").assertIsSelected()

        tab("Search").performClick()
        compose.onNodeWithTag("screen_Search").assertIsDisplayed()
    }

    @Test
    fun backOnAnotherTabGoesToTheLibrary() {
        tab("Search").performClick()
        compose.onNodeWithTag("screen_Search").assertIsDisplayed()
        back()
        compose.onNodeWithTag("screen_Library").assertIsDisplayed()
        tab("Library").assertIsSelected()
    }

    /** From the Playlists' menu (the Library has none without a music folder). */
    private fun openFromTheMenu(item: String) {
        tab("Playlists").performClick()
        compose.onNodeWithContentDescription("More Options").performClick()
        compose.onNodeWithText(item).performClick()
    }

    @Test
    fun aTabKeepsItsPagesAndItsSearch() {
        openFromTheMenu("Listening Statistics")
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        tab("Search").performClick()
        compose.onNodeWithText("Search Your Library and Spotify").performTextInput("moon")

        tab("Playlists").performClick()
        compose.onNodeWithText("Listening Statistics").assertIsDisplayed()
        tab("Search").performClick()
        compose.onNodeWithText("moon").assertIsDisplayed()
    }

    @Test
    fun backAfterTheActivityIsMadeAgainClosesSettingsNotTheSearchBelow() {
        tab("Playlists").performClick()
        compose.onNodeWithContentDescription("Search Playlists").performClick()
        openFromTheMenu("Settings")
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Shuffle Whole Albums").assertExists()
        back()
        compose.onNodeWithText("Shuffle Whole Albums").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close Search").assertIsDisplayed()
    }

    @Test
    fun settingsGoesOnFromWhereTheBackGestureLetGo() {
        openFromTheMenu("Settings")
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        fun left() = compose.onNodeWithText("Shuffle Whole Albums").fetchSemanticsNode().positionInRoot.x
        val atRest = left()
        compose.activityRule.scenario.onActivity {
            val gesture = { progress: Float -> BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT) }
            it.onBackPressedDispatcher.dispatchOnBackStarted(gesture(0f))
            it.onBackPressedDispatcher.dispatchOnBackProgressed(gesture(0.5f))
        }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        val pulled = left()
        assertTrue("it didn't follow the finger: $atRest → $pulled", pulled > atRest)
        back()
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            assertTrue("it jumped back from $pulled to ${left()}", left() >= pulled)
        }
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun backAfterTheActivityIsMadeAgainClosesThePlayerNotThePageBelow() {
        openFromTheMenu("Listening Statistics")
        aSongInTheQueue()
        compose.onNodeWithTag("mini_player").performClick()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("full_player").assertIsDisplayed()
        back()
        compose.onNodeWithTag("full_player").assertDoesNotExist()
        compose.onNodeWithText("Listening Statistics").assertIsDisplayed()
    }

    @Test
    fun aQueueEmptiedInThePlayerDoesntOpenItForTheNextSong() {
        aSongInTheQueue()
        compose.onNodeWithTag("mini_player").performClick()
        noSongInTheQueue()
        aSongInTheQueue()
        compose.onNodeWithTag("mini_player").assertIsDisplayed()
        compose.onNodeWithTag("full_player").assertDoesNotExist()
    }

    private fun back() = compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    private val player get() = (compose.activity.application as JewelcaseApplication).container.player

    /** A Spotify song in the player's queue, not playing. */
    private fun aSongInTheQueue() {
        val song = QueueSong.Stream("spotify:track:x", "Song X", listOf("A"), null, 1_000, null)
        // Until the app is connected to its playback service, nothing is added.
        compose.waitUntil(5_000) {
            compose.runOnUiThread {
                if (player.state.value.queue.isEmpty()) player.addSongsToQueue(listOf(song), null)
                player.state.value.queue.isNotEmpty()
            }
        }
    }

    @After
    fun noSongInTheQueue() = compose.waitUntil(5_000) {
        compose.runOnUiThread {
            player.remove(0)
            player.state.value.queue.isEmpty()
        }
    }

    /** A service that only the app holds ends with it; the next one starts empty and brings the queue back. */
    @Test
    fun comingBackToTheAppLeavesThePlayerOpen() {
        aSongInTheQueue()
        compose.onNodeWithTag("mini_player").performClick()
        compose.onNodeWithTag("full_player").assertIsDisplayed()
        compose.runOnUiThread { player.disconnect() }
        compose.waitUntil(5_000) { !serviceRuns() }
        compose.runOnUiThread { player.connect() }
        // A command says whether anyone took it.
        compose.waitUntil(5_000) { compose.runOnUiThread { player.previous() != null } }
        compose.waitForIdle()
        aSongInTheQueue()
        compose.onNodeWithTag("full_player").assertIsDisplayed()
    }

    @Suppress("DEPRECATION") // Still tells an app about its own services.
    private fun serviceRuns() = compose.activity.getSystemService(ActivityManager::class.java)
        .getRunningServices(Int.MAX_VALUE).any { it.service.className == PlaybackService::class.java.name }
}
