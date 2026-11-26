package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R

/**
 * After a song's title on an album page (the library's or Spotify's): the song is in one of
 * the playlists, the phone's or a Spotify one (the owner, 2026-11-26; Liked Songs doesn't count).
 */
@Composable
fun PlaylistDot(modifier: Modifier = Modifier) {
    val description = stringResource(R.string.song_in_playlist)
    Box(
        modifier
            .size(6.dp)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .semantics { contentDescription = description }
    )
}

/** A song row's title, with the [PlaylistDot] after it when [inPlaylist]. */
@Composable
fun TitleWithDot(title: String, inPlaylist: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (inPlaylist) PlaylistDot(Modifier.padding(start = 8.dp))
    }
}
