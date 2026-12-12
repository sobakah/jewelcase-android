package io.github.sobakah.jewelcase.mobile.ui

import android.widget.Toast
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyEdits
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState
import io.github.sobakah.jewelcase.mobile.ui.components.UpdateBanner
import io.github.sobakah.jewelcase.mobile.ui.components.UpdateDialog
import io.github.sobakah.jewelcase.mobile.ui.player.FullPlayer
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.player.MiniPlayer
import io.github.sobakah.jewelcase.mobile.ui.player.PlayerLayers
import io.github.sobakah.jewelcase.mobile.ui.playlists.AddToPlaylistSheet
import io.github.sobakah.jewelcase.mobile.ui.settings.SettingsScreen
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** A flick faster than this (per second) opens or closes the player, however far it was dragged (as Material's sheets). */
private val FLING_VELOCITY = 125.dp

/** A drag this long opens or closes the player too, however slow. */
private val DRAG_DISTANCE = 56.dp

/** How much a tab shrinks under the back gesture that leads to the Library. */
private const val TAB_BACK_SHRINK = 0.08f

/** How far a tab moves the finger's way under that gesture. */
private val TAB_BACK_SHIFT = 24.dp

/** How far the back gesture pulls the full player before letting go (of the way to the mini player). */
private const val BACK_PULL = 0.2f

/** The navigation bar's destinations (DESIGN.md §7.2), in the bar's order. */
enum class Destination(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int,
    @StringRes val emptyTitle: Int,
    @StringRes val emptyBody: Int
) {
    Playlists(
        R.string.nav_playlists,
        R.drawable.ic_queue_music,
        R.drawable.ic_queue_music,
        R.string.playlists_empty_title,
        R.string.playlists_empty_body
    ),
    Library(
        R.string.nav_library,
        R.drawable.ic_library_music,
        R.drawable.ic_library_music_filled,
        R.string.library_empty_title,
        R.string.library_empty_body
    ),
    Search(
        R.string.nav_search,
        R.drawable.ic_search,
        R.drawable.ic_search,
        R.string.search_empty_title,
        R.string.search_empty_body
    )
}

@Composable
fun JewelcaseApp() {
    val context = LocalContext.current
    // What the changes to Spotify playlists have to say, wherever one is (DESIGN.md §5.5).
    val resources = LocalResources.current
    LaunchedEffect(Unit) {
        val edits = (context.applicationContext as JewelcaseApplication).container.spotifyEdits
        edits.messages.collect { message ->
            val text = when (message) {
                is SpotifyEdits.Message.Merged -> resources.getString(R.string.spotify_edit_merged, message.playlist)
                is SpotifyEdits.Message.Refused -> resources.getString(R.string.spotify_edit_refused, message.playlist)
            }
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }
    val container = (context.applicationContext as JewelcaseApplication).container
    val player = container.player
    val playerState by player.state.collectAsStateWithLifecycle()
    // Read only inside what shows it (a lambda), so its ticks don't compose the app again.
    val positionState = player.position.collectAsStateWithLifecycle()
    val position = remember(positionState) { { positionState.value } }
    // The app opens on the Library, in the middle of the bar (the owner's choice, 2026-11-23).
    var current by rememberSaveable { mutableStateOf(Destination.Library) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    // Kept across restarts (Jewelcase's lyrics-pane-open).
    val lyricsOpen by container.settings.lyricsOpen.collectAsStateWithLifecycle(false)
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    // A page asked for from outside the tab (the player's menu): the tab's PageNav opens it.
    var pageAsked by remember { mutableStateOf<PageKey?>(null) }
    var detailsOf by rememberSaveable(stateSaver = SongRefSaver) { mutableStateOf<SongRef?>(null) }
    // A newer release of the app (DESIGN.md §3.3): its banner, and what's new in it.
    val updates = container.updates
    val offered by updates.offered.collectAsStateWithLifecycle(null)
    val updateState by updates.state.collectAsStateWithLifecycle()
    var updateOpen by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf<List<QueueSong>?>(null) }
    val scope = rememberCoroutineScope()
    // How far the player is open: 0 the mini player, 1 the full player (DESIGN.md §7.1). Drags,
    // taps and the back gesture all move this one value.
    val expansion = remember { Animatable(if (playerOpen) 1f else 0f) }
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val setOpen: (Boolean) -> Unit = { open ->
        playerOpen = open
        scope.launch { expansion.animateTo(if (open) 1f else 0f, spatial) }
    }
    // The mini player's place in the window, and the window's height: the container grows from one to the other.
    var miniBounds by remember { mutableStateOf<Rect?>(null) }
    var windowHeight by remember { mutableIntStateOf(0) }
    // Touched: the full player is composed (unseen) before the drag starts, so the first frames
    // of the drag don't wait for it.
    var touched by remember { mutableStateOf(false) }
    val travel = (miniBounds?.top ?: windowHeight.toFloat()).coerceAtLeast(1f)
    val dragState = rememberDraggableState { dy ->
        scope.launch { expansion.snapTo((expansion.value - dy / travel).coerceIn(0f, 1f)) }
    }
    val fling = with(LocalDensity.current) { FLING_VELOCITY.toPx() }
    val far = with(LocalDensity.current) { DRAG_DISTANCE.toPx() }
    // Where the drag started: a drag far enough opens or closes, however slow.
    var dragStart by remember { mutableFloatStateOf(0f) }
    val settle: (Float) -> Unit = { velocity ->
        val moved = (expansion.value - dragStart) * travel
        setOpen(
            when {
                velocity < -fling -> true
                velocity > fling -> false
                moved > far -> true
                moved < -far -> false
                else -> dragStart > 0.5f
            }
        )
    }
    val songActions = remember(container) {
        SongActions(
            container.songLinks,
            scope,
            goTo = { page ->
                setOpen(false)
                settingsOpen = false
                pageAsked = page
            },
            showDetails = { detailsOf = it },
            addToPlaylist = { adding = it },
            unanswered = { unansweredToast(context) }
        )
    }
    var settingsBack by remember { mutableFloatStateOf(0f) }
    // The edge the back gesture came from: what it moves goes the finger's way.
    var settingsEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var tabEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    LaunchedEffect(settingsOpen) { if (settingsOpen) settingsEdge = BackEventCompat.EDGE_LEFT }
    // Back on another tab's first page goes to the Library, and only there closes the app (the
    // owner's wish). Registered before the tabs' pages, so a page's own back comes first.
    var tabBack by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = current != Destination.Library) { progress ->
        try {
            progress.collect {
                tabBack = it.progress
                tabEdge = it.swipeEdge
            }
            current = Destination.Library
        } finally {
            tabBack = 0f
        }
    }

    CompositionLocalProvider(LocalPlayer provides player, LocalSongActions provides songActions) {
        Box(Modifier.onSizeChanged { windowHeight = it.height }) {
            Scaffold(
                bottomBar = {
                    Column {
                        offered?.let {
                            UpdateBanner(it, onOpen = { updateOpen = true }, onLater = updates::later)
                        }
                        MiniPlayer(
                            playerState,
                            position,
                            onOpen = { setOpen(true) },
                            onPlayPause = player::playPause,
                            onNext = { player.next() },
                            modifier = Modifier
                                .onGloballyPositioned { miniBounds = it.boundsInRoot() }
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        touched = true
                                        waitForUpOrCancellation()
                                        touched = false
                                    }
                                }
                                // Hidden while the growing container draws it.
                                .graphicsLayer { alpha = if (expansion.value > 0f) 0f else 1f }
                                .draggable(
                                    dragState,
                                    Orientation.Vertical,
                                    onDragStarted = { dragStart = expansion.value },
                                    onDragStopped = { settle(it) }
                                )
                        )
                        ShortNavigationBar {
                            Destination.entries.forEach { destination ->
                                val selected = destination == current
                                ShortNavigationBarItem(
                                    selected = selected,
                                    onClick = { current = destination },
                                    icon = {
                                        Icon(
                                            painter = painterResource(
                                                if (selected) destination.selectedIcon else destination.icon
                                            ),
                                            contentDescription = null
                                        )
                                    },
                                    label = { Text(stringResource(destination.label)) }
                                )
                            }
                        }
                    }
                }
            ) { padding ->
                val modifier = Modifier.padding(padding).testTag("screen_${current.name}")
                when (current) {
                    // Their screens have top app bars, which keep clear of the status bar themselves.
                    Destination.Playlists, Destination.Library, Destination.Search -> key(current) {
                        PageNav(
                            home = when (current) {
                                Destination.Playlists -> PageKey.PlaylistsHome
                                Destination.Search -> PageKey.SearchHome
                                else -> PageKey.Home
                            },
                            openSettings = { settingsOpen = true },
                            pageAsked = pageAsked,
                            onPageOpened = { pageAsked = null },
                            modifier = Modifier.padding(bottom = padding.calculateBottomPadding())
                                .graphicsLayer {
                                    // The tab shrinks a little with the back gesture to the Library.
                                    val scale = 1f - tabBack * TAB_BACK_SHRINK
                                    scaleX = scale
                                    scaleY = scale
                                    // …and leans the finger's way.
                                    val sign = if (tabEdge == BackEventCompat.EDGE_RIGHT) -1 else 1
                                    translationX = sign * tabBack * TAB_BACK_SHIFT.toPx()
                                }
                                .testTag("screen_${current.name}")
                        )
                    }

                    else -> EmptyState(
                        icon = painterResource(current.selectedIcon),
                        title = stringResource(current.emptyTitle),
                        body = stringResource(current.emptyBody),
                        modifier = modifier
                    )
                }
            }
            AnimatedVisibility(
                visible = settingsOpen,
                enter = slideInHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()) { it },
                exit = slideOutHorizontally(MaterialTheme.motionScheme.fastSpatialSpec()) {
                    if (settingsEdge == BackEventCompat.EDGE_RIGHT) -it else it
                }
            ) {
                // Predictive back: Settings slides with the gesture, the way the finger goes, like the pages.
                PredictiveBackHandler(enabled = settingsOpen) { progress ->
                    try {
                        progress.collect {
                            settingsBack = it.progress
                            settingsEdge = it.swipeEdge
                        }
                        settingsOpen = false
                    } catch (e: CancellationException) {
                        settingsBack = 0f
                        // Taken back: Settings' own arrow then closes it to the right again.
                        settingsEdge = BackEventCompat.EDGE_LEFT
                        throw e
                    }
                }
                Box(
                    Modifier.graphicsLayer {
                        val sign = if (settingsEdge == BackEventCompat.EDGE_RIGHT) -1 else 1
                        translationX = sign * settingsBack * size.width
                    }
                ) {
                    SettingsScreen(onClose = { settingsOpen = false })
                }
            }
            val p = expansion.value
            if ((p > 0f || touched) && playerState.current != null) {
                // The container transform: from the mini player's bounds to the whole window.
                val from = miniBounds ?: Rect(0f, windowHeight.toFloat(), 0f, windowHeight.toFloat())
                val top = from.top * (1f - p)
                val bottom = from.bottom + (windowHeight - from.bottom) * p
                val density = LocalDensity.current
                PredictiveBackHandler(enabled = playerOpen) { progress ->
                    try {
                        // The player follows the gesture down a little, then shrinks into the mini player.
                        progress.collect { expansion.snapTo(1f - it.progress * BACK_PULL) }
                        setOpen(false)
                    } catch (e: CancellationException) {
                        setOpen(true)
                        throw e
                    }
                }
                Box(
                    Modifier
                        .offset { IntOffset(0, top.roundToInt()) }
                        .fillMaxWidth()
                        .height(with(density) { (bottom - top).toDp() })
                        .clipToBounds()
                        // Unseen until it grows (composed early when touched).
                        .graphicsLayer { alpha = if (p > 0f) 1f else 0f }
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .draggable(
                            dragState,
                            Orientation.Vertical,
                            onDragStarted = { dragStart = expansion.value },
                            onDragStopped = { settle(it) }
                        )
                ) {
                    PlayerLayers(
                        progress = { expansion.value },
                        windowHeight = with(density) { windowHeight.toDp() },
                        full = {
                            FullPlayer(
                                playerState,
                                position,
                                player,
                                onClose = { setOpen(false) },
                                lyricsOpen = lyricsOpen,
                                onLyricsOpen = { open -> scope.launch { container.settings.setLyricsOpen(open) } }
                            )
                        },
                        mini = { modifier ->
                            MiniPlayer(
                                playerState,
                                position,
                                onOpen = { setOpen(true) },
                                onPlayPause = player::playPause,
                                onNext = { player.next() },
                                modifier = modifier
                            )
                        }
                    )
                }
            }
        }
    }
    detailsOf?.let { SongDetailsSheet(it, onDismiss = { detailsOf = null }) }
    adding?.let { AddToPlaylistSheet(it, onDismiss = { adding = null }) }
    if (updateOpen) UpdateDialog(updates, updateState, onDismiss = { updateOpen = false })
    if (!settingsOpen) settingsBack = 0f
}
