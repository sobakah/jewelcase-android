package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.ui.SelectionBar
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.rememberSongSelection
import io.github.sobakah.jewelcase.mobile.ui.songClicks
import io.github.sobakah.jewelcase.mobile.ui.songRowColors
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The song rows' choosing (the owner, 2026-11-25): a long press chooses a song and the bar
 * acts on all chosen; a tap then chooses or drops one, else plays. And a song's ⋮ is a sheet
 * with its three large actions.
 */
@RunWith(AndroidJUnit4::class)
class SongSelectionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aLongPressChoosesAndTheBarActsOnAllChosen() {
        val played = mutableListOf<Int>()
        val queued = mutableListOf<List<Int>>()
        compose.setContent {
            JewelcaseTheme {
                val selection = rememberSongSelection<Int>()
                Column {
                    if (selection.active) {
                        SelectionBar(
                            selection.keys.size,
                            onClose = selection::clear,
                            onPlayNext = null,
                            onAddToQueue = { queued += selection.keys.sorted() },
                            onAddToPlaylist = null
                        )
                    }
                    for (i in 1..3) {
                        ListItem(
                            colors = songRowColors(i in selection.keys),
                            modifier = Modifier.songClicks(selection, i) { played += i }
                        ) { Text("Song $i") }
                    }
                }
            }
        }
        compose.onNodeWithText("Song 1").performClick()
        assertEquals(listOf(1), played)

        compose.onNodeWithText("Song 2").performTouchInput { longClick() }
        compose.onNodeWithText("1 Selected").assertExists()
        compose.onNodeWithText("Song 2").assertIsSelected()
        // While choosing, a tap chooses instead of playing.
        compose.onNodeWithText("Song 3").performClick()
        compose.onNodeWithText("2 Selected").assertExists()
        assertEquals(listOf(1), played)

        compose.onNodeWithContentDescription("Add to Queue").performClick()
        assertEquals(listOf(listOf(2, 3)), queued)
        // An action ends the choosing; a tap plays again.
        compose.onNodeWithText("Song 2").assertIsNotSelected()
        compose.onNodeWithText("Song 3").performClick()
        assertEquals(listOf(1, 3), played)
    }

    @Test
    fun theMenuIsASheetWithTheThreeLargeActions() {
        var queued = 0
        compose.setContent {
            JewelcaseTheme {
                SongMenu(SongRef("A Song", artist = "An Artist"), onPlayNext = {}, onAddToQueue = { queued++ })
            }
        }
        compose.onNodeWithContentDescription("More Options").performClick()
        compose.onNodeWithText("A Song").assertExists()
        compose.onNodeWithText("Play Next").assertExists()
        compose.onNodeWithText("Copy Title").assertExists()
        compose.onNodeWithText("Add to Queue").performClick()
        assertEquals(1, queued)
        // The sheet closed with it.
        compose.onNodeWithText("Copy Title").assertDoesNotExist()
    }
}
