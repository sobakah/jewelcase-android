package io.github.sobakah.jewelcase.mobile.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import kotlinx.coroutines.launch

/**
 * A song's ⋮ (the owner, 2026-11-25: the dropdown had grown to 13 entries for a Spotify song
 * in a playlist): a sheet with the song on top, Play Next, Add to Queue and Add to Playlist as
 * large buttons, then short groups: where to go and what to see, where it plays from, and the
 * playlist's own action. Everything is offered only where it applies. The same everywhere a
 * song has a ⋮ (rows, the queue, the player).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongMenu(
    song: SongRef,
    onPlayNext: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?,
    showAlbum: Boolean = true,
    onUseLibraryFile: (() -> Unit)? = null,
    alwaysStream: Boolean = false,
    onAlwaysStream: (() -> Unit)? = null,
    onOpenInSpotify: (() -> Unit)? = null,
    /** What *Add to Playlist…* adds: a library song by default; a Spotify song's caller says (its details). */
    addSongs: List<QueueSong>? = song.trackId?.let { listOf(QueueSong.Library(it)) },
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onDetails: (() -> Unit)? = null,
    /** The sheet's head: the song's cover and where it plays from. */
    coverKey: String? = null,
    imageUrl: String? = null,
    source: Source? = null
) {
    var open by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options))
    }
    if (!open) return
    val actions = LocalSongActions.current
    val copy = rememberCopy()
    val close = { open = false }
    fun run(action: () -> Unit): () -> Unit = {
        open = false
        action()
    }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            // The song.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)
            ) {
                Cover(
                    coverKey,
                    RoundedCornerShape(12.dp),
                    Modifier.size(56.dp),
                    imageUrl = imageUrl,
                    placeholder = R.drawable.ic_album
                )
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text(
                        song.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val line = listOfNotNull(song.artist, song.album).joinToString(" · ")
                    if (line.isNotEmpty()) {
                        Text(
                            line,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                source?.let { SourceBadge(it) }
            }
            // The three a song is most often given to.
            // The owner's order: Add to Playlist, Add to Queue, Play Next.
            val quick = listOfNotNull(
                addSongs?.let { songs ->
                    actions?.let { act ->
                        Triple(R.drawable.ic_playlist_add, R.string.menu_add_to_playlist, { act.addToPlaylist(songs) })
                    }
                },
                onAddToQueue?.let { Triple(R.drawable.ic_add_to_queue, R.string.menu_add_to_queue, it) },
                onPlayNext?.let { Triple(R.drawable.ic_queue_play_next, R.string.menu_play_next, it) }
            )
            if (quick.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                        .height(IntrinsicSize.Min)
                ) {
                    quick.forEach { (icon, label, action) ->
                        QuickAction(icon, stringResource(label), Modifier.weight(1f), run(action))
                    }
                }
            }
            val goTo = listOfNotNull(
                actions?.takeIf { showAlbum && it.links.hasAlbum(song) }?.let {
                    Triple(R.drawable.ic_album, R.string.menu_show_album) { it.goToAlbum(song) }
                },
                actions?.takeIf { it.links.hasArtist(song) }?.let {
                    Triple(R.drawable.ic_person, R.string.menu_go_to_artist) { it.goToArtist(song) }
                },
                (
                    onDetails
                        ?: actions?.takeIf {
                            song.trackId != null || song.spotifyUri != null
                        }?.let { { it.showDetails(song) } }
                    )
                    ?.let { Triple(R.drawable.ic_info, R.string.menu_details, it) },
                Triple(R.drawable.ic_content_copy, R.string.menu_copy_title) { copy(song.title) }
            )
            Group(goTo.map { (icon, label, action) -> Entry(icon, label, run(action)) })
            // Where it plays from (Spotify songs).
            val from = listOfNotNull(
                onUseLibraryFile?.let { Entry(R.drawable.ic_library_music, R.string.menu_use_library_file, run(it)) },
                onAlwaysStream?.let {
                    Entry(R.drawable.ic_spotify, R.string.menu_always_stream, run(it), checked = alwaysStream)
                },
                onOpenInSpotify?.let { Entry(R.drawable.ic_open_in_new, R.string.menu_open_in_spotify, run(it)) }
            )
            Group(from)
            Group(
                listOfNotNull(
                    onRemoveFromPlaylist?.let {
                        Entry(R.drawable.ic_playlist_remove, R.string.menu_remove_from_playlist, run(it))
                    }
                )
            )
        }
    }
}

private class Entry(val icon: Int, val label: Int, val action: () -> Unit, val checked: Boolean? = null)

/** A group of the sheet's entries, a line above it. */
@Composable
private fun Group(entries: List<Entry>) {
    if (entries.isEmpty()) return
    HorizontalDivider(Modifier.padding(vertical = 4.dp, horizontal = 24.dp))
    entries.forEach { entry ->
        ListItem(
            leadingContent = { Icon(painterResource(entry.icon), contentDescription = null) },
            trailingContent = entry.checked?.let { checked -> { Switch(checked = checked, onCheckedChange = null) } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = if (entry.checked != null) {
                Modifier.clickable(role = Role.Switch, onClick = entry.action)
            } else {
                Modifier.clickable(onClick = entry.action)
            }
        ) { Text(stringResource(entry.label)) }
    }
}

/** One of the sheet's large buttons: a symbol over its name, on the tonal container. */
@Composable
internal fun QuickAction(icon: Int, label: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.fillMaxHeight().heightIn(min = 84.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
        ) {
            Icon(painterResource(icon), contentDescription = null)
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/**
 * A song row that a swipe to the right adds to the queue (the owner: queueing more within
 * reach): the row follows the finger over the queue symbol and springs back; a tick and a note
 * say it was added. [onAddToQueue] `null`: no swipe (a song that can't play).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeToQueue(onAddToQueue: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (onAddToQueue == null) {
        Box(modifier) { content() }
        return
    }
    val state = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val added = stringResource(R.string.song_added_to_queue)
    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        enableDismissFromEndToStart = false,
        backgroundContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxSize().background(
                    MaterialTheme.colorScheme.secondaryContainer
                ).padding(horizontal = 24.dp)
            ) {
                Icon(
                    painterResource(R.drawable.ic_add_to_queue),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    stringResource(R.string.menu_add_to_queue),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }
        },
        onDismiss = { value ->
            if (value == SwipeToDismissBoxValue.StartToEnd) {
                onAddToQueue()
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                Toast.makeText(context, added, Toast.LENGTH_SHORT).show()
            }
            scope.launch { state.reset() }
        }
    ) { content() }
}

/**
 * Songs chosen with a long press (the owner: as well as the sheet, several songs at once): the
 * chosen keys in the list's order of choosing. While any are chosen, a tap chooses or drops a
 * song, the page's bar becomes the [SelectionBar], and Back drops them all.
 */
@Stable
class SongSelection<K> {
    val keys = mutableStateListOf<K>()
    val active get() = keys.isNotEmpty()

    fun toggle(key: K) {
        if (!keys.remove(key)) keys += key
    }

    fun clear() = keys.clear()
}

@Composable
fun <K> rememberSongSelection(): SongSelection<K> {
    val selection = remember { SongSelection<K>() }
    BackHandler(enabled = selection.active) { selection.clear() }
    return selection
}

/**
 * A song row's clicks with choosing: a long press chooses it (and starts choosing), a tap then
 * chooses or drops it; otherwise a tap is [onClick]. Chosen rows take [songRowColors].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <K> Modifier.songClicks(
    selection: SongSelection<K>?,
    key: K,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier {
    if (selection == null) return this.clickable(enabled = enabled, onClick = onClick)
    val haptics = LocalHapticFeedback.current
    val chosen = key in selection.keys
    val label = stringResource(R.string.song_select)
    return this
        .semantics { selected = chosen }
        .combinedClickable(
            enabled = enabled || selection.active,
            onLongClickLabel = label,
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                selection.toggle(key)
            },
            onClick = { if (selection.active) selection.toggle(key) else onClick() }
        )
}

/** A song row's colours: a chosen one on the secondary container. */
@Composable
fun songRowColors(chosen: Boolean): ListItemColors = ListItemDefaults.colors(
    containerColor = if (chosen) MaterialTheme.colorScheme.secondaryContainer else ListItemDefaults.containerColor
)

/** The check over a chosen song's cover. */
@Composable
fun ChosenMark(chosen: Boolean, content: @Composable () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        content()
        if (chosen) {
            Box(
                Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * The page's bar while songs are chosen: how many, and what can be done with them all (Play
 * Next, Add to Queue, Add to Playlist, and Remove in a playlist that can be changed). Close
 * drops the choice; each action does too.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionBar(
    count: Int,
    onClose: () -> Unit,
    onPlayNext: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?,
    onAddToPlaylist: (() -> Unit)?,
    onRemove: (() -> Unit)? = null
) {
    TopAppBar(
        title = { Text(pluralStringResource(R.plurals.songs_selected, count, count)) },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.selection_close))
            }
        },
        actions = {
            fun act(action: () -> Unit): () -> Unit = {
                action()
                onClose()
            }
            // As the sheet: Add to Playlist, Add to Queue, Play Next.
            onAddToPlaylist?.let {
                IconButton(onClick = act(it)) {
                    Icon(painterResource(R.drawable.ic_playlist_add), stringResource(R.string.menu_add_to_playlist))
                }
            }
            onAddToQueue?.let {
                IconButton(onClick = act(it)) {
                    Icon(painterResource(R.drawable.ic_add_to_queue), stringResource(R.string.menu_add_to_queue))
                }
            }
            onPlayNext?.let {
                IconButton(onClick = act(it)) {
                    Icon(painterResource(R.drawable.ic_queue_play_next), stringResource(R.string.menu_play_next))
                }
            }
            onRemove?.let {
                IconButton(onClick = act(it)) {
                    Icon(
                        painterResource(R.drawable.ic_playlist_remove),
                        stringResource(R.string.menu_remove_from_playlist)
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    )
}
