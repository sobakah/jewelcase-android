package io.github.sobakah.jewelcase.mobile.ui.library

import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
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

    data class ArtistPage(val name: String) : LibraryKey
}

private val backStackSaver = Saver<SnapshotStateList<LibraryKey>, List<String>>(
    save = { stack ->
        stack.map {
            when (it) {
                LibraryKey.Home -> "home"
                is LibraryKey.AlbumPage -> "album:${it.albumKey}"
                is LibraryKey.ArtistPage -> "artist:${it.name}"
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
fun LibraryNav(modifier: Modifier = Modifier) {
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
        // Pages slide in from the right and back out to it, also under the back gesture
        // (the owner's choice over Navigation 3's default fade).
        transitionSpec = { slideInHorizontally(slide) { it } togetherWith slideOutHorizontally(slide) { -it / 4 } },
        popTransitionSpec = { slideInHorizontally(slide) { -it / 4 } togetherWith slideOutHorizontally(slide) { it } },
        predictivePopTransitionSpec = {
            slideInHorizontally(slide) { -it / 4 } togetherWith slideOutHorizontally(slide) { it }
        },
        entryProvider = entryProvider {
            entry<LibraryKey.Home> { LibraryScreen(open = open) }
            entry<LibraryKey.AlbumPage> {
                AlbumScreen(it.albumKey, open = open, back = { backStack.removeLastOrNull() })
            }
            entry<LibraryKey.ArtistPage> { ArtistScreen(it.name, open = open, back = { backStack.removeLastOrNull() }) }
        }
    )
}
