package io.github.sobakah.jewelcase.mobile

import android.app.UiAutomation
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.ui.player.FullPlayer
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The player with the phone turned: the whole cover with the title, and the controls beside it. */
@RunWith(AndroidJUnit4::class)
class LandscapePlayerTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theCoverIsWholeAndTheControlsAreBesideIt() {
        val player = ApplicationProvider.getApplicationContext<JewelcaseApplication>().container.player
        val song = PlayerConnection.Song(0, "track:1@test", "A title", "An artist", "An album", null, 60_000)
        val state = PlayerConnection.State(listOf(song), song, showsPause = true, durationMs = 60_000)
        compose.setContent {
            JewelcaseTheme {
                CompositionLocalProvider(LocalPlayer provides player) {
                    FullPlayer(state, { 0 }, player, onClose = {}, lyricsOpen = false, onLyricsOpen = {})
                }
            }
        }
        val pause = compose.onNodeWithContentDescription("Pause").assertIsDisplayed().getUnclippedBoundsInRoot()
        val cover = compose.onNodeWithTag("player_cover").assertIsDisplayed().getUnclippedBoundsInRoot()
        val close = compose.onNodeWithContentDescription("Close Player").getUnclippedBoundsInRoot()
        assertEquals(cover.width.value, cover.height.value, 1f)
        assertTrue("$cover reaches over $close", cover.top >= close.bottom)
        // The queue's list, at the window's edge, has the title too.
        val titles = compose.onAllNodesWithText("A title").fetchSemanticsNodes().map { it.boundsInRoot }
        val density = compose.density.density
        assertTrue(
            "$titles: none whole below the cover at $cover × $density",
            titles.any { it.top >= cover.bottom.value * density - 1 && it.height >= 24 * density }
        )
        assertTrue("$pause isn't beside $cover", pause.left >= cover.right && pause.top < cover.bottom)
    }

    companion object {
        private val automation get() = InstrumentationRegistry.getInstrumentation().uiAutomation

        @BeforeClass
        @JvmStatic
        fun turn() {
            automation.setRotation(UiAutomation.ROTATION_FREEZE_90)
        }

        @AfterClass
        @JvmStatic
        fun turnBack() {
            automation.setRotation(UiAutomation.ROTATION_FREEZE_0)
        }
    }
}
