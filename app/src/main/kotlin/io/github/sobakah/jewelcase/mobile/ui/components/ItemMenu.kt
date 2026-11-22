package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.sobakah.jewelcase.mobile.R

/**
 * The ⋮ menu of a song, an album or a playlist, the same everywhere (CLAUDE.md: one component
 * per role). Each item shows when its action is given: Play Next, Add to Queue, Use Library
 * File…, Always Stream From Spotify (checked while on), Show Album where the album isn't on
 * screen, Open in Spotify (DESIGN.md §7.3).
 */
@Composable
fun ItemMenu(
    onPlayNext: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?,
    onShowAlbum: (() -> Unit)? = null,
    onUseLibraryFile: (() -> Unit)? = null,
    alwaysStream: Boolean = false,
    onAlwaysStream: (() -> Unit)? = null,
    onOpenInSpotify: (() -> Unit)? = null
) {
    var open by rememberSaveable { mutableStateOf(false) }

    @Composable
    fun Item(label: Int, action: (() -> Unit)?, checked: Boolean = false) {
        action ?: return
        DropdownMenuItem(
            text = { Text(stringResource(label)) },
            trailingIcon = if (checked) {
                { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
            } else {
                null
            },
            onClick = {
                open = false
                action()
            }
        )
    }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Item(R.string.menu_play_next, onPlayNext)
            Item(R.string.menu_add_to_queue, onAddToQueue)
            Item(R.string.menu_use_library_file, onUseLibraryFile)
            Item(R.string.menu_always_stream, onAlwaysStream, checked = alwaysStream)
            Item(R.string.menu_show_album, onShowAlbum)
            Item(R.string.menu_open_in_spotify, onOpenInSpotify)
        }
    }
}
