package io.github.sobakah.jewelcase.mobile.ui.player

import android.media.MediaRouter2
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.IntOffset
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The full player (DESIGN.md §7.3): output and ⋮ at the top, the cover, title, seek bar, the
 * controls, and the queue's bar along the bottom. A flick of the cover to the left shows the
 * lyrics in its place (a flick to the right, or a tap on the small cover, brings it back); a
 * flick to the right shows a library song's details (the owner's wishes).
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
    val actions = LocalSongActions.current
    val ref = song.ref()
    // Details are a library file's (Jewelcase's track details): a song streamed from Spotify has none.
    val showDetails = ref.trackId?.let { id -> actions?.let { { it.showDetails(id) } } }

    CoverTheme(song.coverKey, song.imageUrl) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize().testTag("full_player")) {
            Column(Modifier.fillMaxSize()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                        )
                        .padding(horizontal = 24.dp)
                ) {
                    TopRow(song, onClose)
                    // The cover and the lyrics take turns, sliding the way the flick went.
                    AnimatedContent(
                        targetState = lyricsOpen,
                        transitionSpec = {
                            val spec = spring<IntOffset>(dampingRatio = SLIDE_DAMPING, stiffness = SLIDE_STIFFNESS)
                            if (targetState) {
                                (slideInHorizontally(spec) { it } + fadeIn()) togetherWith
                                    (slideOutHorizontally(spec) { -it } + fadeOut())
                            } else {
                                (slideInHorizontally(spec) { -it } + fadeIn()) togetherWith
                                    (slideOutHorizontally(spec) { it } + fadeOut())
                            }
                        },
                        label = "cover or lyrics",
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) { lyrics ->
                        if (lyrics) {
                            Column(Modifier.fillMaxSize()) {
                                LyricsHeader(song, onClose = { onLyricsOpen(false) })
                                FlickBack(onBack = { onLyricsOpen(false) }, modifier = Modifier.weight(1f)) {
                                    LyricsView(
                                        song,
                                        state.positionMs,
                                        onSeek = player::seekTo,
                                        modifier = Modifier.fillMaxSize(),
                                        onLineTimes = { lineTimes = it }
                                    )
                                }
                            }
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Spacer(Modifier.weight(1f))
                                SwipeCover(
                                    song,
                                    playing = state.showsPause,
                                    onLyrics = { onLyricsOpen(true) },
                                    onDetails = showDetails
                                )
                                Spacer(Modifier.weight(1f))
                                TitleAndArtist(song)
                            }
                        }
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
                        Text(
                            "−" + formatDuration(state.durationMs - shownMs),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Controls(state, player, shuffleAlbums)
                }
                QueueBar(state.upNext.firstOrNull(), onOpen = { queueOpen = true })
            }
        }
        if (queueOpen) QueueSheet(state, player, onDismiss = { queueOpen = false })
    }
}

/** Close, "Now Playing", the system's output switcher (`MediaRouter2`, API 34) and the song's ⋮. */
@Composable
private fun TopRow(song: PlayerConnection.Song, onClose: () -> Unit) {
    val context = LocalContext.current
    val ref = song.ref()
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
        WithTooltip(R.string.player_output) {
            IconButton(onClick = { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }) {
                Icon(painterResource(R.drawable.ic_media_output), stringResource(R.string.player_output))
            }
        }
        SongMenu(
            ref,
            onPlayNext = null,
            onAddToQueue = null,
            onOpenInSpotify = ref.spotifyUri?.let { uri -> { SpotifyUris.open(context, uri) } },
            addSongs = song.queueSong()?.let(::listOf)
        )
    }
}

/** Above the lyrics: the small cover (a tap brings the large one back), title and artist. */
@Composable
private fun LyricsHeader(song: PlayerConnection.Song, onClose: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
    ) {
        Cover(
            song.coverKey,
            RoundedCornerShape(12.dp),
            Modifier.size(64.dp).clickable(
                onClickLabel = stringResource(R.string.player_hide_lyrics),
                onClick = onClose
            ),
            imageUrl = song.imageUrl
        )
        Column(Modifier.weight(1f)) { TitleAndArtist(song) }
    }
}

/** A flick to the right (from the lyrics back to the cover): the content follows the finger a little. */
@Composable
private fun FlickBack(onBack: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val far = with(LocalDensity.current) { FLICK_DISTANCE.toPx() }
    val fast = with(LocalDensity.current) { FLICK_VELOCITY.toPx() }
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    Box(
        modifier
            .graphicsLayer { translationX = offset.value }
            .draggable(
                rememberDraggableState { dx ->
                    scope.launch { offset.snapTo((offset.value + dx * FOLLOW).coerceAtLeast(0f)) }
                },
                Orientation.Horizontal,
                onDragStopped = { velocity ->
                    if (offset.value > far * FOLLOW || velocity > fast) onBack()
                    offset.animateTo(0f, spring)
                }
            )
    ) { content() }
}

/**
 * The cover, which follows a sideways drag and springs back: far or fast enough to the left
 * shows the lyrics, to the right the details. Labels on its sides say so when the player
 * opens (and when it comes back from the lyrics) and while it is dragged; the first time in a
 * run of the app it nudges to the left. It
 * shrinks a little while paused, as Google's players do. TalkBack has both as actions.
 */
@Composable
private fun SwipeCover(song: PlayerConnection.Song, playing: Boolean, onLyrics: () -> Unit, onDetails: (() -> Unit)?) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val density = LocalDensity.current
    val far = with(density) { FLICK_DISTANCE.toPx() }
    val fast = with(density) { FLICK_VELOCITY.toPx() }
    val nudge = with(density) { NUDGE.toPx() }
    val motion = MaterialTheme.motionScheme
    val haptics = LocalHapticFeedback.current
    var hinting by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (!nudged) {
            nudged = true
            delay(NUDGE_DELAY_MS)
            offset.animateTo(-nudge, motion.fastSpatialSpec())
            offset.animateTo(0f, motion.defaultSpatialSpec())
        }
        delay(HINT_MS)
        hinting = false
    }
    val hint by animateFloatAsState(if (hinting) 1f else 0f, motion.slowEffectsSpec(), label = "hint")
    val size by animateFloatAsState(if (playing) 1f else PAUSED_SCALE, motion.slowSpatialSpec(), label = "cover size")
    // Past the line, a tick: letting go now opens it.
    var armed by remember { mutableFloatStateOf(0f) }
    val lyricsLabel = stringResource(R.string.player_show_lyrics)
    val detailsLabel = stringResource(R.string.player_show_details)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .semantics {
                customActions = listOfNotNull(
                    CustomAccessibilityAction(lyricsLabel) {
                        onLyrics()
                        true
                    },
                    onDetails?.let {
                        CustomAccessibilityAction(detailsLabel) {
                            it()
                            true
                        }
                    }
                )
            }
            .draggable(
                rememberDraggableState { dx ->
                    // Towards the details only when there are some; the cover lags the finger.
                    val step = if (onDetails == null && offset.value + dx > 0f) dx * RESIST else dx * FOLLOW
                    val next = offset.value + step
                    val side = when {
                        next <= -far * FOLLOW -> -1f
                        next >= far * FOLLOW && onDetails != null -> 1f
                        else -> 0f
                    }
                    if (side != armed) {
                        if (side != 0f) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        armed = side
                    }
                    scope.launch { offset.snapTo(next) }
                },
                Orientation.Horizontal,
                onDragStopped = { velocity ->
                    when {
                        offset.value <= -far * FOLLOW || velocity < -fast -> onLyrics()
                        onDetails != null && (offset.value >= far * FOLLOW || velocity > fast) -> onDetails()
                    }
                    armed = 0f
                    offset.animateTo(0f, motion.defaultSpatialSpec(), initialVelocity = velocity * FOLLOW)
                }
            )
    ) {
        Cover(
            song.coverKey,
            RoundedCornerShape(28.dp),
            Modifier.fillMaxSize().graphicsLayer {
                translationX = offset.value
                rotationZ = offset.value / this.size.width * TILT
                scaleX = size
                scaleY = size
            },
            imageUrl = song.imageUrl,
            large = true
        )
        val pull = { sign: Float -> (offset.value * sign / (far * FOLLOW)).coerceIn(0f, 1f) }
        CoverHint(
            R.string.player_lyrics,
            R.drawable.ic_keyboard_arrow_left,
            iconFirst = true,
            shown = { maxOf(hint, pull(-1f)) },
            armed = { armed < 0f },
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp)
        )
        if (onDetails != null) {
            CoverHint(
                R.string.menu_details,
                R.drawable.ic_keyboard_arrow_right,
                iconFirst = false,
                shown = { maxOf(hint, pull(1f)) },
                armed = { armed > 0f },
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp)
            )
        }
    }
}

/** A label on the cover's side: which way to flick, and what comes. Grows a little once armed. */
@Composable
private fun CoverHint(
    label: Int,
    arrow: Int,
    iconFirst: Boolean,
    shown: () -> Float,
    armed: () -> Boolean,
    modifier: Modifier = Modifier
) {
    val grow by animateFloatAsState(
        if (armed()) ARMED_SCALE else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "hint armed"
    )
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = HINT_ALPHA),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.graphicsLayer {
            alpha = shown()
            scaleX = grow
            scaleY = grow
        }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            // Read by TalkBack as the cover's actions instead.
            if (iconFirst) Icon(painterResource(arrow), null, Modifier.size(18.dp))
            Text(
                stringResource(label),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
            if (!iconFirst) Icon(painterResource(arrow), null, Modifier.size(18.dp))
        }
    }
}

/**
 * Along the bottom of the player, edge to edge: the queue, saying which song comes next (or
 * just *Queue* when none does). A tap or a flick up opens it.
 */
@Composable
private fun QueueBar(next: PlayerConnection.Song?, onOpen: () -> Unit) {
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }
    val fast = with(LocalDensity.current) { FLICK_VELOCITY.toPx() }
    val far = with(LocalDensity.current) { QUEUE_PULL.toPx() }
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = pull.value }
            .clickable(onClickLabel = stringResource(R.string.player_open_queue), onClick = onOpen)
            .draggable(
                rememberDraggableState { dy ->
                    scope.launch { pull.snapTo((pull.value + dy * FOLLOW).coerceAtMost(0f)) }
                },
                Orientation.Vertical,
                onDragStopped = { velocity ->
                    if (pull.value < -far * FOLLOW || velocity < -fast) onOpen()
                    pull.animateTo(0f, spring)
                }
            )
            .testTag("queue_bar")
    ) {
        Column(Modifier.navigationBarsPadding()) {
            // A sheet's handle: the queue comes up from here.
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 8.dp)
                    .size(width = 32.dp, height = 4.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = HANDLE_ALPHA), CircleShape)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)
            ) {
                Icon(painterResource(R.drawable.ic_queue_music), contentDescription = null)
                if (next == null) {
                    Text(
                        stringResource(R.string.player_queue),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.player_queue_next),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            listOfNotNull(next.title, next.artist).joinToString(" · "),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Cover(next.coverKey, RoundedCornerShape(8.dp), Modifier.size(40.dp), imageUrl = next.imageUrl)
                }
                Icon(painterResource(R.drawable.ic_keyboard_arrow_up), contentDescription = null)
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

/**
 * Repeat, previous, play, next, shuffle (repeat first: the owner's order). Repeat and shuffle
 * fill and turn from round to square while on, so they show in any cover's colours (an outline
 * colour alone didn't, with a white accent). `FilledIconToggleButton` with shapes is
 * `ExperimentalMaterial3ExpressiveApi` in Material3 1.5.
 */
@Composable
private fun Controls(state: PlayerConnection.State, player: PlayerConnection, shuffleAlbums: Boolean) {
    Row(
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    ) {
        ModeToggle(
            checked = state.repeatMode != Player.REPEAT_MODE_OFF,
            onToggle = { player.cycleRepeat() },
            icon = if (state.repeatMode == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
            description = stringResource(
                when (state.repeatMode) {
                    Player.REPEAT_MODE_ALL -> R.string.player_repeat_all
                    Player.REPEAT_MODE_ONE -> R.string.player_repeat_one
                    else -> R.string.player_repeat_off
                }
            )
        )
        IconButton(onClick = { player.previous() }, modifier = Modifier.size(56.dp)) {
            Icon(painterResource(R.drawable.ic_skip_previous), stringResource(R.string.player_previous))
        }
        PlayPauseButton(state.showsPause, onClick = { player.playPause() }, size = 80.dp, iconSize = 36.dp)
        IconButton(onClick = { player.next() }, modifier = Modifier.size(56.dp)) {
            Icon(painterResource(R.drawable.ic_skip_next), stringResource(R.string.player_next))
        }
        ModeToggle(
            checked = state.shuffle,
            onToggle = { player.toggleShuffle() },
            icon = R.drawable.ic_shuffle,
            description = stringResource(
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
    Spacer(Modifier.height(16.dp))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModeToggle(checked: Boolean, onToggle: () -> Unit, icon: Int, description: String) {
    val haptics = LocalHapticFeedback.current
    FilledIconToggleButton(
        checked = checked,
        onCheckedChange = {
            haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onToggle()
        },
        shapes = IconButtonDefaults.toggleableShapes(),
        colors = IconButtonDefaults.filledIconToggleButtonColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        modifier = Modifier.size(48.dp)
    ) {
        Icon(painterResource(icon), description)
    }
}

/** The first player opened in a run of the app nudges its cover (the hint to flick it). */
private var nudged = false

/** How far, or how fast (per second), a flick has to go. */
private val FLICK_DISTANCE = 96.dp
private val FLICK_VELOCITY = 600.dp

/** How far up the queue's bar has to be pulled. */
private val QUEUE_PULL = 48.dp
private val NUDGE = 28.dp

/** How much of the finger's way the cover follows (and towards no details). */
private const val FOLLOW = 0.6f
private const val RESIST = 0.15f

/** Degrees the cover leans at a whole width's drag. */
private const val TILT = 10f
private const val PAUSED_SCALE = 0.9f
private const val ARMED_SCALE = 1.12f
private const val HINT_ALPHA = 0.9f
private const val HANDLE_ALPHA = 0.4f
private const val NUDGE_DELAY_MS = 700L
private const val HINT_MS = 3500L

/** The cover and the lyrics swap with a spring that settles without bouncing far. */
private const val SLIDE_DAMPING = 0.8f
private const val SLIDE_STIFFNESS = 380f
