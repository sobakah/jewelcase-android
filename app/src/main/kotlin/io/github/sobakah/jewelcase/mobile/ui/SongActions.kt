package io.github.sobakah.jewelcase.mobile.ui

import android.content.ClipData
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
import io.github.sobakah.jewelcase.mobile.lyrics.SidecarFiles
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.ui.components.ItemMenu
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.rememberSheetScroll
import io.github.sobakah.jewelcase.mobile.ui.components.sheetScroll
import io.github.sobakah.jewelcase.mobile.ui.playlists.playlistName
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What every song menu can do besides playing (Jewelcase's names): *Go to Album* and *Go to
 * Artist* open the page in the current tab (closing the player), *Details* opens the sheet.
 * Given by [JewelcaseApp] for all screens and the player.
 */
class SongActions(
    val links: SongLinks,
    private val scope: CoroutineScope,
    private val goTo: (PageKey) -> Unit,
    val showDetails: (Long) -> Unit,
    /** *Add to Playlist…*: the picker for these songs. */
    val addToPlaylist: (List<QueueSong>) -> Unit,
    private val unanswered: () -> Unit
) {
    fun goToAlbum(song: SongRef) = go { links.album(song) }

    fun goToArtist(song: SongRef) = go { links.artist(song) }

    private fun go(find: suspend () -> PageKey?) {
        scope.launch {
            try {
                find()?.let(goTo)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                unanswered()
            }
        }
    }
}

val LocalSongActions = staticCompositionLocalOf<SongActions?> { null }

/** The toast for a *Go to* that needed Spotify and got no answer. */
fun unansweredToast(context: android.content.Context) =
    Toast.makeText(context, R.string.go_to_unanswered, Toast.LENGTH_SHORT).show()

/**
 * A song's ⋮ menu ([ItemMenu]) with *Go to Album* (unless [showAlbum] is off: the album's own
 * page), *Go to Artist*, *Details* (songs with a library file) and *Copy Title*.
 */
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
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null
) {
    val actions = LocalSongActions.current
    val copy = rememberCopy()
    ItemMenu(
        onPlayNext = onPlayNext,
        onAddToQueue = onAddToQueue,
        onShowAlbum = actions?.takeIf { showAlbum && it.links.hasAlbum(song) }?.let { { it.goToAlbum(song) } },
        onUseLibraryFile = onUseLibraryFile,
        alwaysStream = alwaysStream,
        onAlwaysStream = onAlwaysStream,
        onOpenInSpotify = onOpenInSpotify,
        onShowArtist = actions?.takeIf { it.links.hasArtist(song) }?.let { { it.goToArtist(song) } },
        onDetails = song.trackId?.let { id -> actions?.let { { it.showDetails(id) } } },
        onCopyTitle = { copy(song.title) },
        onAddToPlaylist = addSongs?.let { songs -> actions?.let { { it.addToPlaylist(songs) } } },
        onMoveUp = onMoveUp,
        onMoveDown = onMoveDown,
        onRemoveFromPlaylist = onRemoveFromPlaylist
    )
}

/** *Copy Title*: Android shows that it was copied. */
@Composable
fun rememberCopy(): (String) -> Unit {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    return { text -> scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(text, text))) } }
}

/** What Details shows of a library file, as the desktop's details do. */
private data class Details(
    val track: TrackEntity,
    val playlists: List<SpotifyPlaylistEntity>,
    val sidecars: SidecarFiles?
)

/**
 * A library file's details (Jewelcase's track details): tags, format, ReplayGain, ISRCs, the
 * playlists that play it, its lyrics, the file. Selectable, to copy a value.
 * `ModalBottomSheet` is still experimental.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongDetailsSheet(trackId: Long, onDismiss: () -> Unit) {
    val container = (LocalContext.current.applicationContext as JewelcaseApplication).container
    val details by produceState<Details?>(null, trackId) {
        val track = container.library.dao.tracksById(listOf(trackId)).firstOrNull() ?: return@produceState
        value = Details(track, container.spotifyDao.playlistsWith(trackId), container.lyrics.sidecars(track))
    }
    // Shown once the details are read, at its full height (no half-open state, so Back closes
    // it and it doesn't jump from empty to long); the column scrolls when longer than the screen.
    val shown = details ?: return
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        val track = shown.track
        val scroll = rememberScrollState()
        val atTop = { scroll.value == 0 }
        Column(
            Modifier
                .sheetScroll(rememberSheetScroll(atTop), atTop)
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Text(
                track.title ?: track.relativePath.substringAfterLast('/'),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            SelectionContainer {
                Column(Modifier.padding(top = 8.dp)) {
                    detailRows(shown).forEach { (label, value) -> DetailRow(stringResource(label), value) }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun detailRows(details: Details): List<Pair<Int, String>> {
    val track = details.track
    val rows = mutableListOf<Pair<Int, String>>()
    fun add(label: Int, value: String?) {
        if (!value.isNullOrBlank()) rows += label to value
    }
    add(R.string.details_artist, track.artist)
    add(R.string.details_album, track.album)
    add(R.string.details_album_artist, track.albumArtist?.takeIf { it != track.artist })
    add(
        R.string.details_number,
        when {
            track.number == null -> null

            track.disc != null && track.disc > 1 -> stringResource(
                R.string.details_disc_track,
                track.disc,
                track.number
            )

            else -> stringResource(R.string.details_track, track.number)
        }
    )
    add(R.string.details_released, track.year?.toString())
    add(R.string.details_release_type, track.releaseType)
    add(R.string.details_genre, track.genres.joinToString(", "))
    add(R.string.details_length, formatDuration(track.durationMs))
    add(
        R.string.details_format,
        audioFormat(
            track,
            track.bitDepth?.let {
                pluralStringResource(R.plurals.details_bit_depth, it, it)
            }
        )
    )
    add(
        R.string.details_channels,
        when (track.channels) {
            null -> null
            1 -> stringResource(R.string.details_mono)
            2 -> stringResource(R.string.details_stereo)
            else -> track.channels.toString()
        }
    )
    track.gainTrackDb?.let { gain ->
        val value = gainText(gain)
        add(
            R.string.details_replaygain,
            track.gainAlbumDb?.let { stringResource(R.string.details_replaygain_album, value, gainText(it)) } ?: value
        )
    }
    add(R.string.details_isrc, track.isrcs.ifEmpty { listOfNotNull(track.isrc) }.joinToString(", "))
    add(R.string.details_barcode, track.barcode)
    add(
        R.string.details_playlists,
        details.playlists.map { playlistName(it) }.joinToString(", ").ifEmpty {
            stringResource(R.string.details_none)
        }
    )
    val lyrics = buildList {
        if (track.hasLyrics) {
            add(
                stringResource(
                    if (track.lyricsSynced) {
                        R.string.details_lyrics_synced_embedded
                    } else {
                        R.string.details_lyrics_plain_embedded
                    }
                )
            )
        }
        when {
            details.sidecars?.lrc == true -> add(stringResource(R.string.details_lyrics_lrc))
            details.sidecars?.txt == true -> add(stringResource(R.string.details_lyrics_txt))
        }
    }
    add(R.string.details_lyrics, lyrics.joinToString("; ").ifEmpty { stringResource(R.string.details_none) })
    add(R.string.details_file, track.relativePath)
    return rows
}

/** "FLAC · 24 bit · 96 kHz · 2304 kbps" (Jewelcase's `audio_format`). */
internal fun audioFormat(track: TrackEntity, bitDepth: String?): String = listOfNotNull(
    track.format,
    bitDepth,
    track.sampleRate?.let { rate ->
        val khz = rate / 1000.0
        (if (rate % 1000 == 0) "%.0f" else "%.1f").format(Locale.ROOT, khz) + " kHz"
    },
    track.bitrate?.let { "$it kbps" }
).joinToString(" · ")

/** "+1.25 dB". */
private fun gainText(db: Double) = "%+.2f dB".format(Locale.ROOT, db)
