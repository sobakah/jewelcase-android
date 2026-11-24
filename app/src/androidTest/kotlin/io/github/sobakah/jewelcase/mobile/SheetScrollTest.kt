package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.ui.components.rememberSheetScroll
import io.github.sobakah.jewelcase.mobile.ui.components.sheetScroll
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A sheet with a list ([sheetScroll]) closes by a flick down on the list, as by its handle. */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
class SheetScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private var dismissed = false

    private fun showSheet(rows: Int) {
        compose.setContent {
            var shown by remember { mutableStateOf(true) }
            if (shown) {
                ModalBottomSheet(
                    onDismissRequest = {
                        dismissed = true
                        shown = false
                    },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ) {
                    val list = rememberLazyListState()
                    val atTop = { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }
                    LazyColumn(
                        state = list,
                        modifier = Modifier.testTag("list").sheetScroll(rememberSheetScroll(atTop), atTop)
                    ) {
                        items(rows) { Text("Row $it", Modifier.fillMaxWidth().height(56.dp)) }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /** As Details: a scrolling column of selectable text, shorter than the screen. */
    private fun showColumnSheet(selectable: Boolean) {
        compose.setContent {
            var shown by remember { mutableStateOf(true) }
            if (shown) {
                ModalBottomSheet(
                    onDismissRequest = {
                        dismissed = true
                        shown = false
                    },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ) {
                    val scroll = rememberScrollState()
                    val atTop = { scroll.value == 0 }
                    Column(
                        Modifier.testTag("list").sheetScroll(rememberSheetScroll(atTop), atTop).verticalScroll(scroll)
                    ) {
                        val rows = @Composable { repeat(8) { Text("Row $it", Modifier.fillMaxWidth().height(56.dp)) } }
                        if (selectable) SelectionContainer { Column { rows() } } else rows()
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /** A short flick: too short to close by distance, fast enough to close by speed. */
    private fun flickDown() = compose.onNodeWithTag("list").performTouchInput {
        swipeDown(startY = top + 40f, endY = top + 40f + height * 0.2f, durationMillis = 60)
    }

    @Test
    fun aFlickDownOnTheListAtItsTopClosesTheSheet() {
        showSheet(rows = 5)
        flickDown()
        compose.waitForIdle()
        assertTrue("the sheet should close", dismissed)
    }

    @Test
    fun aLongListAtItsTopClosesToo() {
        showSheet(rows = 60)
        flickDown()
        compose.waitForIdle()
        assertTrue("the sheet should close", dismissed)
    }

    @Test
    fun aColumnClosesToo() {
        showColumnSheet(selectable = false)
        flickDown()
        compose.waitForIdle()
        assertTrue("the sheet should close", dismissed)
    }

    @Test
    fun aColumnOfSelectableTextClosesToo() {
        showColumnSheet(selectable = true)
        flickDown()
        compose.waitForIdle()
        assertTrue("the sheet should close", dismissed)
    }

    @Test
    fun aGestureThatScrolledTheListKeepsTheSheetWhenItsFlickReachesTheTop() {
        showSheet(rows = 60)
        // From the top: up a little (the list scrolls), then a flick down without lifting.
        compose.onNodeWithTag("list").performTouchInput {
            down(center)
            repeat(10) {
                advanceEventTime(16)
                moveBy(Offset(0f, -30f))
            }
            repeat(6) {
                advanceEventTime(8)
                moveBy(Offset(0f, 80f))
            }
            up()
        }
        compose.waitForIdle()
        assertFalse("the sheet should stay open", dismissed)
    }

    @Test
    fun aFlickThatScrollsTheListBackToTheTopKeepsTheSheet() {
        showSheet(rows = 60)
        compose.onNodeWithTag("list").performTouchInput { swipeUp(durationMillis = 400) }
        compose.waitForIdle()
        // Scrolled down: a flick down scrolls the list back, and what is left stays with it.
        compose.onNodeWithTag("list").performTouchInput {
            swipeDown(startY = top + 40f, endY = bottom - 40f, durationMillis = 60)
        }
        compose.waitForIdle()
        assertFalse("the sheet should stay open", dismissed)
    }
}
