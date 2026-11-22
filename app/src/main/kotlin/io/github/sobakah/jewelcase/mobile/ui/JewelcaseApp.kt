package io.github.sobakah.jewelcase.mobile.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState
import io.github.sobakah.jewelcase.mobile.ui.player.FullPlayer
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.player.MiniPlayer
import io.github.sobakah.jewelcase.mobile.ui.settings.SettingsScreen
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** The navigation bar's destinations (DESIGN.md §7.2). */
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
    val container = (context.applicationContext as JewelcaseApplication).container
    val player = container.player
    val playerState by player.state.collectAsStateWithLifecycle()
    var current by rememberSaveable { mutableStateOf(Destination.Playlists) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    // Kept across restarts (Jewelcase's lyrics-pane-open).
    val lyricsOpen by container.settings.lyricsOpen.collectAsStateWithLifecycle(false)
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    // A page asked for from outside the tab (the player's menu): the tab's PageNav opens it.
    var pageAsked by remember { mutableStateOf<PageKey?>(null) }
    var detailsOf by rememberSaveable { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    val songActions = remember(container) {
        SongActions(
            container.songLinks,
            scope,
            goTo = { page ->
                playerOpen = false
                settingsOpen = false
                pageAsked = page
            },
            showDetails = { detailsOf = it },
            unanswered = { unansweredToast(context) }
        )
    }
    // How far the back gesture has pulled the full player down (0 to 1).
    var backProgress by remember { mutableFloatStateOf(0f) }
    var settingsBack by remember { mutableFloatStateOf(0f) }

    CompositionLocalProvider(LocalPlayer provides player, LocalSongActions provides songActions) {
        Box {
            Scaffold(
                bottomBar = {
                    Column {
                        MiniPlayer(playerState, onOpen = { playerOpen = true }, onPlayPause = player::playPause)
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
                exit = slideOutHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()) { it }
            ) {
                // Predictive back: Settings slides right with the gesture, like the Library's pages.
                PredictiveBackHandler(enabled = settingsOpen) { progress ->
                    try {
                        progress.collect { settingsBack = it.progress }
                        settingsOpen = false
                    } catch (e: CancellationException) {
                        settingsBack = 0f
                        throw e
                    }
                }
                Box(Modifier.graphicsLayer { translationX = settingsBack * size.width }) {
                    SettingsScreen(onClose = { settingsOpen = false })
                }
            }
            AnimatedVisibility(
                visible = playerOpen && playerState.current != null,
                enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it },
                exit = slideOutVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it }
            ) {
                // Predictive back: the player follows the gesture down, and closes when it's done.
                PredictiveBackHandler(enabled = playerOpen) { progress ->
                    try {
                        progress.collect { backProgress = it.progress }
                        playerOpen = false
                    } catch (e: CancellationException) {
                        backProgress = 0f
                        throw e
                    }
                }
                Box(
                    Modifier.graphicsLayer {
                        translationY = backProgress * size.height * 0.15f
                        val scale = 1f - backProgress * 0.1f
                        scaleX = scale
                        scaleY = scale
                    }
                ) {
                    FullPlayer(
                        playerState,
                        player,
                        onClose = { playerOpen = false },
                        lyricsOpen = lyricsOpen,
                        onLyricsOpen = { open -> scope.launch { container.settings.setLyricsOpen(open) } }
                    )
                }
            }
        }
    }
    detailsOf?.let { SongDetailsSheet(it, onDismiss = { detailsOf = null }) }
    if (!playerOpen) backProgress = 0f
    if (!settingsOpen) settingsBack = 0f
}
