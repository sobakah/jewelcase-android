package io.github.sobakah.jewelcase.mobile.ui.player

import android.media.MediaRouter2
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.lyrics.crossesLine
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyUris
import io.github.sobakah.jewelcase.mobile.ui.LocalSongActions
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover

/**
 * The full player (DESIGN.md §7.3): cover, title, seek bar, the controls, the queue; with the
 * lyrics on, the cover shrinks to a header and the lyrics take its place.
 */
@Composable
fun FullPlayer(
    state: PlayerConnection.State,
    player: PlayerConnection,
    onClose: () -> Unit,
    /** Kept by the caller, so the player opens again as it was left. */
    lyricsOpen: Boolean,
    onLyricsOpen: (Boolean) -> Unit
) {
    val song = state.current ?: return
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    val settings = (LocalContext.current.applicationContext as JewelcaseApplication).container.settings
    val shuffleAlbums by settings.shuffleAlbums.collectAsStateWithLifecycle(false)
    // While the thumb is dragged, the bar shows where it is, not where the song is.
    var dragging by remember { mutableStateOf<Float?>(null) }
    // The shown lyrics' line starts: dragging the seek bar past one ticks (DESIGN.md §7.1).
    var lineTimes by remember(song.mediaId) { mutableStateOf(emptyList<Long>()) }
    val haptics = LocalHapticFeedback.current

    CoverTheme(song.coverKey, song.imageUrl) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize().testTag("full_player")) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_keyboard_arrow_down), stringResource(R.string.player_close))
                    }
                    Text(
                        stringResource(R.string.player_now_playing),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                    val context = LocalContext.current
                    val ref = song.ref()
                    SongMenu(
                        ref,
                        onPlayNext = null,
                        onAddToQueue = null,
                        onOpenInSpotify = ref.spotifyUri?.let { uri -> { SpotifyUris.open(context, uri) } },
                        addSongs = song.queueSong()?.let(::listOf)
                    )
                }
                if (lyricsOpen) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    ) {
                        Cover(song.coverKey, RoundedCornerShape(12.dp), Modifier.size(64.dp), imageUrl = song.imageUrl)
                        Column(Modifier.weight(1f)) { TitleAndArtist(song) }
                    }
                    LyricsView(
                        song,
                        state.positionMs,
                        onSeek = player::seekTo,
                        modifier = Modifier.weight(1f),
                        onLineTimes = { lineTimes = it }
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                    Cover(
                        song.coverKey,
                        RoundedCornerShape(28.dp),
                        Modifier.widthIn(max = 400.dp).fillMaxWidth().aspectRatio(1f),
                        imageUrl = song.imageUrl,
                        large = true
                    )
                    Spacer(Modifier.weight(1f))
                    TitleAndArtist(song)
                }
                PlayerNotes(state, song, onPlayOnThisPhone = player::playOnThisPhone)
                val duration = state.durationMs.coerceAtLeast(1)
                val fraction = dragging ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
                val slider = rememberSliderState()
                val position = stringResource(
                    R.string.player_position,
                    formatDuration((fraction * duration).toLong()),
                    formatDuration(state.durationMs)
                )
                if (dragging == null) slider.value = fraction
                WavySeekBar(
                    state = slider,
                    playing = state.isPlaying,
                    onValueChange = {
                        val from = ((dragging ?: fraction) * duration).toLong()
                        if (lyricsOpen && crossesLine(lineTimes, from, (it * duration).toLong())) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                        dragging = it
                        slider.value = it
                    },
                    onValueChangeFinished = {
                        dragging?.let { player.seekTo((it * duration).toLong()) }
                        dragging = null
                    },
                    // TalkBack says where the song is ("0:23 of 3:41"), not a percentage.
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp).semantics {
                        stateDescription = position
                    }
                )
                Row(Modifier.fillMaxWidth()) {
                    val shownMs = (fraction * duration).toLong()
                    Text(formatDuration(shownMs), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.weight(1f))
                    Text("−" + formatDuration(state.durationMs - shownMs), style = MaterialTheme.typography.labelMedium)
                }
                Controls(state, player, shuffleAlbums)
                PlayerToolbar(
                    lyricsOpen = lyricsOpen,
                    onLyricsOpen = onLyricsOpen,
                    onQueue = { queueOpen = true },
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            }
        }
        if (queueOpen) QueueSheet(state, player, onDismiss = { queueOpen = false })
    }
}

/**
 * The player's floating toolbar (DESIGN.md §7.3): Lyrics (on or off) and the system's output
 * switcher (`MediaRouter2.showSystemOutputSwitcher`, API 34), with the queue as its floating
 * action button beside it: the largest, as the most used (the owner's wish). Icons with
 * tooltips: none of the three is a common symbol. `HorizontalFloatingToolbar` is
 * `ExperimentalMaterial3ExpressiveApi` in Material3 1.5.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun PlayerToolbar(
    lyricsOpen: Boolean,
    onLyricsOpen: (Boolean) -> Unit,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    HorizontalFloatingToolbar(
        expanded = true,
        floatingActionButton = {
            WithTooltip(R.string.player_queue) {
                FloatingToolbarDefaults.StandardFloatingActionButton(onClick = onQueue) {
                    Icon(painterResource(R.drawable.ic_queue_music), stringResource(R.string.player_queue))
                }
            }
        },
        modifier = modifier
    ) {
        WithTooltip(R.string.player_lyrics) {
            IconToggleButton(checked = lyricsOpen, onCheckedChange = onLyricsOpen) {
                Icon(painterResource(R.drawable.ic_lyrics), stringResource(R.string.player_lyrics))
            }
        }
        WithTooltip(R.string.player_output) {
            IconButton(onClick = { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }) {
                Icon(painterResource(R.drawable.ic_media_output), stringResource(R.string.player_output))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WithTooltip(label: Int, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(stringResource(label)) } },
        state = rememberTooltipState(),
        content = content
    )
}

/**
 * The title, and the artist and album, which open their pages (*Go to Artist*, *Go to Album*);
 * a Spotify song's symbol opens it in the Spotify app, after saying so (the owner's wish).
 */
@Composable
private fun TitleAndArtist(song: PlayerConnection.Song) {
    val actions = LocalSongActions.current
    val context = LocalContext.current
    var askSpotify by remember { mutableStateOf(false) }
    val ref = song.ref()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            song.title,
            style = MaterialTheme.typography.headlineSmallEmphasized,
            maxLines = 1,
            modifier = Modifier.weight(1f).basicMarquee()
        )
        if (song.isStream && ref.spotifyUri != null) {
            IconButton(onClick = { askSpotify = true }, modifier = Modifier.size(40.dp)) {
                SourceBadge(Source.Spotify(pinned = false), Modifier.size(20.dp))
            }
        }
    }
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant))
    Text(
        buildAnnotatedString {
            song.artist?.let { artist ->
                withLink(LinkAnnotation.Clickable("artist", link) { actions?.goToArtist(ref) }) { append(artist) }
            }
            if (song.artist != null && song.album != null) append(" · ")
            song.album?.let { album ->
                withLink(LinkAnnotation.Clickable("album", link) { actions?.goToAlbum(ref) }) { append(album) }
            }
        },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = Modifier.fillMaxWidth().basicMarquee()
    )
    if (askSpotify && ref.spotifyUri != null) {
        AlertDialog(
            onDismissRequest = { askSpotify = false },
            title = { Text(stringResource(R.string.player_open_spotify_title)) },
            text = { Text(stringResource(R.string.player_open_spotify_body)) },
            confirmButton = {
                TextButton(onClick = {
                    askSpotify = false
                    SpotifyUris.open(context, ref.spotifyUri)
                }) { Text(stringResource(R.string.player_open_spotify_open)) }
            },
            dismissButton = {
                TextButton(onClick = { askSpotify = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

/**
 * What else the player has to say (DESIGN.md §6.1, §7.3): why it stopped, that the queue let
 * go for a song chosen in the Spotify app, or that Spotify plays on another device.
 */
@Composable
private fun PlayerNotes(state: PlayerConnection.State, song: PlayerConnection.Song, onPlayOnThisPhone: () -> Unit) {
    val note: @Composable (String, Color) -> Unit = { text, color ->
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        )
    }
    when {
        state.error != null -> note(state.error, MaterialTheme.colorScheme.error)

        state.status.letGo -> Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(stringResource(R.string.player_playing_in_spotify), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.player_playing_in_spotify_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        song.isStream && state.status.device != null -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        ) {
            Text(
                stringResource(R.string.player_playing_on, state.status.device),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onPlayOnThisPhone) { Text(stringResource(R.string.player_play_on_this_phone)) }
        }
    }
}

@Composable
private fun Controls(state: PlayerConnection.State, player: PlayerConnection, shuffleAlbums: Boolean) {
    Row(
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    ) {
        IconToggleButton(checked = state.shuffle, onCheckedChange = { player.toggleShuffle() }) {
            Icon(
                painterResource(R.drawable.ic_shuffle),
                stringResource(
                    when {
                        !state.shuffle -> R.string.player_shuffle_off

                        // Whole albums only shuffle a queue of several (MixedQueue).
                        shuffleAlbums && state.queue.mapTo(HashSet()) { it.album }.size > 1 ->
                            R.string.player_shuffle_albums

                        else -> R.string.player_shuffle_on
                    }
                )
            )
        }
        IconButton(onClick = { player.previous() }, modifier = Modifier.size(56.dp)) {
            Icon(painterResource(R.drawable.ic_skip_previous), stringResource(R.string.player_previous))
        }
        PlayPauseButton(state.showsPause, onClick = { player.playPause() }, size = 80.dp, iconSize = 36.dp)
        IconButton(onClick = { player.next() }, modifier = Modifier.size(56.dp)) {
            Icon(painterResource(R.drawable.ic_skip_next), stringResource(R.string.player_next))
        }
        IconToggleButton(checked = state.repeatMode != Player.REPEAT_MODE_OFF, onCheckedChange = {
            player.cycleRepeat()
        }) {
            Icon(
                painterResource(
                    if (state.repeatMode ==
                        Player.REPEAT_MODE_ONE
                    ) {
                        R.drawable.ic_repeat_one
                    } else {
                        R.drawable.ic_repeat
                    }
                ),
                stringResource(
                    when (state.repeatMode) {
                        Player.REPEAT_MODE_ALL -> R.string.player_repeat_all
                        Player.REPEAT_MODE_ONE -> R.string.player_repeat_one
                        else -> R.string.player_repeat_off
                    }
                )
            )
        }
    }
    Spacer(Modifier.height(8.dp))
}
