package io.github.sobakah.jewelcase.mobile.ui

import androidx.activity.BackEventCompat
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.sobakah.jewelcase.mobile.ui.library.AlbumScreen
import io.github.sobakah.jewelcase.mobile.ui.library.ArtistScreen
import io.github.sobakah.jewelcase.mobile.ui.library.LibraryScreen
import io.github.sobakah.jewelcase.mobile.ui.playlists.LocalPlaylistScreen
import io.github.sobakah.jewelcase.mobile.ui.playlists.PlaylistScreen
import io.github.sobakah.jewelcase.mobile.ui.playlists.PlaylistsScreen
import io.github.sobakah.jewelcase.mobile.ui.search.SearchScreen
import io.github.sobakah.jewelcase.mobile.ui.spotify.SpotifyAlbumScreen
import io.github.sobakah.jewelcase.mobile.ui.spotify.SpotifyArtistScreen
import io.github.sobakah.jewelcase.mobile.ui.stats.StatisticsScreen

/** Where a tab can be: its home, and the pages opened from it. */
sealed interface PageKey {
    /** The Library tab's home. */
    data object Home : PageKey

    data object PlaylistsHome : PageKey

    data object SearchHome : PageKey

    data class PlaylistPage(val playlistId: String) : PageKey

    data class AlbumPage(val albumKey: String) : PageKey

    data class ArtistPage(val artistKey: String) : PageKey

    data class SpotifyAlbumPage(val albumId: String) : PageKey

    data class SpotifyArtistPage(val artistId: String) : PageKey

    /** A playlist kept on the phone. */
    data class LocalPlaylistPage(val playlistId: Long) : PageKey

    /** Listening statistics (from the Library's menu). */
    data object StatisticsPage : PageKey
}

private val backStackSaver = Saver<SnapshotStateList<PageKey>, List<String>>(
    save = { stack ->
        stack.map {
            when (it) {
                PageKey.Home -> "home"
                PageKey.PlaylistsHome -> "playlists"
                PageKey.SearchHome -> "search"
                is PageKey.PlaylistPage -> "playlist:${it.playlistId}"
                is PageKey.AlbumPage -> "album:${it.albumKey}"
                is PageKey.ArtistPage -> "artist:${it.artistKey}"
                is PageKey.SpotifyAlbumPage -> "spotify-album:${it.albumId}"
                is PageKey.SpotifyArtistPage -> "spotify-artist:${it.artistId}"
                PageKey.StatisticsPage -> "statistics"
                is PageKey.LocalPlaylistPage -> "local-playlist:${it.playlistId}"
            }
        }
    },
    restore = { saved ->
        saved.mapTo(mutableStateListOf()) {
            when {
                it.startsWith("spotify-album:") -> PageKey.SpotifyAlbumPage(it.removePrefix("spotify-album:"))

                it.startsWith("spotify-artist:") -> PageKey.SpotifyArtistPage(it.removePrefix("spotify-artist:"))

                it.startsWith("album:") -> PageKey.AlbumPage(it.removePrefix("album:"))

                it.startsWith("artist:") -> PageKey.ArtistPage(it.removePrefix("artist:"))

                it.startsWith("playlist:") -> PageKey.PlaylistPage(it.removePrefix("playlist:"))

                it == "playlists" -> PageKey.PlaylistsHome

                it == "statistics" -> PageKey.StatisticsPage

                it.startsWith("local-playlist:") -> it.removePrefix("local-playlist:").toLongOrNull()
                    ?.let(PageKey::LocalPlaylistPage) ?: PageKey.PlaylistsHome

                it == "search" -> PageKey.SearchHome

                else -> PageKey.Home
            }
        }
    }
)

/**
 * The pages of [current] (the Library's albums and artists, the Playlists' playlists, Search, and
 * the albums and artists opened from them), with the same slide everywhere and predictive back.
 * Each tab keeps its own back stack, starting at its home, with what its pages hold (scroll
 * position, search, ViewModels), also while another tab shows.
 */
@Composable
fun TabPages(
    current: Destination,
    openSettings: () -> Unit,
    modifier: Modifier = Modifier,
    pageAsked: PageKey? = null,
    onPageOpened: () -> Unit = {}
) {
    val tabs = Destination.entries.associateWith { tab -> key(tab) { rememberTab(tab, openSettings) } }
    val (backStack, entries) = tabs.getValue(current)
    // A page asked for from outside (Go to Album / Artist in the player): opened on this tab,
    // unless it is already the page on top.
    LaunchedEffect(pageAsked) {
        val page = pageAsked ?: return@LaunchedEffect
        backStack.open(page)
        onPageOpened()
    }
    key(current) {
        PageNav(entries, onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }, modifier)
    }
}

/** Opens [page], unless it is on top already (a second tap before the page came). */
internal fun MutableList<PageKey>.open(page: PageKey) {
    if (lastOrNull() != page) add(page)
}

/**
 * Closes [page], which may come late (an answer from Spotify closes a removed playlist's page):
 * the page itself goes and none opened since; when it's closed already, nothing.
 */
internal fun MutableList<PageKey>.close(page: PageKey) {
    val at = lastIndexOf(page)
    if (at > 0) removeAt(at)
}

/** A tab's back stack, and its pages as Navigation shows them. */
private data class Tab(val backStack: SnapshotStateList<PageKey>, val entries: List<NavEntry<PageKey>>)

@Composable
private fun rememberTab(tab: Destination, openSettings: () -> Unit): Tab {
    val backStack = rememberSaveable(saver = backStackSaver) { mutableStateListOf(tab.home) }
    val entries = rememberDecoratedNavEntries(
        backStack = backStack,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator()
        ),
        entryProvider = { page ->
            // Named with the tab: the same album open on two tabs is two pages.
            NavEntry(page, contentKey = "${tab.name}/$page") {
                Page {
                    PageContent(it, open = backStack::open, back = { backStack.close(it) }, openSettings)
                }
            }
        }
    )
    return Tab(backStack, entries)
}

@Composable
private fun PageContent(page: PageKey, open: (PageKey) -> Unit, back: () -> Unit, openSettings: () -> Unit) {
    when (page) {
        PageKey.Home -> LibraryScreen(open = open, openSettings = openSettings)
        PageKey.PlaylistsHome -> PlaylistsScreen(open = open, openSettings = openSettings)
        PageKey.SearchHome -> SearchScreen(open = open)
        is PageKey.PlaylistPage -> PlaylistScreen(page.playlistId, open = open, back = back)
        is PageKey.AlbumPage -> AlbumScreen(page.albumKey, open = open, back = back)
        is PageKey.ArtistPage -> ArtistScreen(page.artistKey, open = open, back = back)
        is PageKey.SpotifyAlbumPage -> SpotifyAlbumScreen(page.albumId, open = open, back = back)
        is PageKey.SpotifyArtistPage -> SpotifyArtistScreen(page.artistId, open = open, back = back)
        PageKey.StatisticsPage -> StatisticsScreen(open = open, back = back)
        is PageKey.LocalPlaylistPage -> LocalPlaylistScreen(page.playlistId, back = back)
    }
}

/** One tab's pages, sliding over each other. */
@Composable
private fun PageNav(entries: List<NavEntry<PageKey>>, onBack: () -> Unit, modifier: Modifier) {
    // Material's emphasized easing over a fixed time, not the expressive spring: a spring
    // bounces past the edge (showing a strip of the page below) and couldn't be seeked by
    // the back gesture, so the page didn't follow the finger.
    val slide = tween<IntOffset>(PAGE_MS, easing = EMPHASIZED)
    // After letting go, the rest of the way at this pace (the owner found 400 ms slow).
    val follow = tween<IntOffset>(FOLLOW_MS, easing = LinearEasing)
    NavDisplay(
        entries = entries,
        modifier = modifier,
        onBack = onBack,
        // Pages slide in from the right and back out to it, also under the back gesture (the
        // owner's choice over Navigation 3's default fade). Pages are opaque (`Page`), and going
        // back the leaving page stays on top, so the two never show through each other.
        transitionSpec = {
            ContentTransform(slideInHorizontally(slide) { it }, slideOutHorizontally(slide) { -it / 4 })
        },
        popTransitionSpec = {
            ContentTransform(
                slideInHorizontally(slide) { -it / 4 },
                slideOutHorizontally(slide) { it },
                targetContentZIndex = -1f
            )
        },
        // Under the back gesture the page moves with the finger (linear), then finishes: to the
        // right from the left edge, to the left from the right edge (the owner's wish).
        predictivePopTransitionSpec = { edge ->
            val sign = if (edge == BackEventCompat.EDGE_RIGHT) -1 else 1
            ContentTransform(
                slideInHorizontally(follow) { -sign * it / 4 },
                slideOutHorizontally(follow) { sign * it },
                targetContentZIndex = -1f
            )
        }
    )
}

/** A page: opaque, so pages sliding over each other don't show through. */
@Composable
private fun Page(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) { content() }
}

private const val PAGE_MS = 300
private const val FOLLOW_MS = 250

/** Material 3's emphasized easing (decelerating). */
private val EMPHASIZED = CubicBezierEasing(0.2f, 0f, 0f, 1f)
