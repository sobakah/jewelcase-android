package io.github.sobakah.jewelcase.mobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.MediaIds
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover

/**
 * The queue over the player (DESIGN.md §7.3): the current song, then Next Up with drag handles
 * and swipe to remove, and Clear; Spotify songs with Spotify's icon. Shuffle reorders the queue
 * itself (MixedQueue), so dragging works while shuffled too. `ModalBottomSheet` is still
 * experimental in Material3 1.5.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(state: PlayerConnection.State, player: PlayerConnection, onDismiss: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        val current = state.current ?: return@ModalBottomSheet
        Text(
            stringResource(R.string.player_now_playing),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        QueueRow(current)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp)
        ) {
            Text(
                stringResource(R.string.player_next_up),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            if (state.upNext.isNotEmpty()) {
                TextButton(onClick = player::clearUpNext) { Text(stringResource(R.string.player_clear)) }
            }
        }

        // A local copy while dragging, so the rows move under the finger before the player knows.
        var rows by remember(state.upNext) { mutableStateOf(state.upNext) }
        var dragged by remember { mutableStateOf<Int?>(null) }
        var draggedFrom by remember { mutableIntStateOf(0) }
        var offset by remember { mutableFloatStateOf(0f) }
        val listState = rememberLazyListState()
        val firstUpNextIndex = (state.current.index) + 1

        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
            itemsIndexed(rows, key = { _, song -> song.index }) { position, song ->
                val dismiss = rememberSwipeToDismissBoxState()
                val isDragged = dragged == position
                SwipeToDismissBox(
                    state = dismiss,
                    backgroundContent = {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer))
                    },
                    onDismiss = { player.remove(song.index) },
                    gesturesEnabled = dragged == null,
                    modifier = Modifier
                        .zIndex(if (isDragged) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragged) offset else 0f }
                ) {
                    val handle: Modifier = Modifier.pointerInput(song.index) {
                        detectDragGestures(
                            onDragStart = {
                                dragged = rows.indexOfFirst { it.index == song.index }
                                draggedFrom = dragged ?: 0
                                offset = 0f
                                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                offset += amount.y
                                val at = dragged ?: return@detectDragGestures
                                val height = listState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { it.key == song.index }?.size?.toFloat()
                                    ?: return@detectDragGestures
                                val target = when {
                                    offset > height / 2 && at < rows.lastIndex -> at + 1
                                    offset < -height / 2 && at > 0 -> at - 1
                                    else -> at
                                }
                                if (target != at) {
                                    rows = rows.toMutableList().apply { add(target, removeAt(at)) }
                                    offset -= (target - at) * height
                                    dragged = target
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                }
                            },
                            onDragEnd = {
                                val to = dragged
                                if (to != null && to != draggedFrom) {
                                    player.move(firstUpNextIndex + draggedFrom, firstUpNextIndex + to)
                                }
                                dragged = null
                                offset = 0f
                            },
                            onDragCancel = {
                                rows = state.upNext
                                dragged = null
                                offset = 0f
                            }
                        )
                    }
                    Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                        QueueRow(
                            song,
                            dragHandle = {
                                Icon(
                                    painterResource(R.drawable.ic_drag_handle),
                                    stringResource(R.string.player_reorder),
                                    modifier = handle.padding(start = 4.dp).size(24.dp)
                                )
                            },
                            onClick = { player.skipTo(song.index) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueRow(
    song: PlayerConnection.Song,
    dragHandle: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    ListItem(
        leadingContent = {
            Cover(song.coverKey, RoundedCornerShape(8.dp), Modifier.size(44.dp), imageUrl = song.imageUrl)
        },
        supportingContent = song.artist?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (song.isStream) SourceBadge(Source.Spotify(pinned = false))
                Text(formatDuration(song.durationMs), style = MaterialTheme.typography.labelMedium)
                SongMenu(song.ref(), onPlayNext = null, onAddToQueue = null)
                dragHandle?.invoke()
            }
        },
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    ) { Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** A queue song as its menu sees it: the library file or the Spotify song, its first artist. */
fun PlayerConnection.Song.ref() = SongRef(
    title,
    trackId = MediaIds.parse(mediaId)?.trackId,
    spotifyUri = MediaIds.streamUri(mediaId),
    artist = if (isStream) artist?.substringBefore(", ") else artist
)
