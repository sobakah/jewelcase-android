package io.github.sobakah.jewelcase.mobile.ui.player

import android.media.MediaRouter2
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.lyrics.crossesLine
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.playback.recentlyPlayedSongs
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyUris
import io.github.sobakah.jewelcase.mobile.ui.DetailRows
import io.github.sobakah.jewelcase.mobile.ui.LocalSongActions
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.components.ConfirmDialog
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.lasting
import io.github.sobakah.jewelcase.mobile.ui.components.rowHeight
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.rememberSongDetails
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** The player's pages, left to right: the details, the cover, the lyrics. */
private const val DETAILS = 0
private const val COVER = 1
internal const val LYRICS = 2

/**
 * The full player (DESIGN.md §7.3): output and ⋮ at the top; the cover with the title, the
 * lyrics to its right and the song's details to its left, as pages swiped between; the seek
 * bar and the controls; and the queue in a sheet whose top always shows along the bottom
 * (the owner's wishes). `BottomSheetScaffold` is `ExperimentalMaterial3Api` in Material3 1.5.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayer(
    state: PlayerConnection.State,
    /** Where the song is: read by the seek bar and the lyrics only. */
    position: () -> Long,
    player: PlayerConnection,
    onClose: () -> Unit,
    /** The setting: the player opens on the lyrics when they were shown last. */
    lyricsOpen: Boolean,
    onLyricsOpen: (Boolean) -> Unit
) {
    val song = state.current ?: return
    val container = (LocalContext.current.applicationContext as JewelcaseApplication).container
    val settings = container.settings
    val played by remember { container.library.dao.recentlyPlayedSongs() }.collectAsStateWithLifecycle(emptyList())
    val shuffleAlbums by settings.shuffleAlbums.collectAsStateWithLifecycle(false)
    val remaining by settings.showRemainingTime.collectAsStateWithLifecycle(true)
    // The shown lyrics' line starts: dragging the seek bar past one ticks (DESIGN.md §7.1).
    var lineTimes by remember(song.mediaId) { mutableStateOf(emptyList<Long>()) }
    val waiting = lasting(state.waiting)
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = if (lyricsOpen) LYRICS else COVER) { 3 }
    // The page shown is the player's own state, kept in the setting after it settles: waiting
    // for the setting to come back made the lyrics stop short before they slid in.
    var swiped by remember { mutableStateOf(false) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().drop(1).collect { page ->
            swiped = true
            if (page != DETAILS) onLyricsOpen(page == LYRICS)
        }
    }
    // The setting read late (just after the app started): follows it until the user swipes.
    LaunchedEffect(lyricsOpen) {
        if (!swiped && lyricsOpen && pager.settledPage == COVER) pager.scrollToPage(LYRICS)
    }
    val goTo: (Int) -> Unit = { page -> scope.launch { pager.animateScrollToPage(page) } }
    // Back from the details goes to the cover (the details are a look aside).
    BackHandler(enabled = pager.settledPage == DETAILS) { goTo(COVER) }

    val queue = rememberStandardBottomSheetState(skipHiddenState = true)
    val scaffold = rememberBottomSheetScaffoldState(bottomSheetState = queue)
    BackHandler(enabled = queue.targetValue == SheetValue.Expanded) { scope.launch { queue.partialExpand() } }
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var height by remember { mutableIntStateOf(0) }
    val queuePeek = QUEUE_HANDLE + queueTopHeight()
    val peek = with(LocalDensity.current) { queuePeek.toPx() + navigationBar.toPx() }
    // How far the queue is pulled up: 0 at its top showing, 1 open.
    val opened = {
        val travel = height - peek
        if (travel <= 0f) 0f else (1f - queue.requireOffsetOrNull() / travel).coerceIn(0f, 1f)
    }

    CoverTheme(song.coverKey, song.imageUrl) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize().testTag("full_player")) {
            BottomSheetScaffold(
                scaffoldState = scaffold,
                sheetPeekHeight = queuePeek + navigationBar,
                sheetContainerColor = QueueSheetColor(),
                sheetTonalElevation = 0.dp,
                sheetDragHandle = { QueueHandle() },
                sheetSwipeEnabled = true,
                containerColor = Color.Transparent,
                sheetContent = {
                    QueueTop(
                        next = state.upNext.firstOrNull(),
                        open = queue.targetValue == SheetValue.Expanded,
                        onClick = {
                            scope.launch {
                                if (queue.targetValue == SheetValue.Expanded) queue.partialExpand() else queue.expand()
                            }
                        }
                    )
                    // Open, the sheet takes the whole height (a short queue too); the list fades
                    // in as it comes up, so its top alone shows below the controls.
                    QueueList(
                        state,
                        player,
                        played,
                        onClearPlayed = { scope.launch { container.library.dao.clearRecentlyPlayed() } },
                        // From the first pull until it's down again.
                        open = queue.currentValue == SheetValue.Expanded || queue.targetValue == SheetValue.Expanded,
                        Modifier.weight(1f).graphicsLayer { alpha = opened() }
                    )
                },
                // Clear of the status bar, and of cutouts and a navigation bar at the sides (landscape).
                modifier = Modifier
                    .statusBarsPadding()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .onSizeChanged { height = it.height }
            ) {
                Column(Modifier.fillMaxSize().padding(bottom = queuePeek + navigationBar)) {
                    TopRow(song, onClose, onDetails = { goTo(DETAILS) }, Modifier.padding(horizontal = 24.dp))
                    BesideWhenWide(
                        pages = { modifier ->
                            PlayerPages(
                                pager,
                                song,
                                state,
                                position,
                                player,
                                onLineTimes = { lineTimes = it },
                                goTo = goTo,
                                modifier = modifier
                            )
                        }
                    ) {
                        PlayerNotes(state, song, waiting, onPlayOnThisPhone = player::playOnThisPhone)
                        SeekBar(
                            durationMs = state.durationMs,
                            playing = state.isPlaying,
                            waiting = waiting,
                            position = position,
                            lineTimes = lineTimes,
                            onLyrics = { pager.currentPage == LYRICS },
                            onSeek = player::seekTo,
                            remaining = remaining,
                            onToggleRemaining = { scope.launch { settings.setShowRemainingTime(!remaining) } }
                        )
                        Controls(state, player, shuffleAlbums)
                    }
                }
            }
        }
    }
}

/**
 * The [pages] with the [controls] below them, or beside them in a window wider than high
 * (landscape, DESIGN.md §7.8), where both don't fit one above the other.
 */
@Composable
private fun ColumnScope.BesideWhenWide(
    pages: @Composable (Modifier) -> Unit,
    controls: @Composable ColumnScope.() -> Unit
) {
    val window = LocalWindowInfo.current.containerSize
    if (window.width > window.height) {
        Row(Modifier.weight(1f).fillMaxWidth().padding(bottom = 8.dp)) {
            pages(Modifier.weight(1f).fillMaxHeight())
            Column(
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp),
                content = controls
            )
        }
    } else {
        pages(Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.padding(horizontal = 24.dp), content = controls)
    }
}

/**
 * The seek bar and the times under it. The only part of the player composed at every tick of
 * the position; while the thumb is dragged, it shows where the thumb is, not the song.
 */
@Composable
private fun SeekBar(
    durationMs: Long,
    playing: Boolean,
    waiting: Boolean,
    position: () -> Long,
    /** The shown lyrics' line starts: dragging past one ticks (DESIGN.md §7.1). */
    lineTimes: List<Long>,
    onLyrics: () -> Boolean,
    onSeek: (Long) -> Unit,
    remaining: Boolean,
    onToggleRemaining: () -> Unit
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val haptics = LocalHapticFeedback.current
    val duration = durationMs.coerceAtLeast(1)
    val fraction = dragging ?: (position().toFloat() / duration).coerceIn(0f, 1f)
    val slider = rememberSliderState()
    val spoken = stringResource(
        R.string.player_position,
        formatDuration((fraction * duration).toLong()),
        formatDuration(durationMs)
    )
    if (dragging == null) slider.value = fraction
    WavySeekBar(
        state = slider,
        playing = playing,
        waiting = waiting,
        onValueChange = {
            val from = ((dragging ?: fraction) * duration).toLong()
            if (onLyrics() &&
                crossesLine(lineTimes, from, (it * duration).toLong())
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            dragging = it
            slider.value = it
        },
        onValueChangeFinished = {
            dragging?.let { onSeek((it * duration).toLong()) }
            dragging = null
        },
        // TalkBack says where the song is ("0:23 of 3:41"), not a percentage.
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp).semantics {
            stateDescription = spoken
        }
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val shownMs = (fraction * duration).toLong()
        Text(formatDuration(shownMs), style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.weight(1f))
        EndTime(
            endTime(shownMs, durationMs, remaining),
            remaining,
            onToggle = onToggleRemaining
        )
    }
}

/**
 * The time after the seek bar: the song's length, or what is left ("−1:23"); a tap switches
 * (the desktop's `show-remaining-time`, kept in the settings).
 */
@Composable
private fun EndTime(text: String, remaining: Boolean, onToggle: () -> Unit) {
    Box(
        contentAlignment = Alignment.CenterEnd,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clickable(
                interactionSource = null,
                indication = null,
                onClickLabel = stringResource(
                    if (remaining) R.string.player_show_length else R.string.player_show_remaining
                ),
                onClick = onToggle
            )
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/** The length, or what is left of it after [positionMs] ("−1:23"; Jewelcase's `end_time`). */
internal fun endTime(positionMs: Long, durationMs: Long, remaining: Boolean): String =
    if (remaining) "−" + formatDuration((durationMs - positionMs).coerceAtLeast(0)) else formatDuration(durationMs)

/** The sheet's offset from the top, or the bottom (closed) before it is laid out. */
@OptIn(ExperimentalMaterial3Api::class)
private fun SheetState.requireOffsetOrNull(): Float = try {
    requireOffset()
} catch (_: IllegalStateException) {
    Float.MAX_VALUE
}

/** The details, the cover and the lyrics as pages ([PlayerPager]). */
@Composable
private fun PlayerPages(
    pager: PagerState,
    song: PlayerConnection.Song,
    state: PlayerConnection.State,
    position: () -> Long,
    player: PlayerConnection,
    onLineTimes: (List<Long>) -> Unit,
    goTo: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    PlayerPager(pager, modifier) { page ->
        Box(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            when (page) {
                DETAILS -> Column(Modifier.fillMaxSize()) {
                    PageHeader(song, onBack = { goTo(COVER) })
                    SongDetailsPage(song, Modifier.weight(1f))
                }

                COVER -> CoverPage(pager, song, playing = state.showsPause, goTo = goTo)

                else -> Column(Modifier.fillMaxSize()) {
                    PageHeader(song, onBack = { goTo(COVER) })
                    LyricsView(
                        song,
                        position,
                        onSeek = player::seekTo,
                        modifier = Modifier.weight(1f),
                        onLineTimes = onLineTimes
                    )
                }
            }
        }
    }
}

/** Close, "Now Playing", the system's output switcher (`MediaRouter2`, API 34) and the song's ⋮. */
@Composable
private fun TopRow(song: PlayerConnection.Song, onClose: () -> Unit, onDetails: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val ref = song.ref()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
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
            addSongs = song.queueSong()?.let(::listOf),
            // The player's details are its page to the left, not the sheet.
            onDetails = onDetails,
            coverKey = song.coverKey,
            imageUrl = song.imageUrl
        )
    }
}

/** Above the lyrics and the details: the small cover (a tap brings the large one back), title and artist. */
@Composable
private fun PageHeader(song: PlayerConnection.Song, onBack: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
    ) {
        Cover(
            song.coverKey,
            RoundedCornerShape(12.dp),
            Modifier.size(64.dp).clickable(onClickLabel = stringResource(R.string.player_show_cover), onClick = onBack),
            imageUrl = song.imageUrl
        )
        Column(Modifier.weight(1f)) { TitleAndArtist(song) }
    }
}

/** The song's details as the lyrics show: a column of labels and values (the file's, or Spotify's). */
@Composable
private fun SongDetailsPage(song: PlayerConnection.Song, modifier: Modifier = Modifier) {
    val details = rememberSongDetails(song.ref()) ?: return
    DetailRows(details, modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp))
}

/**
 * The cover page: the cover, which leans a little as it is swiped away and shrinks a little
 * while paused (as Google's players do), and the title. Labels at the cover's bottom corners
 * say which way leads where: after a tap on the cover, and while it is swiped; past the line
 * a tick, and the label grows (letting go turns the page). A tap on a shown label turns to its
 * page too (the owner). TalkBack has both as the cover's actions.
 */
@Composable
internal fun CoverPage(pager: PagerState, song: PlayerConnection.Song, playing: Boolean, goTo: (Int) -> Unit) {
    val motion = MaterialTheme.motionScheme
    val haptics = LocalHapticFeedback.current
    // Where the cover is: 0 in place, towards 1 swiped to the lyrics, towards -1 to the details.
    val position = { pager.currentPage - COVER + pager.currentPageOffsetFraction }
    var tapped by remember { mutableIntStateOf(0) }
    var hinting by remember { mutableStateOf(false) }
    LaunchedEffect(tapped) {
        if (tapped == 0) return@LaunchedEffect
        hinting = true
        delay(HINT_MS)
        hinting = false
    }
    val swiping = pager.isScrollInProgress && pager.settledPage == COVER
    val hint by animateFloatAsState(if (hinting || swiping) 1f else 0f, motion.fastEffectsSpec(), label = "hint")
    // A label takes taps while it can be seen, its fade out included (not only while it's meant
    // to show): a tap on a fading label turns the page instead of showing the labels again.
    val labelsTappable by remember { derivedStateOf { hint > 0f } }
    // Past the line one way or the other: a tick when it is crossed.
    var armed by remember { mutableIntStateOf(0) }
    LaunchedEffect(pager) {
        snapshotFlow {
            val at = position()
            when {
                pager.settledPage != COVER || !pager.isScrollInProgress -> 0
                at >= SNAP_THRESHOLD -> 1
                at <= -SNAP_THRESHOLD -> -1
                else -> 0
            }
        }.distinctUntilChanged().collect { side ->
            if (side != 0) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            armed = side
        }
    }
    val size by animateFloatAsState(if (playing) 1f else PAUSED_SCALE, motion.slowSpatialSpec(), label = "cover size")
    val lyricsLabel = stringResource(R.string.player_show_lyrics)
    val detailsLabel = stringResource(R.string.player_show_details)
    val hintLabel = stringResource(R.string.player_show_hints)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize()) {
        // Square in what the title leaves: as wide as the page, or as high as the room (landscape).
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = 8.dp)
        ) {
            Box(
                Modifier
                    .widthIn(max = 400.dp)
                    .aspectRatio(1f)
                    .testTag("player_cover")
                    .graphicsLayer {
                        val at = position()
                        rotationZ = -at * TILT
                        val scale = size * (1f - abs(at) * SWIPE_SHRINK)
                        scaleX = scale
                        scaleY = scale
                    }
                    .clickable(interactionSource = null, indication = null, onClickLabel = hintLabel) { tapped++ }
                    .semantics {
                        customActions = listOf(
                            CustomAccessibilityAction(lyricsLabel) {
                                goTo(LYRICS)
                                true
                            },
                            CustomAccessibilityAction(detailsLabel) {
                                goTo(DETAILS)
                                true
                            }
                        )
                    }
            ) {
                Cover(
                    song.coverKey,
                    RoundedCornerShape(28.dp),
                    Modifier.fillMaxSize(),
                    imageUrl = song.imageUrl,
                    large = true
                )
                CoverHint(
                    R.string.menu_details,
                    R.drawable.ic_keyboard_arrow_right,
                    iconFirst = false,
                    shown = { hint },
                    armed = armed < 0,
                    onClick = { goTo(DETAILS) }.takeIf { labelsTappable },
                    modifier = Modifier.align(Alignment.BottomStart).padding(12.dp)
                )
                CoverHint(
                    R.string.player_lyrics,
                    R.drawable.ic_keyboard_arrow_left,
                    iconFirst = true,
                    shown = { hint },
                    armed = armed > 0,
                    onClick = { goTo(LYRICS) }.takeIf { labelsTappable },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)
                )
            }
        }
        TitleAndArtist(song)
    }
}

/**
 * A label on the cover: which way to swipe, and what comes. Grows a little once armed. While
 * shown ([onClick] not null) a tap turns to its page; hidden, taps go to the cover.
 */
@Composable
private fun CoverHint(
    label: Int,
    arrow: Int,
    iconFirst: Boolean,
    shown: () -> Float,
    armed: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val grow by animateFloatAsState(
        if (armed) ARMED_SCALE else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "hint armed"
    )
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = HINT_ALPHA),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
            .graphicsLayer {
                alpha = shown()
                scaleX = grow
                scaleY = grow
            }
            .then(
                if (onClick == null) {
                    Modifier
                } else {
                    // TalkBack has the cover's actions instead (the label shows only for a while).
                    Modifier.clip(CircleShape).clickable(onClick = onClick).clearAndSetSemantics {}
                }
            )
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

/** The queue sheet's handle. */
@Composable
private fun QueueHandle() {
    Box(
        Modifier
            .padding(top = 8.dp, bottom = 4.dp)
            .size(width = 32.dp, height = 4.dp)
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = HANDLE_ALPHA), CircleShape)
    )
}

/**
 * The queue sheet's top, which always shows along the bottom of the player: the next song
 * with its cover (or just *Queue* when none follows); *Queue* once the sheet is open. A tap
 * opens or closes the sheet; so does dragging it.
 */
@Composable
private fun QueueTop(next: PlayerConnection.Song?, open: Boolean, onClick: () -> Unit) {
    val turn by animateFloatAsState(
        if (open) 180f else 0f,
        MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "chevron"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(queueTopHeight())
            .clickable(
                onClickLabel = stringResource(if (open) R.string.player_close_queue else R.string.player_open_queue),
                onClick = onClick
            )
            .padding(start = 24.dp, end = 16.dp)
            .testTag("queue_top")
    ) {
        Icon(painterResource(R.drawable.ic_queue_music), contentDescription = null)
        AnimatedContent(
            targetState = if (open) null else next,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            contentKey = { it?.uid },
            label = "queue top",
            modifier = Modifier.weight(1f)
        ) { shown ->
            if (shown == null) {
                Text(stringResource(R.string.player_queue), style = MaterialTheme.typography.titleMedium)
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.player_queue_next),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            listOfNotNull(shown.title, shown.artist).joinToString(" · "),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Cover(shown.coverKey, RoundedCornerShape(8.dp), Modifier.size(40.dp), imageUrl = shown.imageUrl)
                }
            }
        }
        Icon(
            painterResource(R.drawable.ic_keyboard_arrow_up),
            contentDescription = null,
            modifier = Modifier.rotate(turn)
        )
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
        ConfirmDialog(
            stringResource(R.string.player_open_spotify_title),
            stringResource(R.string.player_open_spotify_body),
            R.string.player_open_spotify_open,
            onDismiss = { askSpotify = false }
        ) { SpotifyUris.open(context, ref.spotifyUri) }
    }
}

/**
 * What else the player has to say (DESIGN.md §6.1, §7.3): why it stopped, that the queue let
 * go for a song chosen in the Spotify app, that Spotify hasn't the song playing yet, or that it
 * plays on another device.
 */
@Composable
private fun PlayerNotes(
    state: PlayerConnection.State,
    song: PlayerConnection.Song,
    waiting: Boolean,
    onPlayOnThisPhone: () -> Unit
) {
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

        waiting -> note(
            stringResource(R.string.player_waiting_for_spotify),
            MaterialTheme.colorScheme.onSurfaceVariant
        )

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
        PlayPauseButton(
            state.showsPause,
            state.waiting,
            onClick = { player.playPause() },
            size = 80.dp,
            iconSize = 36.dp
        )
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

/** The queue sheet's top row, below its handle ([QUEUE_HANDLE]). */
@Composable
private fun queueTopHeight() =
    rowHeight(64.dp, MaterialTheme.typography.labelMedium, MaterialTheme.typography.bodyLarge)
private val QUEUE_HANDLE = 16.dp

/** Degrees the cover leans, and how much it shrinks, swiped a whole page away. */
private const val TILT = 8f
private const val SWIPE_SHRINK = 0.12f
private const val PAUSED_SCALE = 0.9f
private const val ARMED_SCALE = 1.12f
private const val HINT_ALPHA = 0.9f
private const val HANDLE_ALPHA = 0.4f
internal const val HINT_MS = 2500L
