package io.github.sobakah.jewelcase.mobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.MediaIds
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.SwipeToQueue
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.rememberDragReorder
import io.github.sobakah.jewelcase.mobile.ui.components.rememberSheetScroll
import io.github.sobakah.jewelcase.mobile.ui.components.sheetScroll
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import kotlinx.coroutines.flow.first

/**
 * The queue (DESIGN.md §7.3), in the player's sheet below its top: *Recently Played*, the current
 * song, then *Next Up* (songs added with Play Next or Add to Queue) and *Next From: <album>* (the rest), as
 * on the desktop; drag handles move a song within its part (the list scrolls at its edges), a
 * swipe removes it, Clear empties both. Rows are keyed by the queue entry, so a removed or
 * moved row's state never passes to another. Opened, it shows the last songs of [played] above
 * the current one, and the earlier ones by scrolling up; it stays there as songs change, until
 * it's scrolled.
 */
@Composable
fun QueueList(
    state: PlayerConnection.State,
    player: PlayerConnection,
    /** The songs played lately, oldest first. */
    played: List<PlayerConnection.Song>,
    onClearPlayed: () -> Unit,
    /** The sheet is up, or on its way. */
    open: Boolean,
    modifier: Modifier = Modifier
) {
    val current = state.current ?: return
    Column(modifier) {
        val listState = rememberLazyListState()
        val nowPlaying = if (played.isEmpty()) 0 else played.size + 1
        // The rows move under the finger before the player knows (DragReorder).
        val reorder = rememberDragReorder<PlayerConnection.Song>(
            listState,
            keyOf = { it.uid },
            canSwap = { a, b -> a.nextUp == b.nextUp }
        )
        StayAtNowPlaying(listState, nowPlaying, listOf(current.uid, played.lastOrNull()?.uid), open, reorder.dragging)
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
            if (played.isNotEmpty()) {
                item(key = "played") {
                    SectionTitle(stringResource(R.string.player_recently_played), onClear = onClearPlayed)
                }
                items(played, key = { "played-${it.uid}" }) { song -> PlayedRow(song, player, Modifier.animateItem()) }
            }
            item(key = "now") { SectionTitle(stringResource(R.string.player_now_playing), onClear = null) }
            item(key = "now-${current.uid}") { QueueRow(current) }
            fun section(key: String, title: String, songs: List<PlayerConnection.Song>, clear: Boolean) {
                if (songs.isEmpty()) return
                item(key = key) { SectionTitle(title, onClear = (player::clearUpNext).takeIf { clear }) }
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

/**
 * Keeps the current song (the list's item [nowPlaying]) where the queue opens: the last songs
 * played above it, at most halfway down, as on the desktop. While the sheet is down it's put
 * there at once; while [open], when the [songs] change, unless the list was scrolled or a song
 * was [dragging] in it (which scrolls it at its edges, and would lose its place under the finger).
 */
@Composable
private fun StayAtNowPlaying(
    listState: LazyListState,
    nowPlaying: Int,
    songs: List<Any?>,
    open: Boolean,
    dragging: Boolean
) {
    var scrolled by remember { mutableStateOf(false) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) scrolled = true }
    }
    LaunchedEffect(dragging) { if (dragging) scrolled = true }
    val above = with(LocalDensity.current) { PLAYED_ABOVE.roundToPx() }
    LaunchedEffect(open, nowPlaying, songs) {
        if (!open) scrolled = false
        if (scrolled) return@LaunchedEffect
        val height = snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
        val offset = -minOf(above, height / 2)
        if (open) listState.animateScrollToItem(nowPlaying, offset) else listState.scrollToItem(nowPlaying, offset)
    }
}

/** A part's title in the queue; [onClear]: with *Clear*. */
@Composable
private fun SectionTitle(title: String, onClear: (() -> Unit)?) {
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
        if (onClear != null) TextButton(onClick = onClear) { Text(stringResource(R.string.player_clear)) }
    }
}

/**
 * A song played lately: a tap plays it in the current one's place, the queue going on after it;
 * a swipe adds it to the queue, as in every list of songs.
 */
@Composable
private fun PlayedRow(song: PlayerConnection.Song, player: PlayerConnection, modifier: Modifier) {
    val queueSong = song.queueSong() ?: return
    val add = { player.addSongsToQueue(listOf(queueSong), PLAYED_ORIGIN) }
    SwipeToQueue(add, modifier) {
        Box(Modifier.background(QueueSheetColor())) {
            QueueRow(
                song,
                onPlayNext = { player.playNextSongs(listOf(queueSong), PLAYED_ORIGIN) },
                onAddToQueue = add,
                onClick = { player.playInstead(queueSong, PLAYED_ORIGIN) }
            )
        }
    }
}

/** Where a song played again from *Recently Played* was started ([MediaIds]). */
private const val PLAYED_ORIGIN = "history"

/** Two rows and a half: a row cut off says that there are more above. */
private val PLAYED_ABOVE = 180.dp

@Composable
internal fun QueueRow(
    song: PlayerConnection.Song,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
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
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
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
        QueueSong.Stream(uri, title, artists, album, durationMs, imageUrl)
    }

/** A queue song as its menu sees it: the library file or the Spotify song, its first artist. */
fun PlayerConnection.Song.ref() = SongRef(
    title,
    trackId = MediaIds.parse(mediaId)?.trackId,
    spotifyUri = MediaIds.streamUri(mediaId),
    artist = if (isStream) artists.firstOrNull() else artist,
    album = album,
    durationMs = durationMs
)
