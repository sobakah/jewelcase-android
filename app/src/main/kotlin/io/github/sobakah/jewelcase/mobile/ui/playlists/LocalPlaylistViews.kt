package io.github.sobakah.jewelcase.mobile.ui.playlists

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.PickerKey
import io.github.sobakah.jewelcase.mobile.library.PickerSort
import io.github.sobakah.jewelcase.mobile.library.PlaylistCovers
import io.github.sobakah.jewelcase.mobile.library.PlaylistFiles
import io.github.sobakah.jewelcase.mobile.library.PlaylistSongSort
import io.github.sobakah.jewelcase.mobile.library.SongSortFields
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistCover
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistRow
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistSongRow
import io.github.sobakah.jewelcase.mobile.library.db.MatchDecisionEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.pickerComparator
import io.github.sobakah.jewelcase.mobile.library.sortedSongs
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.spotify.LinkedPlaylists
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAccount
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyEdits
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyRemoval
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyUris
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyVersions
import io.github.sobakah.jewelcase.mobile.ui.ChosenMark
import io.github.sobakah.jewelcase.mobile.ui.LocalSongActions
import io.github.sobakah.jewelcase.mobile.ui.PageKey
import io.github.sobakah.jewelcase.mobile.ui.SelectionBar
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.SongSelection
import io.github.sobakah.jewelcase.mobile.ui.SwipeToQueue
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPage
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPageLayout
import io.github.sobakah.jewelcase.mobile.ui.components.PictureChoice
import io.github.sobakah.jewelcase.mobile.ui.components.SheenHeader
import io.github.sobakah.jewelcase.mobile.ui.components.SortMenu
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.rememberDragReorder
import io.github.sobakah.jewelcase.mobile.ui.components.sheenBarColors
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.covers.coverBitmap
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.rememberSongSelection
import io.github.sobakah.jewelcase.mobile.ui.songClicks
import io.github.sobakah.jewelcase.mobile.ui.songRowColors
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The Playlists tab's part --------------------------------------------------------------------

/** "Your Playlists" at the top of the Playlists tab: *New Playlist…* and the phone's playlists, latest first. */
fun LazyListScope.localPlaylists(
    rows: List<LocalPlaylistRow>,
    covers: Map<Long, List<Pair<String?, String?>>>,
    onNew: () -> Unit,
    onImport: () -> Unit,
    open: (PageKey) -> Unit,
    /** *Import* and *New* beside the heading (not while searching). */
    showActions: Boolean = true
) {
    if (rows.isEmpty() && !showActions) return
    // The heading, with *Import* and *New* as two small buttons at its end (the owner: used less
    // often than the playlists themselves; New on the right). They wrap below at large fonts.
    item(key = "local-header") {
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.Center,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.local_playlists),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            if (showActions) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onImport, contentPadding = ButtonDefaults.SmallContentPadding) {
                        Icon(
                            painterResource(R.drawable.ic_file_open),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.SmallIconSize)
                        )
                        Text(stringResource(R.string.local_playlist_import_short), Modifier.padding(start = 8.dp))
                    }
                    FilledTonalButton(onClick = onNew, contentPadding = ButtonDefaults.SmallContentPadding) {
                        Icon(
                            painterResource(R.drawable.ic_add),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.SmallIconSize)
                        )
                        Text(stringResource(R.string.local_playlist_new_short), Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
    items(rows, key = { "local:${it.id}" }) { row ->
        ListItem(
            leadingContent = {
                Mosaic(covers[row.id].orEmpty(), 56.dp, RoundedCornerShape(8.dp), own = playlistCovers().uri(row.cover))
            },
            supportingContent = {
                Text(
                    pluralStringResource(
                        R.plurals.local_playlist_songs,
                        row.songs,
                        row.songs,
                        formatDuration(row.durationMs)
                    ),
                    maxLines = 1
                )
            },
            modifier = Modifier.clickable { open(PageKey.LocalPlaylistPage(row.id)) }
        ) { Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** A playlist's own cover ([own], a file's address), else its first songs' covers: one, or four in a square. */
@Composable
fun Mosaic(
    covers: List<Pair<String?, String?>>,
    size: Dp,
    shape: androidx.compose.ui.graphics.Shape,
    own: String? = null,
    /** Its size and place, when not [size] (the page's header: as wide as the album page's cover). */
    modifier: Modifier = Modifier.size(size)
) {
    if (own != null) {
        Cover(null, shape, modifier, imageUrl = own, placeholder = R.drawable.ic_queue_music)
        return
    }
    val distinct = covers.filter { it.first != null || it.second != null }.distinct()
    if (distinct.size < 4) {
        val first = distinct.firstOrNull()
        Cover(
            first?.first,
            shape,
            modifier,
            imageUrl = first?.second,
            placeholder = R.drawable.ic_queue_music
        )
        return
    }
    Column(modifier.clip(shape)) {
        for (row in 0..1) {
            Row(Modifier.weight(1f)) {
                for (col in 0..1) {
                    val (key, url) = distinct[row * 2 + col]
                    Cover(key, RoundedCornerShape(0.dp), Modifier.weight(1f).fillMaxSize(), imageUrl = url)
                }
            }
        }
    }
}

/** The tab's local playlists and their covers. */
class LocalPlaylistsViewModel(application: Application) : AndroidViewModel(application) {
    private val playlists = (application as JewelcaseApplication).container.localPlaylists
    val rows: StateFlow<List<LocalPlaylistRow>> =
        playlists.dao.playlists().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val covers: StateFlow<Map<Long, List<Pair<String?, String?>>>> = playlists.dao.covers()
        .map { all -> all.groupBy(LocalPlaylistCover::playlistId) { it.coverKey to it.imageUrl } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun create(name: String, opened: (Long) -> Unit) {
        viewModelScope.launch { opened(playlists.create(name)) }
    }

    /**
     * A playlist file (M3U, M3U8, XSPF; [file] from the system's picker) as a new playlist;
     * [done] gets its id, how many songs are in the library and how many it has, or null.
     */
    fun import(file: Uri, done: (Triple<Long, Int, Int>?) -> Unit) {
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            val result = try {
                val (name, entries) = withContext(Dispatchers.IO) {
                    val text = resolver.openInputStream(file)?.use { input ->
                        // Not a whole video picked by mistake.
                        val bytes = input.readNBytes(MAX_PLAYLIST_FILE_BYTES + 1)
                        if (bytes.size > MAX_PLAYLIST_FILE_BYTES) throw IOException("too large for a playlist")
                        bytes.decodeToString()
                    } ?: throw IOException("can't be read")
                    PlaylistFiles.read(text, displayName(resolver, file))
                }
                val (id, matched) = playlists.import(name, entries)
                Triple(id, matched, entries.size)
            } catch (e: IOException) {
                Log.w("JcPlaylists", "not imported: $e")
                null
            } catch (e: org.xml.sax.SAXException) {
                Log.w("JcPlaylists", "not imported: $e")
                null
            } catch (e: javax.xml.parsers.ParserConfigurationException) {
                Log.w("JcPlaylists", "not imported: $e")
                null
            }
            done(result)
        }
    }
}

/** A playlist file is read only up to this size (16 MB). */
private const val MAX_PLAYLIST_FILE_BYTES = 16 * 1024 * 1024

/** A document's name as the picker showed it ("Road Trip.m3u8"). */
private fun displayName(resolver: android.content.ContentResolver, file: Uri): String =
    resolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: file.lastPathSegment.orEmpty()

// The name of a playlist ----------------------------------------------------------------------

/** Asks for a playlist's name ([title]: New Playlist or Rename); an empty name can't be confirmed. */
@Composable
fun PlaylistNameDialog(title: Int, initial: String, confirm: Int, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    // The whole name selected, so typing replaces it (as Google's apps rename).
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
    }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.local_playlist_name)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().focusRequester(focus)
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(name.text)
            }, enabled = name.text.isNotBlank()) { Text(stringResource(confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

// Add to Playlist… -----------------------------------------------------------------------------

/** What a playlist in the picker has of the songs: `null` when none. */
@Composable
private fun holdingText(has: Int, of: Int): String? = when {
    has <= 0 -> null
    of == 1 -> stringResource(R.string.playlist_has_song)
    has >= of -> stringResource(R.string.playlist_has_all)
    else -> pluralStringResource(R.plurals.local_playlist_has, has, has, of)
}

/** A check after a playlist that has all of the songs already. */
@Composable
private fun HoldingMark(has: Int, of: Int) {
    if (has <= 0 || has < of) return
    Icon(
        painterResource(R.drawable.ic_check),
        stringResource(R.string.playlist_has_marked),
        tint = MaterialTheme.colorScheme.primary
    )
}

/** A playlist chosen in *Add to Playlist…* that has some of the songs already. */
private sealed interface AlreadyIn {
    val name: String
    val has: Int

    data class Local(val id: Long, override val name: String, override val has: Int) : AlreadyIn

    data class Spotify(val playlist: SpotifyPlaylistEntity, override val has: Int) : AlreadyIn {
        override val name get() = playlist.name
    }
}

/**
 * *Add to Playlist…* (Jewelcase's picker): *New Playlist…* first, then the phone's playlists,
 * those already holding some of the songs on top (saying how many). A tap adds at the end; on
 * a playlist that has some already, it asks whether to take them out or add them again (the
 * owner, 2026-12-07: the player had no way to take a song out of a playlist).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(songs: List<QueueSong>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val playlists = (context.applicationContext as JewelcaseApplication).container.localPlaylists
    val rows by playlists.dao.playlists().collectAsStateWithLifecycle(emptyList())
    val covers by playlists.dao.covers().collectAsStateWithLifecycle(emptyList())
    val holding by produceState(emptyMap<Long, Int>(), songs) {
        value = playlists.dao.holding(
            songs.filterIsInstance<QueueSong.Library>().map { it.trackId },
            songs.filterIsInstance<QueueSong.Stream>().map { it.uri }
        ).associate { it.playlistId to it.songs }
    }
    // One's own Spotify playlists that have them already (as the desktop's tooltip says).
    val spotifyHolding by produceState(emptyMap<String, Int>(), songs) {
        value = (context.applicationContext as JewelcaseApplication).container.spotifyDao.holding(
            songs.filterIsInstance<QueueSong.Library>().map { it.trackId },
            songs.filterIsInstance<QueueSong.Stream>().map { it.uri }
        ).associate { it.playlistId to it.songs }
    }
    val scope = rememberCoroutineScope()
    var naming by rememberSaveable { mutableStateOf(false) }
    val addedText = stringResource(R.string.local_playlist_added)
    val added = { name: String -> Toast.makeText(context, addedText.format(name), Toast.LENGTH_SHORT).show() }
    // One's own Spotify playlists (DESIGN.md §5.5): library songs are found on Spotify first.
    val container = (context.applicationContext as JewelcaseApplication).container
    val spotifyRows by container.spotifyDao.playlistRows().collectAsStateWithLifecycle(emptyList())
    val linkedIds by container.localPlaylists.dao.linkedIds().collectAsStateWithLifecycle(emptyList())
    // A playlist linked with a local one is that one, above.
    val editable = spotifyRows.map { it.playlist }
        .filter { it.owned && !it.itemsHidden && it.id != SpotifyPlaylistEntity.LIKED_SONGS && it.id !in linkedIds }
    var finding by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<Pair<SpotifyPlaylistEntity, SpotifyVersions.Prepared>?>(null) }
    val resources = LocalResources.current
    val say = { text: String -> Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    var already by remember { mutableStateOf<AlreadyIn?>(null) }
    val removedText = stringResource(R.string.playlist_removed)
    val trackIds = songs.filterIsInstance<QueueSong.Library>().map { it.trackId }
    val uris = songs.filterIsInstance<QueueSong.Stream>().map { it.uri }
    fun addToLocal(id: Long, name: String) {
        scope.launch {
            playlists.add(id, songs)
            added(name)
            onDismiss()
        }
    }
    fun remove(target: AlreadyIn) {
        scope.launch {
            val removed = when (target) {
                is AlreadyIn.Local -> playlists.remove(target.id, songs)

                is AlreadyIn.Spotify -> {
                    val id = target.playlist.id
                    val positions = container.spotifyDao.positionsHolding(id, trackIds, uris)
                    when (container.spotifyEdits.removeAll(id, positions)) {
                        SpotifyEdits.Edit.Busy -> {
                            say(resources.getString(R.string.playlist_busy, target.name))
                            onDismiss()
                            return@launch
                        }

                        SpotifyEdits.Edit.NotFound -> false

                        SpotifyEdits.Edit.Done -> true.also { container.playlists.matchAgain() }
                    }
                }
            }
            // Gone meanwhile (a sync, Spotify read again): nothing to say it was removed.
            if (removed) Toast.makeText(context, removedText.format(target.name), Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }
    fun addToSpotify(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>, missing: Int) {
        scope.launch {
            if (items.isNotEmpty()) {
                if (container.spotifyEdits.add(playlist.id, items) == SpotifyEdits.Edit.Busy) {
                    say(resources.getString(R.string.playlist_busy, playlist.name))
                } else {
                    container.playlists.matchAgain()
                    added(playlist.name)
                }
            }
            if (missing > 0) say(resources.getQuantityString(R.plurals.spotify_add_missing, missing, missing))
            onDismiss()
        }
    }
    fun chooseSpotify(playlist: SpotifyPlaylistEntity) {
        finding = songs.any { it is QueueSong.Library }
        scope.launch {
            val prepared = try {
                container.spotifyVersions.prepare(songs)
            } catch (e: IOException) {
                Log.w("JcPlaylists", "not found on Spotify: $e")
                finding = false
                say(resources.getString(R.string.spotify_add_offline))
                return@launch
            }
            finding = false
            if (prepared.likely.isNotEmpty()) {
                confirming = playlist to prepared
            } else {
                addToSpotify(playlist, prepared.sure, prepared.missing)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        val sort by container.settings.pickerSort.collectAsStateWithLifecycle(PickerSort.Changed)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp)
        ) {
            Text(
                stringResource(R.string.local_playlist_add_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            SortMenu(PickerSortChoices, sort) { scope.launch { container.settings.setPickerSort(it) } }
        }
        LazyColumn(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            item(key = "new") {
                ListItem(
                    leadingContent = {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                        }
                    },
                    modifier = Modifier.clickable { naming = true }
                ) { Text(stringResource(R.string.local_playlist_new)) }
            }
            val pickerOrder = compareBy(pickerComparator(sort)) { row: LocalPlaylistRow ->
                PickerKey((holding[row.id] ?: 0) > 0, row.name, row.modified)
            }
            items(rows.sortedWith(pickerOrder), key = { it.id }) { row ->
                ListItem(
                    leadingContent = {
                        Mosaic(
                            covers.filter { it.playlistId == row.id }.map { it.coverKey to it.imageUrl },
                            48.dp,
                            RoundedCornerShape(8.dp),
                            own = playlistCovers().uri(row.cover)
                        )
                    },
                    supportingContent = {
                        val has = holding[row.id] ?: 0
                        Text(
                            holdingText(has, songs.size)
                                ?: pluralStringResource(
                                    R.plurals.local_playlist_songs,
                                    row.songs,
                                    row.songs,
                                    formatDuration(row.durationMs)
                                ),
                            maxLines = 1
                        )
                    },
                    trailingContent = { HoldingMark(holding[row.id] ?: 0, songs.size) },
                    modifier = Modifier.clickable {
                        val has = holding[row.id] ?: 0
                        if (has > 0) already = AlreadyIn.Local(row.id, row.name, has) else addToLocal(row.id, row.name)
                    }
                ) { Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (editable.isNotEmpty()) {
                item(key = "spotify-header") {
                    Text(
                        stringResource(if (finding) R.string.spotify_add_finding else R.string.playlists_from_spotify),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp)
                            .semantics { heading() }
                    )
                }
                // Spotify's playlists have no time of change here: "changed" keeps Spotify's order.
                val spotifyOrder =
                    compareBy(pickerComparator(sort)) { (index, p): IndexedValue<SpotifyPlaylistEntity> ->
                        PickerKey((spotifyHolding[p.id] ?: 0) > 0, p.name, -index.toLong())
                    }
                items(
                    editable.withIndex().sortedWith(spotifyOrder).map { it.value },
                    key = { "spotify:${it.id}" }
                ) { playlist ->
                    val has = spotifyHolding[playlist.id] ?: 0
                    ListItem(
                        leadingContent = {
                            Cover(
                                null,
                                RoundedCornerShape(8.dp),
                                Modifier.size(48.dp),
                                imageUrl = playlist.imageUrl,
                                placeholder = R.drawable.ic_queue_music
                            )
                        },
                        supportingContent = holdingText(has, songs.size)?.let { { Text(it, maxLines = 1) } },
                        trailingContent = { HoldingMark(has, songs.size) },
                        modifier = Modifier.clickable(enabled = !finding) {
                            if (has > 0) already = AlreadyIn.Spotify(playlist, has) else chooseSpotify(playlist)
                        }
                    ) { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
    already?.let { target ->
        AlertDialog(
            onDismissRequest = { already = null },
            title = { Text(stringResource(R.string.playlist_already_title, target.name)) },
            text = {
                Text(
                    if (songs.size == 1) {
                        stringResource(R.string.playlist_already_song)
                    } else {
                        pluralStringResource(R.plurals.playlist_already_songs, target.has, target.has, songs.size)
                    }
                )
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        already = null
                        remove(target)
                    }) { Text(stringResource(R.string.playlist_take_out)) }
                    TextButton(onClick = {
                        already = null
                        when (target) {
                            is AlreadyIn.Local -> addToLocal(target.id, target.name)
                            is AlreadyIn.Spotify -> chooseSpotify(target.playlist)
                        }
                    }) { Text(stringResource(R.string.playlist_add_again)) }
                }
            },
            dismissButton = { TextButton(onClick = { already = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    confirming?.let { (playlist, prepared) ->
        val chosen = remember(prepared) { mutableStateListOf<Int>() }
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(stringResource(R.string.spotify_add_likely_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.spotify_add_likely_body))
                    prepared.likely.forEachIndexed { i, item ->
                        ListItem(
                            leadingContent = { Checkbox(checked = i in chosen, onCheckedChange = null) },
                            supportingContent = { Text(item.artists.joinToString(", "), maxLines = 1) },
                            modifier = Modifier.toggleable(i in chosen, role = Role.Checkbox) { on ->
                                if (on) chosen += i else chosen -= i
                            }
                        ) { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = null
                    addToSpotify(
                        playlist,
                        prepared.sure + prepared.likely.filterIndexed { i, _ -> i in chosen },
                        prepared.missing + prepared.likely.size - chosen.size
                    )
                }) { Text(stringResource(R.string.spotify_add_confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    if (naming) {
        val initial = stringResource(R.string.local_playlist_default_name)
        PlaylistNameDialog(R.string.local_playlist_new_title, initial, R.string.local_playlist_create, {
            naming = false
        }) { name ->
            naming = false
            scope.launch {
                playlists.create(name, songs)
                added(name.trim())
                onDismiss()
            }
        }
    }
}

/**
 * Where the song at [index] is among those that can play, `null` when it can't. Counted, not
 * looked for: a song the playlist has twice is the same one to a search.
 */
internal fun List<LocalSong>.playPlace(index: Int): Int? =
    if (this[index].queueSong == null) null else take(index).count { it.queueSong != null }

// A local playlist's page ----------------------------------------------------------------------

/** A local playlist's song and where it plays from (the file, or Spotify as its match says). */
data class LocalSong(val row: LocalPlaylistSongRow, val source: Source) {
    val title get() = row.fileTitle ?: row.title
    val artist get() = row.fileArtist ?: row.artists.joinToString(", ").ifEmpty { null }
    val album get() = row.fileAlbum ?: row.album
    val durationMs get() = row.fileDurationMs ?: row.durationMs

    val queueSong: QueueSong?
        get() = when (source) {
            is Source.Library -> QueueSong.Library(source.trackId)

            is Source.Likely, is Source.Spotify ->
                row.spotifyUri?.let {
                    QueueSong.Stream(it, row.title, row.artists, row.album, row.durationMs, row.imageUrl)
                }

            is Source.Unavailable -> null
        }

    companion object {
        /** A library song plays from its file while it's there; a Spotify song as in Spotify's playlists. */
        fun of(row: LocalPlaylistSongRow): LocalSong {
            val source = when {
                row.trackId != null -> if (row.fileTitle != null || row.fileDurationMs != null) {
                    Source.Library(row.trackId, chosen = false)
                } else {
                    Source.Unavailable(false)
                }

                // A desktop song this phone doesn't have (from the sync).
                row.spotifyUri == null -> Source.Unavailable(false)

                row.decision == MatchDecisionEntity.LIBRARY && row.decisionTrackId != null ->
                    Source.Library(row.decisionTrackId, chosen = true)

                row.decision == MatchDecisionEntity.SPOTIFY -> Source.Spotify(true)

                row.matchTrackId != null && row.matchSure == true -> Source.Library(row.matchTrackId, chosen = false)

                row.matchTrackId != null -> Source.Likely(row.matchTrackId)

                else -> Source.Spotify(false)
            }
            return LocalSong(row, source)
        }
    }
}

/** The phone's playlist covers (from a composable). */
@Composable
private fun playlistCovers(): PlaylistCovers =
    (LocalContext.current.applicationContext as JewelcaseApplication).container.playlistCovers

class LocalPlaylistViewModel(application: Application, private val id: Long) : AndroidViewModel(application) {
    private val playlists = (application as JewelcaseApplication).container.localPlaylists
    private val covers = (application as JewelcaseApplication).container.playlistCovers
    val playlist: StateFlow<LocalPlaylistEntity?> =
        playlists.dao.playlist(id).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val songs: StateFlow<List<LocalSong>?> = playlists.dao.songs(id).map { rows -> rows.map(LocalSong::of) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Its sort (chosen here, else Settings' default for the phone's playlists). */
    val sort: StateFlow<PlaylistSongSort> = combine(
        (application as JewelcaseApplication).container.settings.localPlaylistSongSorts,
        application.container.settings.localPlaylistSongSortDefault
    ) { sorts, default -> sorts[id.toString()] ?: default }
        .stateIn(viewModelScope, SharingStarted.Eagerly, PlaylistSongSort.Custom)

    fun setSort(sort: PlaylistSongSort) {
        viewModelScope.launch {
            getApplication<JewelcaseApplication>().container.settings.setLocalPlaylistSongSort(id, sort)
        }
    }

    fun rename(name: String) {
        viewModelScope.launch { playlists.rename(id, name) }
    }

    fun delete() {
        viewModelScope.launch {
            playlists.delete(id)
            covers.prune(playlists.dao.coversInUse())
        }
    }

    /** Its own cover from [picture] (the photo picker's); [failed] when it can't be read. */
    fun changeCover(picture: Uri, failed: () -> Unit) = applyCover(failed) {
        covers.make(id, picture, System.currentTimeMillis())
    }

    /** Its own cover from one of its albums' covers (*Change Cover…*'s sheet). */
    fun changeCover(choice: PictureChoice, failed: () -> Unit) = applyCover(failed) {
        val bitmap = coverBitmap(getApplication(), choice.coverKey, choice.url) ?: throw IOException("not loaded")
        covers.make(id, bitmap, System.currentTimeMillis())
    }

    private fun applyCover(failed: () -> Unit, make: suspend () -> String) {
        viewModelScope.launch {
            try {
                val name = make()
                playlists.setCover(id, name)
                // Linked with one's own Spotify playlist: the cover goes there too.
                val spotifyId = playlists.dao.playlistNow(id)?.spotifyId
                val mirror = spotifyId?.let { container.spotifyDao.playlistNow(it) }
                if (spotifyId != null && mirror?.ownerId != null &&
                    mirror.ownerId == container.settings.spotifyUser.first()?.first
                ) {
                    container.spotifyEdits.cover(spotifyId, covers.forSpotify(name))
                }
            } catch (e: IOException) {
                Log.w("JcPlaylists", "cover not made: $e")
                failed()
            }
            covers.prune(playlists.dao.coversInUse())
        }
    }

    /** Writes the playlist as [format] to [file] (the system's picker's); [done] says whether it worked. */
    fun export(format: PlaylistFiles.Format, file: Uri, done: (Boolean) -> Unit) {
        val app = getApplication<Application>() as JewelcaseApplication
        val list = songs.value ?: return
        val name = playlist.value?.name.orEmpty()
        viewModelScope.launch {
            val ok = try {
                // A song plays from a file (its own, or a Spotify song's match): that file's path.
                val ids = list.mapNotNull { (it.source as? Source.Library)?.trackId ?: it.row.trackId }
                val paths = app.container.library.dao.tracksById(ids.distinct()).associate { it.id to it.relativePath }
                val entries = list.map { song ->
                    val trackId = (song.source as? Source.Library)?.trackId ?: song.row.trackId
                    PlaylistFiles.Entry(
                        location = trackId?.let(paths::get),
                        title = song.title,
                        artist = song.artist,
                        album = song.album,
                        durationMs = song.durationMs.takeIf { it > 0 },
                        spotifyUri = song.row.spotifyUri
                    )
                }
                val text = when (format) {
                    PlaylistFiles.Format.Xspf -> PlaylistFiles.writeXspf(name, entries)
                    PlaylistFiles.Format.M3u8 -> PlaylistFiles.writeM3u8(entries)
                }
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(file, "wt")?.use { it.write(text.toByteArray()) }
                        ?: throw IOException("can't be written")
                }
                true
            } catch (e: IOException) {
                Log.w("JcPlaylists", "not exported: $e")
                false
            }
            done(ok)
        }
    }

    // Linked with a Spotify playlist (DESIGN.md §5.5) ----------------------------------------

    private val container = (application as JewelcaseApplication).container
    val connected: StateFlow<Boolean> = container.spotifyAccount.state.map { it is SpotifyAccount.State.Connected }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Changes to its Spotify playlist waiting, and whether they go out now. */
    val spotifyWaiting: StateFlow<Int> = combine(playlist, container.spotifyDao.waiting()) { p, all ->
        all.firstOrNull { it.playlistId == p?.spotifyId }?.waiting ?: 0
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val spotifySending: StateFlow<Boolean> = combine(playlist, container.spotifyEdits.sending) { p, id ->
        id != null && id == p?.spotifyId
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** *Create on Spotify…*: what would go there; null (and [failed]) when Spotify can't be reached. */
    fun planPublishing(done: (LinkedPlaylists.Plan) -> Unit, failed: () -> Unit) {
        viewModelScope.launch {
            try {
                done(container.linkedPlaylists.plan(id))
            } catch (e: IOException) {
                Log.w("JcPlaylists", "not planned: $e")
                failed()
            }
        }
    }

    fun publish(plan: LinkedPlaylists.Plan, chosen: Set<Long>, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = try {
                container.linkedPlaylists.publish(id, plan, chosen)
                container.playlists.matchAgain()
                true
            } catch (e: IOException) {
                Log.w("JcPlaylists", "not created on Spotify: $e")
                false
            }
            done(ok)
        }
    }

    fun unlink() {
        viewModelScope.launch { container.linkedPlaylists.unlink(id) }
    }

    /** Its Spotify playlist deleted (one's own) or unfollowed; this one stays, unlinked. */
    fun removeFromSpotify(done: (SpotifyRemoval.Result) -> Unit) {
        val spotifyId = playlist.value?.spotifyId ?: return
        viewModelScope.launch { done(container.spotifyRemoval.remove(spotifyId, keepAsLocal = false)) }
    }

    fun automaticCover() {
        viewModelScope.launch {
            playlists.setCover(id, null)
            covers.prune(playlists.dao.coversInUse())
        }
    }

    /** The songs in this order (their item ids); those left out are removed. */
    fun reorder(itemIds: List<Long>) {
        viewModelScope.launch { playlists.reorder(id, itemIds) }
    }
}

/**
 * A playlist on the phone: its mosaic, name, songs and length; Play and Shuffle; its songs, each
 * dragged by its handle (as in the queue), moved by Move Up / Move Down (TalkBack's actions too)
 * and removed from its menu; Rename… and Delete… in the bar's menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalPlaylistScreen(playlistId: Long, back: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val viewModel = viewModel(key = "local-playlist-$playlistId") { LocalPlaylistViewModel(app, playlistId) }
    val playlist by viewModel.playlist.collectAsStateWithLifecycle()
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val player = LocalPlayer.current
    val songActions = LocalSongActions.current
    // Songs chosen with a long press (by item); the bar then acts on them all.
    val selection = rememberSongSelection<Long>()
    var menu by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val origin = "local-playlist:$playlistId"
    val context = LocalContext.current
    val notUsable = stringResource(R.string.local_playlist_cover_failed)
    val connected by viewModel.connected.collectAsStateWithLifecycle()
    val spotifyWaiting by viewModel.spotifyWaiting.collectAsStateWithLifecycle()
    val spotifySending by viewModel.spotifySending.collectAsStateWithLifecycle()
    var planning by remember { mutableStateOf(false) }
    var publishing by remember { mutableStateOf<LinkedPlaylists.Plan?>(null) }
    var removingFromSpotify by rememberSaveable { mutableStateOf(false) }
    val resources = LocalResources.current
    var exporting by rememberSaveable { mutableStateOf(false) }
    val exported = stringResource(R.string.local_playlist_exported)
    val notExported = stringResource(R.string.local_playlist_export_failed)
    val exportDone = { ok: Boolean ->
        Toast.makeText(context, if (ok) exported else notExported, Toast.LENGTH_SHORT).show()
    }
    val exportXspf = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PlaylistFiles.Format.Xspf.mimeType)
    ) { file -> if (file != null) viewModel.export(PlaylistFiles.Format.Xspf, file, exportDone) }
    val exportM3u8 = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PlaylistFiles.Format.M3u8.mimeType)
    ) { file -> if (file != null) viewModel.export(PlaylistFiles.Format.M3u8, file, exportDone) }
    var choosingCover by rememberSaveable { mutableStateOf(false) }
    val coverFailed = { Toast.makeText(context, notUsable, Toast.LENGTH_SHORT).show() }

    // The page's colours: its own cover's, else its first song's.
    val firstCover = songs?.firstOrNull()?.row
    val ownCover = playlistCovers().uri(playlist?.cover)
    val listState = rememberLazyListState()
    CoverPage(firstCover?.coverKey.takeIf { ownCover == null }, ownCover ?: firstCover?.imageUrl) { sheen ->
        CoverPageLayout(listState.canScrollBackward, bar = {
            if (selection.active) {
                val chosen = songs.orEmpty().let { all ->
                    (
                        if (sort ==
                            PlaylistSongSort.Custom
                        ) {
                            all
                        } else {
                            sortedLocalSongs(all, sort)
                        }
                        )
                }
                    .filter { it.row.id in selection.keys }
                val queueSongs = chosen.mapNotNull { it.queueSong }
                SelectionBar(
                    selection.keys.size,
                    onClose = selection::clear,
                    onPlayNext = { player.playNextSongs(queueSongs, origin) }.takeIf { queueSongs.isNotEmpty() },
                    onAddToQueue = { player.addSongsToQueue(queueSongs, origin) }.takeIf { queueSongs.isNotEmpty() },
                    onAddToPlaylist = songActions?.let { act ->
                        { act.addToPlaylist(queueSongs) }
                    }?.takeIf { queueSongs.isNotEmpty() },
                    onRemove = { viewModel.reorder(withoutSongs(songs.orEmpty(), selection.keys.toSet())) }
                )
            } else {
                TopAppBar(
                    colors = sheenBarColors(),
                    title = {},
                    navigationIcon = {
                        IconButton(onClick = back) {
                            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                        }
                    },
                    actions = {
                        SortMenu(LocalPlaylistSongSortChoices, sort, viewModel::setSort)
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                val spotifyId = playlist?.spotifyId
                                if (spotifyId == null && connected) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.local_playlist_publish)) },
                                        enabled = !planning,
                                        onClick = {
                                            menu = false
                                            planning = true
                                            Toast.makeText(
                                                context,
                                                resources.getString(R.string.spotify_add_finding),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            viewModel.planPublishing({
                                                planning = false
                                                publishing = it
                                            }) {
                                                planning = false
                                                Toast.makeText(
                                                    context,
                                                    resources.getString(R.string.spotify_add_offline),
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                    )
                                }
                                if (spotifyId != null) {
                                    DropdownMenuItem(text = {
                                        Text(stringResource(R.string.menu_open_in_spotify))
                                    }, onClick = {
                                        menu = false
                                        SpotifyUris.open(context, "spotify:playlist:$spotifyId")
                                    })
                                    DropdownMenuItem(text = {
                                        Text(stringResource(R.string.local_playlist_unlink))
                                    }, onClick = {
                                        menu = false
                                        viewModel.unlink()
                                    })
                                    DropdownMenuItem(text = {
                                        Text(stringResource(R.string.menu_remove_from_spotify))
                                    }, onClick = {
                                        menu = false
                                        removingFromSpotify = true
                                    })
                                }
                                DropdownMenuItem(text = {
                                    Text(stringResource(R.string.local_playlist_rename))
                                }, onClick = {
                                    menu = false
                                    renaming = true
                                })
                                DropdownMenuItem(text = {
                                    Text(stringResource(R.string.local_playlist_change_cover))
                                }, onClick = {
                                    menu = false
                                    choosingCover = true
                                })
                                DropdownMenuItem(text = {
                                    Text(stringResource(R.string.local_playlist_export))
                                }, onClick = {
                                    menu = false
                                    exporting = true
                                })
                                DropdownMenuItem(text = {
                                    Text(stringResource(R.string.local_playlist_delete))
                                }, onClick = {
                                    menu = false
                                    deleting = true
                                })
                            }
                        }
                    }
                )
            }
        }) { top ->
            val saved = songs ?: return@CoverPageLayout
            val shown = playlist ?: return@CoverPageLayout
            val reorder = rememberDragReorder<LocalSong>(listState, keyOf = { it.row.id })
            // Dragged and moved only in its own order; another sort only lists them so.
            val arranged = sort == PlaylistSongSort.Custom
            val list = if (arranged) {
                reorder.rows(saved) { from, to ->
                    viewModel.reorder(saved.map { it.row.id }.toMutableList().apply { add(to, removeAt(from)) })
                }
            } else {
                sortedLocalSongs(saved, sort)
            }
            val playable = list.mapNotNull { it.queueSong }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = top)
            ) {
                item(key = "header") {
                    SheenHeader(sheen) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                        ) {
                            Mosaic(
                                // Its own first songs, as on the Playlists tab, however the page sorts them.
                                saved.map {
                                    it.row.coverKey to it.row.imageUrl
                                }.take(MOSAIC),
                                0.dp,
                                RoundedCornerShape(28.dp),
                                own = playlistCovers().uri(shown.cover),
                                modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).sheenCover()
                                    .clip(RoundedCornerShape(28.dp))
                                    .clickable(
                                        onClickLabel = stringResource(R.string.local_playlist_change_cover),
                                        role = Role.Button
                                    ) { choosingCover = true }
                            )
                            Text(
                                shown.name,
                                style = MaterialTheme.typography.headlineSmallEmphasized,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 16.dp)
                            )
                            Text(
                                pluralStringResource(
                                    R.plurals.local_playlist_songs,
                                    list.size,
                                    list.size,
                                    formatDuration(list.sumOf { it.durationMs })
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (shown.spotifyId != null) {
                                Text(
                                    when {
                                        spotifySending -> stringResource(R.string.playlist_changes_sending)

                                        spotifyWaiting > 0 -> pluralStringResource(
                                            R.plurals.playlist_changes_waiting,
                                            spotifyWaiting,
                                            spotifyWaiting
                                        )

                                        else -> stringResource(R.string.local_playlist_also_on_spotify)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 12.dp, bottom = 16.dp)
                            ) {
                                Button(onClick = {
                                    player.playSongs(playable, origin = origin)
                                }, enabled = playable.isNotEmpty()) {
                                    Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null)
                                    Text(stringResource(R.string.album_play), modifier = Modifier.padding(start = 8.dp))
                                }
                                FilledTonalButton(
                                    onClick = { player.playSongs(playable, origin = origin, shuffle = true) },
                                    enabled = playable.isNotEmpty()
                                ) {
                                    Icon(painterResource(R.drawable.ic_shuffle), contentDescription = null)
                                    Text(
                                        stringResource(R.string.album_shuffle),
                                        modifier = Modifier.padding(start = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                if (list.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(R.string.local_playlist_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(24.dp)
                        )
                    }
                }
                itemsIndexed(list, key = { _, s -> s.row.id }) { index, song ->
                    val ids = list.map { it.row.id }
                    fun moved(to: Int) = ids.toMutableList().apply { add(to, removeAt(index)) }
                    SwipeToQueue(
                        song.queueSong?.let { q -> { player.addSongsToQueue(listOf(q), origin) } },
                        modifier = with(reorder) {
                            (if (reorder.isDragged(song.row.id)) Modifier else Modifier.animateItem())
                                .draggedRow(song.row.id)
                        }
                    ) {
                        LocalSongRow(
                            song,
                            modifier = Modifier,
                            selection = selection,
                            dragHandle = if (arranged) with(reorder) { Modifier.dragHandle(song.row.id) } else null,
                            onPlay = {
                                val start = list.playPlace(index)
                                if (start != null) player.playSongs(playable, start = start, origin = origin)
                            },
                            onMoveUp = moveTarget(sort, index, -1, list.lastIndex)?.let { to ->
                                { viewModel.reorder(moved(to)) }
                            },
                            onMoveDown = moveTarget(sort, index, 1, list.lastIndex)?.let { to ->
                                { viewModel.reorder(moved(to)) }
                            },
                            onRemove = { viewModel.reorder(withoutSongs(saved, setOf(song.row.id))) },
                            onPlayNext = song.queueSong?.let { s -> { player.playNextSongs(listOf(s), origin) } },
                            onAddToQueue = song.queueSong?.let { s -> { player.addSongsToQueue(listOf(s), origin) } }
                        )
                    }
                }
            }
        }
    }
    if (choosingCover) {
        val shown = playlist
        PlaylistCoverSheet(
            albums = albumCovers(songs.orEmpty().map { it.row.coverKey to it.row.imageUrl }),
            automatic = shown?.cover == null,
            own = playlistCovers().uri(shown?.cover),
            onAutomatic = viewModel::automaticCover,
            onAlbum = { viewModel.changeCover(it, coverFailed) },
            onPhoto = { viewModel.changeCover(it, coverFailed) },
            onDismiss = { choosingCover = false }
        )
    }
    if (renaming) {
        PlaylistNameDialog(
            R.string.local_playlist_rename_title,
            playlist?.name.orEmpty(),
            R.string.local_playlist_rename_confirm,
            { renaming = false }
        ) {
            renaming = false
            viewModel.rename(it)
        }
    }
    if (exporting) {
        val name = playlist?.name.orEmpty().ifEmpty { stringResource(R.string.local_playlist_export_file) }
        AlertDialog(
            onDismissRequest = { exporting = false },
            title = { Text(stringResource(R.string.local_playlist_export_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for ((format, body) in listOf(
                        PlaylistFiles.Format.Xspf to R.string.local_playlist_export_xspf,
                        PlaylistFiles.Format.M3u8 to R.string.local_playlist_export_m3u8
                    )) {
                        ListItem(
                            supportingContent = { Text(stringResource(body)) },
                            modifier = Modifier.clickable {
                                exporting = false
                                val file = "$name.${format.extension}"
                                if (format ==
                                    PlaylistFiles.Format.Xspf
                                ) {
                                    exportXspf.launch(file)
                                } else {
                                    exportM3u8.launch(file)
                                }
                            }
                        ) { Text(format.extension.uppercase()) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { exporting = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    if (removingFromSpotify) {
        val name = playlist?.name.orEmpty()
        RemoveFromSpotifyDialog(name, own = true, keepOffered = false, onDismiss = { removingFromSpotify = false }) {
            removingFromSpotify = false
            viewModel.removeFromSpotify { result ->
                Toast.makeText(context, resources.getString(removalSaid(result), name), Toast.LENGTH_LONG).show()
            }
        }
    }
    publishing?.let { plan ->
        val chosen = remember(plan) { mutableStateListOf<Long>() }
        val name = playlist?.name.orEmpty()
        AlertDialog(
            onDismissRequest = { publishing = null },
            title = { Text(stringResource(R.string.local_playlist_publish_title, name)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        pluralStringResource(
                            R.plurals.local_playlist_publish_found,
                            plan.total,
                            plan.sure.size,
                            plan.total
                        )
                    )
                    if (plan.likely.isNotEmpty()) {
                        Text(
                            stringResource(R.string.spotify_add_likely_title),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                        plan.likely.forEach { found ->
                            ListItem(
                                leadingContent = { Checkbox(checked = found.itemId in chosen, onCheckedChange = null) },
                                supportingContent = { Text(found.item.artists.joinToString(", "), maxLines = 1) },
                                modifier = Modifier.toggleable(found.itemId in chosen, role = Role.Checkbox) { on ->
                                    if (on) chosen += found.itemId else chosen -= found.itemId
                                }
                            ) { Text(found.item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    if (plan.missing + plan.likely.size > 0) {
                        Text(
                            stringResource(R.string.local_playlist_publish_rest),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    publishing = null
                    viewModel.publish(plan, chosen.toSet()) { ok ->
                        Toast.makeText(
                            context,
                            resources.getString(
                                if (ok) R.string.local_playlist_published else R.string.local_playlist_publish_failed,
                                name
                            ),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }) { Text(stringResource(R.string.local_playlist_publish_confirm)) }
            },
            dismissButton = { TextButton(onClick = { publishing = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.local_playlist_delete_title, playlist?.name.orEmpty())) },
            text = {
                Text(
                    stringResource(
                        if (playlist?.spotifyId !=
                            null
                        ) {
                            R.string.local_playlist_delete_linked_body
                        } else {
                            R.string.local_playlist_delete_body
                        }
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    viewModel.delete()
                    back()
                }) { Text(stringResource(R.string.local_playlist_delete_confirm)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun LocalSongRow(
    song: LocalSong,
    modifier: Modifier,
    selection: SongSelection<Long>,
    /** `null`: not dragged (the playlist is sorted otherwise). */
    dragHandle: Modifier?,
    onPlay: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onRemove: () -> Unit,
    onPlayNext: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?
) {
    val up = stringResource(R.string.player_move_up)
    val down = stringResource(R.string.player_move_down)
    val unavailable = song.source is Source.Unavailable
    val chosen = song.row.id in selection.keys
    ListItem(
        colors = songRowColors(chosen),
        leadingContent = {
            ChosenMark(chosen) {
                Cover(song.row.coverKey, RoundedCornerShape(8.dp), Modifier.size(48.dp), imageUrl = song.row.imageUrl)
            }
        },
        supportingContent = {
            Text(
                listOfNotNull(song.artist, song.album).joinToString(" · "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!song.source.playsFromLibrary && !unavailable) SourceBadge(song.source)
                Text(formatDuration(song.durationMs), style = MaterialTheme.typography.labelMedium)
                SongMenu(
                    SongRef(
                        song.title,
                        trackId = song.row.trackId,
                        spotifyUri = song.row.spotifyUri,
                        artist = song.artist
                    ),
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    addSongs = song.queueSong?.let(::listOf),
                    onRemoveFromPlaylist = onRemove,
                    coverKey = song.row.coverKey,
                    imageUrl = song.row.imageUrl,
                    source = song.source
                )
                if (dragHandle != null) {
                    Icon(
                        painterResource(R.drawable.ic_drag_handle),
                        stringResource(R.string.player_reorder),
                        modifier = dragHandle.padding(start = 4.dp).size(24.dp)
                    )
                }
            }
        },
        modifier = modifier
            .songClicks(selection, song.row.id, enabled = !unavailable, onClick = onPlay)
            .semantics {
                customActions = listOfNotNull(
                    onMoveUp?.let {
                        CustomAccessibilityAction(up) {
                            it()
                            true
                        }
                    },
                    onMoveDown?.let {
                        CustomAccessibilityAction(down) {
                            it()
                            true
                        }
                    }
                )
            }
    ) {
        Text(
            song.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (unavailable) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * The playlist's own order (its songs as kept, [songs]) without [gone]: what *Remove From
 * Playlist* keeps, also while the page lists them sorted (whose order isn't the playlist's).
 */
fun withoutSongs(songs: List<LocalSong>, gone: Set<Long>): List<Long> = songs.map { it.row.id }.filter { it !in gone }

/**
 * Where *Move Up* ([step] −1) or *Move Down* (+1) takes the song at [index]: only in the
 * playlist's own order (sorted otherwise, its places aren't the playlist's), and not past
 * either end. `null`: no such move.
 */
fun moveTarget(sort: PlaylistSongSort, index: Int, step: Int, lastIndex: Int): Int? =
    (index + step).takeIf { sort == PlaylistSongSort.Custom && it in 0..lastIndex }

/** *Add to Playlist…*'s orders, as the desktop's picker menu. */
val PickerSortChoices = listOf(
    PickerSort.Changed to R.string.sort_changed_newest,
    PickerSort.ChangedReversed to R.string.sort_changed_oldest,
    PickerSort.Name to R.string.sort_name,
    PickerSort.NameReversed to R.string.sort_name_reversed
)

/** The phone's playlists' sorts: as Spotify's, their own order first. */
val LocalPlaylistSongSortChoices = PlaylistSongSortChoices.map { (sort, label) ->
    sort to if (sort == PlaylistSongSort.Custom) R.string.sort_custom else label
}

/** A phone playlist's songs in [sort]'s order, as a Spotify playlist's ([sortedSongs]). */
fun sortedLocalSongs(songs: List<LocalSong>, sort: PlaylistSongSort): List<LocalSong> = sortedSongs(songs, sort) {
    SongSortFields(
        title = it.title,
        artist = it.row.fileArtist ?: it.row.artists.firstOrNull(),
        album = it.album,
        disc = it.row.fileDisc,
        number = it.row.fileNumber,
        position = it.row.position,
        added = it.row.added,
        durationMs = it.durationMs
    )
}

private const val MOSAIC = 16
