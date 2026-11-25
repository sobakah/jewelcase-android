package io.github.sobakah.jewelcase.mobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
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
import io.github.sobakah.jewelcase.mobile.ui.components.rememberDragReorder
import io.github.sobakah.jewelcase.mobile.ui.components.rememberSheetScroll
import io.github.sobakah.jewelcase.mobile.ui.components.sheetScroll
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover

/**
 * The queue (DESIGN.md §7.3), in the player's sheet below its top: the current song, then
 * *Next Up* (songs added with Play Next or Add to Queue) and *Next From: <album>* (the rest), as
 * on the desktop; drag handles move a song within its part (the list scrolls at its edges), a
 * swipe removes it, Clear empties both. Rows are keyed by the queue entry, so a removed or
 * moved row's state never passes to another.
 */
@Composable
fun QueueList(state: PlayerConnection.State, player: PlayerConnection, modifier: Modifier = Modifier) {
    val current = state.current ?: return
    Column(modifier) {
        Text(
            stringResource(R.string.player_now_playing),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        QueueRow(current)

        val listState = rememberLazyListState()
        // The rows move under the finger before the player knows (DragReorder).
        val reorder = rememberDragReorder<PlayerConnection.Song>(
            listState,
            keyOf = { it.uid },
            canSwap = { a, b -> a.nextUp == b.nextUp }
        )
        val firstUpNextIndex = current.index + 1
        val rows = reorder.rows(state.upNext) { from, to ->
            player.move(firstUpNextIndex + from, firstUpNextIndex + to)
        }
        val nextUp = rows.takeWhile { it.nextUp }
        val later = rows.drop(nextUp.size)
        val laterTitle = later.mapTo(HashSet()) { it.album }.singleOrNull()?.let {
            stringResource(R.string.player_next_from, it)
        } ?: stringResource(if (nextUp.isEmpty()) R.string.player_next_up else R.string.player_next_section)
        val nextUpTitle = stringResource(R.string.player_next_up)
        val moveUp = stringResource(R.string.player_move_up)
        val moveDown = stringResource(R.string.player_move_down)
        val removeLabel = stringResource(R.string.player_remove)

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
                    val isDragged = reorder.isDragged(song.uid)
                    SwipeToDismissBox(
                        state = dismiss,
                        backgroundContent = {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer))
                        },
                        onDismiss = { player.remove(song.index) },
                        gesturesEnabled = !reorder.dragging,
                        modifier = with(reorder) {
                            Modifier.then(if (isDragged) Modifier else Modifier.animateItem()).draggedRow(song.uid)
                        }
                    ) {
                        val handle = with(reorder) { Modifier.dragHandle(song.uid) }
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
                            // The sheet's own colour: it hides the swipe's red behind the row.
                            Modifier.background(QueueSheetColor())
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
            // Clear of the gesture bar at the end.
            item(key = "end") { Spacer(Modifier.navigationBarsPadding()) }
        }
    }
}

@Composable
internal fun QueueRow(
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
                SongMenu(
                    song.ref(),
                    onPlayNext = null,
                    onAddToQueue = null,
                    addSongs = song.queueSong()?.let(::listOf),
                    coverKey = song.coverKey,
                    imageUrl = song.imageUrl
                )
                dragHandle?.invoke()
            }
        },
        // On the sheet's colour, not a darker box of their own (the owner's report).
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    ) { Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** The colour of the player's queue sheet, and so of its rows. */
@Composable
fun QueueSheetColor() = MaterialTheme.colorScheme.surfaceContainerHigh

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
    artist = if (isStream) artist?.substringBefore(", ") else artist,
    album = album,
    durationMs = durationMs
)
