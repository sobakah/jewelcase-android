package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R

// What the album, artist and playlist pages have in common, the library's and Spotify's alike.

/** A cover page's bar ([CoverPageLayout]): Back and the page's [actions]. */
@Composable
fun CoverPageBar(back: () -> Unit, title: @Composable () -> Unit = {}, actions: @Composable RowScope.() -> Unit) {
    TopAppBar(
        colors = sheenBarColors(),
        title = title,
        navigationIcon = {
            IconButton(onClick = back) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
            }
        },
        actions = actions
    )
}

/** A cover page's header: its cover, name, facts and buttons, centred below each other. */
@Composable
fun CoverHeader(content: @Composable ColumnScope.() -> Unit) = Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(4.dp),
    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
    content = content
)

/** *Play* and *Shuffle* on a cover page, and [more] beside them. */
@Composable
fun PlayShuffleButtons(
    enabled: Boolean,
    onPlay: (shuffle: Boolean) -> Unit,
    bottom: Dp = 16.dp,
    more: @Composable RowScope.() -> Unit = {}
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 12.dp, bottom = bottom)
    ) {
        Button(onClick = { onPlay(false) }, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null)
            Text(stringResource(R.string.album_play), modifier = Modifier.padding(start = 8.dp))
        }
        FilledTonalButton(onClick = { onPlay(true) }, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_shuffle), contentDescription = null)
            Text(stringResource(R.string.album_shuffle), modifier = Modifier.padding(start = 8.dp))
        }
        more()
    }
}

/** *Disc 2* over a disc's songs. */
@Composable
fun DiscHeading(disc: Int) = Text(
    stringResource(R.string.album_disc, disc),
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() }
)

/** A part of an artist page (*Albums*, *Popular*). */
@Composable
fun PageHeading(title: Int) = Text(
    stringResource(title),
    style = MaterialTheme.typography.titleMedium,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(top = 8.dp).semantics { heading() }
)

/** A line in a list that says something: nothing found, why Spotify can't be asked. */
@Composable
fun Note(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
)
