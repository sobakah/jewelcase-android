package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp

/**
 * A scrolling list in a bottom sheet moves the sheet only by a drag that starts with the list
 * at its top, as Google's apps do: what is left of a scroll or fling that reaches the top stays
 * with the list (it moved the sheet down and back, or closed it; the owner's report). A flick
 * down that starts at the top goes to the sheet, which closes: the fling's steps aren't taken
 * here, so the list's fling stops at once and its speed is left for the sheet (taking them made
 * the fling look used up, and the sheet sprang back; the owner's report).
 */
class SheetScroll(private val atTop: () -> Boolean) : NestedScrollConnection {
    internal var startedAtTop = true

    /** The list moved in this gesture (its fling included): what is left of it stays with the list. */
    internal var scrolled = false

    /**
     * A flick down from the top that never moved the list, which belongs to the sheet; one that
     * scrolled the list and came back to the top doesn't (a code review's find).
     */
    private fun pullsTheSheet(downwards: Float) = startedAtTop && !scrolled && downwards > 0f && atTop()

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = when {
        consumed.y != 0f -> {
            scrolled = true
            if (source == NestedScrollSource.SideEffect || !startedAtTop) available else Offset.Zero
        }

        !startedAtTop -> available

        source == NestedScrollSource.SideEffect && !pullsTheSheet(available.y) -> available

        else -> Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        if (pullsTheSheet(available.y) || (startedAtTop && !scrolled && atTop() && consumed == Velocity.Zero)) {
            Velocity.Zero
        } else {
            available
        }
}

@Composable
fun rememberSheetScroll(atTop: () -> Boolean): SheetScroll = remember { SheetScroll(atTop) }

/** Before the list's own scrolling modifier (`verticalScroll`, or a lazy list's modifier). */
fun Modifier.sheetScroll(scroll: SheetScroll, atTop: () -> Boolean): Modifier = pointerInput(scroll) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        scroll.startedAtTop = atTop()
        scroll.scrolled = false
    }
}.nestedScroll(scroll)

/** A bottom sheet at its full height whose content scrolls ([SheetScroll]); [bottom]: the space below it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScrollingSheet(onDismiss: () -> Unit, bottom: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        val scroll = rememberScrollState()
        val atTop = { scroll.value == 0 }
        Column(
            Modifier.sheetScroll(rememberSheetScroll(atTop), atTop)
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(bottom = bottom),
            content = content
        )
    }
}
