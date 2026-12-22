package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity

/** Asks before something is done: [confirm] (the button's text) or *Cancel*. Either closes it ([onDismiss]). */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(stringResource(confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

/** Spotify's likely versions of songs, for ticking the right ones: their keys go into [chosen]. */
@Composable
fun <K> LikelySongs(songs: List<Pair<K, PlaylistItemEntity>>, chosen: MutableList<K>) {
    songs.forEach { (key, song) ->
        ListItem(
            leadingContent = { Checkbox(checked = key in chosen, onCheckedChange = null) },
            supportingContent = { Text(song.artists.joinToString(", "), maxLines = 1) },
            modifier = Modifier.toggleable(key in chosen, role = Role.Checkbox) { on ->
                if (on) chosen += key else chosen -= key
            }
        ) { Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}
