package io.github.sobakah.jewelcase.mobile.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState
import io.github.sobakah.jewelcase.mobile.ui.library.LibraryNav
import io.github.sobakah.jewelcase.mobile.ui.playlists.PlaylistsScreen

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
    var current by rememberSaveable { mutableStateOf(Destination.Playlists) }
    Scaffold(
        bottomBar = {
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
    ) { padding ->
        val modifier = Modifier.padding(padding).testTag("screen_${current.name}")
        when (current) {
            Destination.Playlists -> PlaylistsScreen(modifier)

            // Its screens have top app bars, which keep clear of the status bar themselves.
            Destination.Library -> LibraryNav(
                Modifier.padding(bottom = padding.calculateBottomPadding()).testTag("screen_${current.name}")
            )

            else -> EmptyState(
                icon = painterResource(current.selectedIcon),
                title = stringResource(current.emptyTitle),
                body = stringResource(current.emptyBody),
                modifier = modifier
            )
        }
    }
}
