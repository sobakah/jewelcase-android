package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.ui.player.QueueList
import io.github.sobakah.jewelcase.mobile.ui.player.QueueSheetColor
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** *Recently Played* in the queue: the last songs show above the current one, the others by scrolling up. */
@RunWith(AndroidJUnit4::class)
class RecentlyPlayedTest {
    @get:Rule
    val compose = createComposeRule()

    private fun song(title: String, uid: Long, index: Int = -1) =
        PlayerConnection.Song(index, "track:$uid@test", title, "Artist", "Album", null, 60_000, uid = uid)

    private fun state(current: Int) = (0 until 40).map { song("Queued $it", 100L + it, it) }.let { queue ->
        PlayerConnection.State(queue, queue[current], upNext = queue.drop(current + 1))
    }

    private var played by mutableStateOf((1L..30L).map { song("Played $it", it) })
    private var state by mutableStateOf(state(0))
    private var open by mutableStateOf(false)

    private fun show() {
        val player = ApplicationProvider.getApplicationContext<JewelcaseApplication>().container.player
        compose.setContent {
            JewelcaseTheme {
                QueueList(
                    state,
                    player,
                    played,
                    onClearPlayed = { played = emptyList() },
                    open = open,
                    modifier = Modifier.testTag("queue").height(600.dp).background(QueueSheetColor())
                )
            }
        }
    }

    /** A slow drag of 200 dp: no fling carries it further. */
    private fun scrollUp() {
        compose.onNodeWithTag("queue").performTouchInput {
            swipeDown(startY = 300.dp.toPx(), endY = 500.dp.toPx(), durationMillis = 2_000)
        }
        compose.waitForIdle()
    }

    private fun top(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().top.value

    @Test
    fun theLastSongsAreAboveTheCurrentOneAndTheRestFurtherUp() {
        show()
        open = true
        compose.onNodeWithText("Played 30").assertIsDisplayed()
        compose.onNodeWithText("Played 29").assertIsDisplayed()
        compose.onNodeWithText("Queued 0").assertIsDisplayed()
        compose.onNodeWithText("Queued 1").assertIsDisplayed()
        compose.onNodeWithText("Played 20").assertDoesNotExist()
        assertTrue(top("Played 29") < top("Played 30") && top("Played 30") < top("Queued 0"))
        scrollUp()
        assertTrue("it didn't scroll up", top("Played 27") > 0)
    }

    @Test
    fun itFollowsTheSongUnlessItWasScrolled() {
        show()
        open = true
        compose.waitForIdle()
        val at = top("Queued 0")
        played = played.drop(1) + song("Queued 0", 31)
        state = state(1)
        compose.waitForIdle()
        assertEquals(at, top("Queued 1"), 1f)

        scrollUp()
        val scrolled = top("Played 27")
        played = played.drop(1) + song("Queued 1", 32)
        state = state(2)
        compose.waitForIdle()
        assertEquals(scrolled, top("Played 27"), 1f)

        // Closed and opened again, it's back at the current song.
        open = false
        compose.waitForIdle()
        open = true
        compose.waitForIdle()
        assertEquals(at, top("Queued 2"), 1f)
    }

    /** The list scrolled away under the finger, and the song landed elsewhere. */
    @Test
    fun aSongBeingDraggedKeepsTheListWhereItIs() {
        show()
        open = true
        compose.waitForIdle()
        val handle = compose.onAllNodesWithContentDescription("Reorder", useUnmergedTree = true)[1]
        handle.performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, 10.dp.toPx())) }
        }
        compose.waitForIdle()
        val at = top("Played 30")
        played = played.drop(1) + song("Queued 0", 31)
        state = state(1)
        compose.waitForIdle()
        assertEquals(at, top("Played 30"), 1f)
        handle.performTouchInput { cancel() }
    }

    @Test
    fun withoutAnyTheCurrentSongIsAtTheTop() {
        played = emptyList()
        show()
        open = true
        compose.onNodeWithText("Recently Played").assertDoesNotExist()
        assertTrue(top("Queued 0") < 100)
    }
}
