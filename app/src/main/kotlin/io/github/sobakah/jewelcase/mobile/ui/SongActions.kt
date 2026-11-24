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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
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
    val showDetails: (SongRef) -> Unit,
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
 * page), *Go to Artist*, *Details* (a library file's, or a Spotify song's: what is known of it,
 * as on the desktop; [onDetails] shows them elsewhere than the sheet) and *Copy Title*.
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
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onDetails: (() -> Unit)? = null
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
        onDetails = onDetails
            ?: actions?.takeIf { song.trackId != null || song.spotifyUri != null }?.let { { it.showDetails(song) } },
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

/**
 * What Details shows, as the desktop's details do: a library file's tags and file, or what the
 * app knows of a Spotify song (from a playlist that has it, the phone's playlists, or the
 * player); and the playlists that have it, Spotify's and the phone's.
 */
sealed interface SongDetails {
    val title: String

    /** Spotify's playlists, then the phone's, by name (Liked Songs by its own name). */
    val spotifyPlaylists: List<SpotifyPlaylistEntity>
    val localPlaylists: List<String>

    data class File(
        val track: TrackEntity,
        override val spotifyPlaylists: List<SpotifyPlaylistEntity>,
        override val localPlaylists: List<String>,
        val sidecars: SidecarFiles?
    ) : SongDetails {
        override val title get() = track.title ?: track.relativePath.substringAfterLast('/')
    }

    data class Stream(
        override val title: String,
        val artists: List<String>,
        val album: String?,
        val durationMs: Long?,
        val isrc: String?,
        val uri: String,
        override val spotifyPlaylists: List<SpotifyPlaylistEntity>,
        override val localPlaylists: List<String>
    ) : SongDetails
}

/**
 * A song's details: its library file's, else (no file, or the file is gone since a search or
 * a match found it) the Spotify song's; `null` for neither.
 */
suspend fun loadSongDetails(
    song: SongRef,
    file: suspend (Long) -> SongDetails.File?,
    stream: suspend (String) -> SongDetails.Stream
): SongDetails? = song.trackId?.let { file(it) } ?: song.spotifyUri?.let { stream(it) }

/** The song's details, read when shown; `null` until then, or for neither a file nor a Spotify song. */
@Composable
fun rememberSongDetails(song: SongRef): SongDetails? {
    val container = (LocalContext.current.applicationContext as JewelcaseApplication).container
    val details by produceState<SongDetails?>(null, song) {
        value = loadSongDetails(
            song,
            file = { trackId ->
                container.library.dao.tracksById(listOf(trackId)).firstOrNull()?.let { track ->
                    SongDetails.File(
                        track,
                        container.spotifyDao.playlistsWith(trackId),
                        container.localPlaylists.dao.namesHolding(listOf(trackId), emptyList()),
                        container.lyrics.sidecars(track)
                    )
                }
            },
            stream = { uri ->
                val item = container.spotifyDao.itemWithUri(uri)
                val kept = if (item == null) container.localPlaylists.dao.itemWithUri(uri) else null
                SongDetails.Stream(
                    title = item?.title ?: kept?.title ?: song.title,
                    artists = item?.artists ?: kept?.artists ?: listOfNotNull(song.artist),
                    album = item?.album ?: kept?.album ?: song.album,
                    durationMs = item?.durationMs ?: kept?.durationMs ?: song.durationMs,
                    isrc = item?.isrc ?: kept?.isrc,
                    uri = uri,
                    spotifyPlaylists = container.spotifyDao.playlistsWithUri(uri),
                    localPlaylists = container.localPlaylists.dao.namesHolding(emptyList(), listOf(uri))
                )
            }
        )
    }
    return details
}

/**
 * A song's details from a menu (Jewelcase's track details): selectable, to copy a value.
 * `ModalBottomSheet` is still experimental. The player shows them as a page instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongDetailsSheet(song: SongRef, onDismiss: () -> Unit) {
    // Shown once the details are read, at its full height (no half-open state, so Back closes
    // it and it doesn't jump from empty to long); the column scrolls when longer than the screen.
    val shown = rememberSongDetails(song) ?: return
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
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
                shown.title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            DetailRows(shown, Modifier.padding(top = 8.dp), horizontalPadding = 24.dp)
        }
    }
}

/** The details' rows: a label over each value, selectable. */
@Composable
fun DetailRows(details: SongDetails, modifier: Modifier = Modifier, horizontalPadding: Dp = 0.dp) {
    SelectionContainer(modifier) {
        Column {
            detailRows(details).forEach { (label, value) ->
                Column(Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 6.dp)) {
                    Text(
                        stringResource(label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(value, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/**
 * The rows, the most useful first (the owner's order): where it plays from, length, format,
 * playlists, lyrics, ReplayGain, channels, artist, album, ISRC, Spotify URI, then the rest.
 */
@Composable
private fun detailRows(details: SongDetails): List<Pair<Int, String>> {
    val rows = mutableListOf<Pair<Int, String>>()
    fun add(label: Int, value: String?) {
        if (!value.isNullOrBlank()) rows += label to value
    }
    val playlists = (details.spotifyPlaylists.map { playlistName(it) } + details.localPlaylists)
        .joinToString(", ").ifEmpty { stringResource(R.string.details_none) }
    when (details) {
        is SongDetails.Stream -> {
            add(R.string.details_plays_from, stringResource(R.string.details_plays_from_spotify))
            add(R.string.details_length, details.durationMs?.takeIf { it > 0 }?.let(::formatDuration))
            add(R.string.details_playlists, playlists)
            add(R.string.details_artist, details.artists.joinToString(", "))
            add(R.string.details_album, details.album)
            add(R.string.details_isrc, details.isrc)
            add(R.string.details_spotify_uri, details.uri)
        }

        is SongDetails.File -> fileRows(details, playlists, ::add)
    }
    return rows
}

@Composable
private fun fileRows(details: SongDetails.File, playlists: String, add: (Int, String?) -> Unit) {
    val track = details.track
    add(R.string.details_plays_from, stringResource(R.string.details_plays_from_library))
    add(R.string.details_length, formatDuration(track.durationMs))
    add(
        R.string.details_format,
        audioFormat(track, track.bitDepth?.let { pluralStringResource(R.plurals.details_bit_depth, it, it) })
    )
    add(R.string.details_playlists, playlists)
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
    track.gainTrackDb?.let { gain ->
        val value = gainText(gain)
        add(
            R.string.details_replaygain,
            track.gainAlbumDb?.let { stringResource(R.string.details_replaygain_album, value, gainText(it)) } ?: value
        )
    }
    add(
        R.string.details_channels,
        when (track.channels) {
            null -> null
            1 -> stringResource(R.string.details_mono)
            2 -> stringResource(R.string.details_stereo)
            else -> track.channels.toString()
        }
    )
    add(R.string.details_artist, track.artist)
    add(R.string.details_album, track.album)
    add(R.string.details_isrc, track.isrcs.ifEmpty { listOfNotNull(track.isrc) }.joinToString(", "))
    // The rest.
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
    add(R.string.details_barcode, track.barcode)
    add(R.string.details_file, track.relativePath)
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
