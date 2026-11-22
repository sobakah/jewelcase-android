package io.github.sobakah.jewelcase.mobile.ui.library

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay

/** Where the Library tab can be. */
sealed interface LibraryKey {
    data object Home : LibraryKey

    data class AlbumPage(val albumKey: String) : LibraryKey

    data class ArtistPage(val artistKey: String) : LibraryKey
}

private val backStackSaver = Saver<SnapshotStateList<LibraryKey>, List<String>>(
    save = { stack ->
        stack.map {
            when (it) {
                LibraryKey.Home -> "home"
                is LibraryKey.AlbumPage -> "album:${it.albumKey}"
                is LibraryKey.ArtistPage -> "artist:${it.artistKey}"
            }
        }
    },
    restore = { saved ->
        saved.mapTo(mutableStateListOf()) {
            when {
                it.startsWith("album:") -> LibraryKey.AlbumPage(it.removePrefix("album:"))
                it.startsWith("artist:") -> LibraryKey.ArtistPage(it.removePrefix("artist:"))
                else -> LibraryKey.Home
            }
        }
    }
)

/** The Library tab: home (albums, artists, songs), album and artist pages; predictive back. */
@Composable
fun LibraryNav(openSettings: () -> Unit, modifier: Modifier = Modifier) {
    val backStack = rememberSaveable(saver = backStackSaver) { mutableStateListOf<LibraryKey>(LibraryKey.Home) }
    val open: (LibraryKey) -> Unit = { backStack.add(it) }
    val slide = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator()
        ),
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
        predictivePopTransitionSpec = {
            ContentTransform(
                slideInHorizontally(slide) { -it / 4 },
                slideOutHorizontally(slide) { it },
                targetContentZIndex = -1f
            )
        },
        entryProvider = entryProvider {
            entry<LibraryKey.Home> { Page { LibraryScreen(open = open, openSettings = openSettings) } }
            entry<LibraryKey.AlbumPage> {
                Page { AlbumScreen(it.albumKey, open = open, back = { backStack.removeLastOrNull() }) }
            }
            entry<LibraryKey.ArtistPage> {
                Page { ArtistScreen(it.artistKey, open = open, back = { backStack.removeLastOrNull() }) }
            }
        }
    )
}

/** A page of the Library tab: opaque, so pages sliding over each other don't show through. */
@Composable
private fun Page(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) { content() }
}
