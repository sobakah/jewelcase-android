package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * Rows of a `LazyColumn` moved by a drag handle (the queue's, a playlist's): while a row is
 * dragged a copy of the rows moves under the finger, nothing saved yet; the list scrolls at its
 * edges with the row staying under the finger; the drop reports the move once. Rows are keyed as
 * the list's items are; [canSwap] keeps a row within its part (the queue's Next Up). TalkBack
 * can't drag: each screen gives Move Up / Move Down as actions too.
 */
class DragReorder<T>(
    private val listState: LazyListState,
    private val haptics: HapticFeedback,
    private val edge: Float,
    private val keyOf: (T) -> Any,
    private val canSwap: (T, T) -> Boolean
) {
    private var copy by mutableStateOf<List<T>?>(null)
    private var draggedKey by mutableStateOf<Any?>(null)
    private var offset by mutableFloatStateOf(0f)

    // The latest of what the screen gave, for the handles' gestures (made once per row). Plain
    // fields: written in composition, read only by gestures.
    private var source: List<T> = emptyList()
    private var moved: (from: Int, to: Int) -> Unit = { _, _ -> }

    // After a drop, the moved order until the source's next list (saving it takes a moment; the
    // row would jump back meanwhile).
    private var dropped: List<T>? = null
    private var droppedFrom: List<T>? = null

    /**
     * The rows to show: [source]'s, or the moved copy while a row is dragged. A drop calls
     * [moved] with the row's index in [source] before and after.
     */
    fun rows(source: List<T>, moved: (from: Int, to: Int) -> Unit): List<T> {
        this.source = source
        this.moved = moved
        copy?.let { return it }
        // A new list from the screen (not just the same one again): the move is saved.
        if (dropped != null && source.map(keyOf) != droppedFrom?.map(keyOf)) dropped = null
        return dropped ?: source
    }

    val dragging: Boolean get() = draggedKey != null

    fun isDragged(key: Any) = draggedKey == key

    private fun start(key: Any) {
        copy = source
        draggedKey = key
        offset = 0f
        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }

    private fun drag(dy: Float) {
        val key = draggedKey ?: return
        val rows = copy ?: return
        offset += dy
        val info = listState.layoutInfo
        val me = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        val mine = rows.firstOrNull { keyOf(it) == key } ?: return
        val center = me.offset + me.size / 2f + offset
        val target = info.visibleItemsInfo.firstOrNull { item ->
            if (item.key == key || center < item.offset || center > item.offset + item.size) return@firstOrNull false
            val other = rows.firstOrNull { keyOf(it) == item.key } ?: return@firstOrNull false
            canSwap(mine, other)
        }
        if (target != null) {
            val from = rows.indexOfFirst { keyOf(it) == key }
            val to = rows.indexOfFirst { keyOf(it) == target.key }
            copy = rows.toMutableList().apply { add(to, removeAt(from)) }
            offset += me.offset - target.offset
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
        // Near an edge the list scrolls, the row staying under the finger.
        val step = edgeStep(me.offset + offset, me.size, info, edge)
        if (step != 0f) offset += listState.dispatchRawDelta(step)
    }

    private fun drop() {
        val key = draggedKey ?: return
        val move = copy?.let { moveIn(source, it, key, keyOf) }
        if (move != null) {
            dropped = copy
            droppedFrom = source
        }
        copy = null
        draggedKey = null
        offset = 0f
        move?.let { (from, to) -> moved(from, to) }
    }

    private fun cancel() {
        copy = null
        draggedKey = null
        offset = 0f
    }

    /** On a row: the dragged one floats above the others and follows the finger. */
    fun Modifier.draggedRow(key: Any): Modifier =
        if (draggedKey == key) zIndex(1f).graphicsLayer { translationY = offset } else this

    /** On a row's handle: the drag starts there. */
    fun Modifier.dragHandle(key: Any): Modifier = pointerInput(key) {
        detectDragGestures(
            onDragStart = { start(key) },
            onDrag = { change, amount ->
                change.consume()
                drag(amount.y)
            },
            onDragEnd = { drop() },
            onDragCancel = { cancel() }
        )
    }

    companion object {
        /**
         * The drop of row [key] as a move in [source], the screen's list now (it may have
         * changed during the drag: a song ended in the queue): from its place there to after the
         * row it was dropped after in [moved] (the dragged copy). Null: nothing to do.
         */
        fun <T> moveIn(source: List<T>, moved: List<T>, key: Any, keyOf: (T) -> Any): Pair<Int, Int>? {
            val from = source.indexOfFirst { keyOf(it) == key }
            val at = moved.indexOfFirst { keyOf(it) == key }
            if (from < 0 || at < 0) return null
            val rest = source.filter { keyOf(it) != key }
            val to = if (at == 0) {
                0
            } else {
                val after = keyOf(moved[at - 1])
                rest.indexOfFirst { keyOf(it) == after }.takeIf { it >= 0 }?.plus(1) ?: return null
            }
            return (from to to).takeIf { from != to }
        }
    }
}

/** A [DragReorder] for [listState]'s rows (keyed by [keyOf], as the list's items are). */
@Composable
fun <T> rememberDragReorder(
    listState: LazyListState,
    keyOf: (T) -> Any,
    canSwap: (T, T) -> Boolean = { _, _ -> true }
): DragReorder<T> {
    val haptics = LocalHapticFeedback.current
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    return remember(listState) { DragReorder(listState, haptics, edge, keyOf, canSwap) }
}

/**
 * How far the list scrolls for a dragged row at [top] (of [size]) near an edge: the edges are
 * the list's visible part, inside its content padding (a cover page's list starts behind its
 * bar, DiscSheen's CoverPageLayout).
 */
internal fun edgeStep(top: Float, size: Int, info: LazyListLayoutInfo, edge: Float): Float = edgeStep(
    top,
    size,
    info.viewportStartOffset + info.beforeContentPadding,
    info.viewportEndOffset - info.afterContentPadding,
    edge
)

private fun edgeStep(top: Float, size: Int, start: Int, end: Int, edge: Float): Float = when {
    top + size > end - edge -> edge / EDGE_STEPS
    top < start + edge -> -edge / EDGE_STEPS
    else -> 0f
}

/** A drag near an edge scrolls by an edge's height in this many steps. */
private const val EDGE_STEPS = 6f
