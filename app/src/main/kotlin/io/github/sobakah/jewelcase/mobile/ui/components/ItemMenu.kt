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
 * per role; a library song's is `SongMenu`). Each item shows when its action is given
 * (DESIGN.md §7.3; Jewelcase's names).
 */
@Composable
fun ItemMenu(
    onPlayNext: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?,
    onOpenInSpotify: (() -> Unit)? = null,
    onShowArtist: (() -> Unit)? = null,
    onCopyTitle: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onDuplicate: (() -> Unit)? = null,
    onChangeOrder: (() -> Unit)? = null,
    onRenameOnSpotify: (() -> Unit)? = null,
    onChangeCover: (() -> Unit)? = null,
    onRemoveFromSpotify: (() -> Unit)? = null
) {
    var open by rememberSaveable { mutableStateOf(false) }

    @Composable
    fun Item(label: Int, action: (() -> Unit)?) {
        action ?: return
        DropdownMenuItem(
            text = { Text(stringResource(label)) },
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
            Item(R.string.menu_add_to_playlist, onAddToPlaylist)
            Item(R.string.menu_duplicate_local, onDuplicate)
            Item(R.string.menu_change_order_spotify, onChangeOrder)
            Item(R.string.menu_rename_spotify, onRenameOnSpotify)
            Item(R.string.local_playlist_change_cover, onChangeCover)
            Item(R.string.menu_remove_from_spotify, onRemoveFromSpotify)
            Item(R.string.menu_go_to_artist, onShowArtist)
            Item(R.string.menu_copy_title, onCopyTitle)
            Item(R.string.menu_open_in_spotify, onOpenInSpotify)
        }
    }
}
