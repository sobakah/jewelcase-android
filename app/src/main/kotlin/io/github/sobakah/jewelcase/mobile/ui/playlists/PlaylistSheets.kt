package io.github.sobakah.jewelcase.mobile.ui.playlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.core.searchTitle
import io.github.sobakah.jewelcase.mobile.library.db.MatchDecisionEntity
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.rememberSheetScroll
import io.github.sobakah.jewelcase.mobile.ui.components.sheetScroll
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover

/**
 * The *Likely* matches of a playlist (DESIGN.md §5.4): each Spotify song with the library song
 * it's probably the same as, *Play From Library* or *Keep Streaming*. Answers are kept. Closes
 * by itself when nothing is left to answer. `ModalBottomSheet` is still experimental.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LikelySheet(
    songs: List<PlaylistSong>,
    onLibrary: (PlaylistSong) -> Unit,
    onStream: (PlaylistSong) -> Unit,
    onDismiss: () -> Unit
) {
    LaunchedEffect(songs.isEmpty()) { if (songs.isEmpty()) onDismiss() }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.likely_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        Text(
            stringResource(R.string.likely_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        )
        val list = rememberLazyListState()
        val atTop = { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }
        LazyColumn(state = list, modifier = Modifier.sheetScroll(rememberSheetScroll(atTop), atTop)) {
            items(songs, key = { it.row.uri }) { song ->
                val row = song.row
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(
                        stringResource(R.string.likely_on_spotify),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                    SongLine(
                        null,
                        row.imageUrl,
                        row.title,
                        listOf(row.artists.joinToString(", "), row.album).filterNotNull().joinToString(" · "),
                        row.durationMs,
                        null
                    )
                    Text(
                        stringResource(R.string.likely_in_library),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                    SongLine(
                        row.trackCoverKey,
                        null,
                        row.trackTitle.orEmpty(),
                        listOfNotNull(row.trackArtist, row.trackAlbum).joinToString(" · "),
                        row.trackDurationMs ?: 0,
                        row.trackFormat
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.align(Alignment.End).padding(horizontal = 16.dp)
                    ) {
                        TextButton(onClick = {
                            onStream(song)
                        }) { Text(stringResource(R.string.likely_keep_streaming)) }
                        FilledTonalButton(onClick = { onLibrary(song) }) {
                            Text(stringResource(R.string.likely_play_from_library))
                        }
                    }
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

/**
 * *Use Library File…* (DESIGN.md §5.4): the library songs found by a search that starts with
 * the Spotify song's title; tapping one plays it for that song from now on. *Use Automatic
 * Match* forgets the choice.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChooseFileSheet(song: PlaylistSong, onChoose: (Long) -> Unit, onAutomatic: () -> Unit, onDismiss: () -> Unit) {
    val dao = (LocalContext.current.applicationContext as JewelcaseApplication).container.spotifyDao
    // The chosen file's title when there is one (it's what's being changed), else Spotify's.
    val chosenTitle = song.row.trackTitle.takeIf { song.row.decision == MatchDecisionEntity.LIBRARY }
    var query by rememberSaveable(song.row.uri) { mutableStateOf(searchTitle(chosenTitle ?: song.row.title)) }
    val results by remember(query) { dao.searchSongs(query.trim()) }.collectAsStateWithLifecycle(emptyList())
    val chosen = song.row.trackId.takeIf { song.row.decision == MatchDecisionEntity.LIBRARY }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.choose_file_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        Text(
            stringResource(R.string.choose_file_for, song.row.title, song.row.artists.joinToString(", ")),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            label = { Text(stringResource(R.string.choose_file_search)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        )
        if (song.row.decision != null) {
            TextButton(onClick = onAutomatic, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.choose_file_automatic))
            }
        }
        val list = rememberLazyListState()
        val atTop = { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }
        LazyColumn(state = list, modifier = Modifier.sheetScroll(rememberSheetScroll(atTop), atTop)) {
            items(results, key = { it.id }) { choice ->
                SongLine(
                    choice.coverKey,
                    null,
                    choice.title.orEmpty(),
                    listOfNotNull(choice.artist, choice.albumTitle).joinToString(" · "),
                    choice.durationMs,
                    choice.format,
                    selected = choice.id == chosen,
                    onClick = { onChoose(choice.id) }
                )
            }
            if (results.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.choose_file_none),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp)
                    )
                }
            }
        }
    }
}

/** One song in a sheet: cover, title, details, length and file format. */
@Composable
private fun SongLine(
    coverKey: String?,
    imageUrl: String?,
    title: String,
    details: String,
    durationMs: Long,
    format: String?,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    ListItem(
        leadingContent = { Cover(coverKey, RoundedCornerShape(8.dp), Modifier.size(44.dp), imageUrl = imageUrl) },
        supportingContent = { Text(details, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatDuration(durationMs), style = MaterialTheme.typography.labelMedium)
                    format?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                }
                if (selected) Icon(painterResource(R.drawable.ic_check), stringResource(R.string.choose_file_chosen))
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    ) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
