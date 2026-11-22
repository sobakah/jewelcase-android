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
 * The ⋮ menu of a song or an album, the same everywhere (CLAUDE.md: one component per role):
 * Play Next, Add to Queue, and Show Album where the album isn't on screen.
 */
@Composable
fun ItemMenu(onPlayNext: () -> Unit, onAddToQueue: () -> Unit, onShowAlbum: (() -> Unit)? = null) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_play_next)) },
                onClick = {
                    open = false
                    onPlayNext()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_add_to_queue)) },
                onClick = {
                    open = false
                    onAddToQueue()
                }
            )
            if (onShowAlbum != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_show_album)) },
                    onClick = {
                        open = false
                        onShowAlbum()
                    }
                )
            }
        }
    }
}
