package io.github.sobakah.jewelcase.mobile.ui.playlists

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyRemoval

/**
 * *Remove from Spotify…* (Jewelcase's dialog): one's own playlist is deleted (Spotify keeps it
 * 90 days), someone else's unfollowed; [keepOffered]: *Keep It as a Local Playlist* (on for
 * one's own).
 */
@Composable
fun RemoveFromSpotifyDialog(
    name: String,
    own: Boolean,
    keepOffered: Boolean,
    onDismiss: () -> Unit,
    onRemove: (keep: Boolean) -> Unit
) {
    var keep by rememberSaveable { mutableStateOf(own) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (own) R.string.spotify_remove_own_title else R.string.spotify_remove_other_title,
                    name
                )
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(if (own) R.string.spotify_remove_own_body else R.string.spotify_remove_other_body))
                if (keepOffered) {
                    ListItem(
                        leadingContent = { Checkbox(checked = keep, onCheckedChange = null) },
                        modifier = Modifier.toggleable(keep, role = Role.Checkbox) { keep = it }
                    ) { Text(stringResource(R.string.spotify_remove_keep)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onRemove(keepOffered && keep) }) {
                Text(
                    stringResource(
                        if (own) R.string.spotify_remove_own_confirm else R.string.spotify_remove_other_confirm
                    )
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

/** What a removal's toast says. */
fun removalSaid(result: SpotifyRemoval.Result): Int = when (result) {
    SpotifyRemoval.Result.Removed -> R.string.spotify_removed
    SpotifyRemoval.Result.ConnectAgain -> R.string.spotify_remove_connect_again
    SpotifyRemoval.Result.Failed -> R.string.spotify_remove_failed
}
