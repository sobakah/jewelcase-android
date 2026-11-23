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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.MediaIds
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.rememberSheetScroll
import io.github.sobakah.jewelcase.mobile.ui.components.sheetScroll
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover

/**
 * The queue over the player (DESIGN.md §7.3): the current song, then *Next Up* (songs added
 * with Play Next or Add to Queue) and *Next From: <album>* (the rest), as on the desktop; drag
 * handles move a song within its part (the list scrolls at its edges), a swipe removes it,
 * Clear empties both. Rows are keyed by the queue entry, so a removed or moved row's state
 * never passes to another. `ModalBottomSheet` is still experimental in Material3 1.5.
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

        // A local copy while dragging, so the rows move under the finger before the player knows.
        var rows by remember(state.upNext) { mutableStateOf(state.upNext) }
        var dragged by remember { mutableStateOf<Long?>(null) }
        var offset by remember { mutableFloatStateOf(0f) }
        val listState = rememberLazyListState()
        val edge = with(LocalDensity.current) { EDGE.toPx() }
        val firstUpNextIndex = current.index + 1
        val nextUp = rows.takeWhile { it.nextUp }
        val later = rows.drop(nextUp.size)
        val laterTitle = later.mapTo(HashSet()) { it.album }.singleOrNull()?.let {
            stringResource(R.string.player_next_from, it)
        } ?: stringResource(if (nextUp.isEmpty()) R.string.player_next_up else R.string.player_next_section)
        val nextUpTitle = stringResource(R.string.player_next_up)
        val moveUp = stringResource(R.string.player_move_up)
        val moveDown = stringResource(R.string.player_move_down)
        val removeLabel = stringResource(R.string.player_remove)

        fun drag(uid: Long, dy: Float) {
            offset += dy
            val info = listState.layoutInfo
            val me = info.visibleItemsInfo.firstOrNull { it.key == uid } ?: return
            val part = rows.firstOrNull { it.uid == uid }?.nextUp ?: return
            val center = me.offset + me.size / 2f + offset
            val target = info.visibleItemsInfo.firstOrNull { item ->
                val key = item.key as? Long ?: return@firstOrNull false
                key != uid && center >= item.offset && center <= item.offset + item.size &&
                    rows.firstOrNull { it.uid == key }?.nextUp == part
            }
            if (target != null) {
                val from = rows.indexOfFirst { it.uid == uid }
                val to = rows.indexOfFirst { it.uid == target.key }
                rows = rows.toMutableList().apply { add(to, removeAt(from)) }
                offset += me.offset - target.offset
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            // Near an edge the list scrolls, the row staying under the finger.
            val top = me.offset + offset
            val step = when {
                top + me.size > info.viewportEndOffset - edge -> edge / EDGE_STEPS
                top < info.viewportStartOffset + edge -> -edge / EDGE_STEPS
                else -> 0f
            }
            if (step != 0f) offset += listState.dispatchRawDelta(step)
        }

        fun dropped() {
            val uid = dragged ?: return
            val from = state.upNext.indexOfFirst { it.uid == uid }
            val to = rows.indexOfFirst { it.uid == uid }
            if (from >= 0 && to >= 0 && from != to) player.move(firstUpNextIndex + from, firstUpNextIndex + to)
            dragged = null
            offset = 0f
        }

        val atTop = { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().sheetScroll(rememberSheetScroll(atTop), atTop)
        ) {
            fun section(key: String, title: String, songs: List<PlayerConnection.Song>, clear: Boolean) {
                if (songs.isEmpty()) return
                item(key = key) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp)
                    ) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f).semantics { heading() }
                        )
                        if (clear) {
                            TextButton(onClick = player::clearUpNext) {
                                Text(stringResource(R.string.player_clear))
                            }
                        }
                    }
                }
                items(songs, key = { it.uid }) { song ->
                    val dismiss = rememberSwipeToDismissBoxState()
                    val isDragged = dragged == song.uid
                    SwipeToDismissBox(
                        state = dismiss,
                        backgroundContent = {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer))
                        },
                        onDismiss = { player.remove(song.index) },
                        gesturesEnabled = dragged == null,
                        modifier = Modifier
                            .then(if (isDragged) Modifier else Modifier.animateItem())
                            .zIndex(if (isDragged) 1f else 0f)
                            .graphicsLayer { translationY = if (isDragged) offset else 0f }
                    ) {
                        val handle = Modifier.pointerInput(song.uid) {
                            detectDragGestures(
                                onDragStart = {
                                    dragged = song.uid
                                    offset = 0f
                                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    drag(song.uid, amount.y)
                                },
                                onDragEnd = { dropped() },
                                onDragCancel = {
                                    rows = state.upNext
                                    dragged = null
                                    offset = 0f
                                }
                            )
                        }
                        // TalkBack can't drag or swipe: the same as actions in its menu.
                        val at = rows.indexOfFirst { it.uid == song.uid }
                        val above = rows.getOrNull(at - 1)?.takeIf { it.nextUp == song.nextUp }
                        val below = rows.getOrNull(at + 1)?.takeIf { it.nextUp == song.nextUp }
                        val actions = listOfNotNull(
                            above?.let {
                                CustomAccessibilityAction(moveUp) {
                                    player.move(firstUpNextIndex + at, firstUpNextIndex + at - 1)
                                    true
                                }
                            },
                            below?.let {
                                CustomAccessibilityAction(moveDown) {
                                    player.move(firstUpNextIndex + at, firstUpNextIndex + at + 1)
                                    true
                                }
                            },
                            CustomAccessibilityAction(removeLabel) {
                                player.remove(song.index)
                                true
                            }
                        )
                        Box(
                            Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .semantics { customActions = actions }
                        ) {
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
            section("next-up", nextUpTitle, nextUp, clear = true)
            section("later", laterTitle, later, clear = nextUp.isEmpty())
        }
    }
}

/** How close to the list's edge a dragged row makes it scroll, and by how much of that a move. */
private val EDGE = 56.dp
private const val EDGE_STEPS = 6f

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
                SongMenu(song.ref(), onPlayNext = null, onAddToQueue = null, addSongs = song.queueSong()?.let(::listOf))
                dragHandle?.invoke()
            }
        },
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    ) { Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** A queue song as *Add to Playlist…* takes it: the library file, or the Spotify song with its details. */
fun PlayerConnection.Song.queueSong(): QueueSong? = MediaIds.parse(mediaId)?.trackId?.let(QueueSong::Library)
    ?: MediaIds.streamUri(mediaId)?.let { uri ->
        QueueSong.Stream(uri, title, artist?.split(", ").orEmpty(), album, durationMs, imageUrl)
    }

/** A queue song as its menu sees it: the library file or the Spotify song, its first artist. */
fun PlayerConnection.Song.ref() = SongRef(
    title,
    trackId = MediaIds.parse(mediaId)?.trackId,
    spotifyUri = MediaIds.streamUri(mediaId),
    artist = if (isStream) artist?.substringBefore(", ") else artist
)
