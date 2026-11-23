package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity

/**
 * A scrolling list in a bottom sheet moves the sheet only by a drag that starts with the list
 * at its top, as Google's apps do: what is left of a scroll or fling that reaches the top stays
 * with the list (it moved the sheet down and back, or closed it; the owner's report).
 */
class SheetScroll(private val atTop: () -> Boolean) : NestedScrollConnection {
    internal var startedAtTop = true

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.SideEffect || !startedAtTop) available else Offset.Zero

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        if (startedAtTop && atTop() && consumed == Velocity.Zero) Velocity.Zero else available
}

@Composable
fun rememberSheetScroll(atTop: () -> Boolean): SheetScroll = remember { SheetScroll(atTop) }

/** Before the list's own scrolling modifier (`verticalScroll`, or a lazy list's modifier). */
fun Modifier.sheetScroll(scroll: SheetScroll, atTop: () -> Boolean): Modifier = pointerInput(scroll) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        scroll.startedAtTop = atTop()
    }
}.nestedScroll(scroll)
