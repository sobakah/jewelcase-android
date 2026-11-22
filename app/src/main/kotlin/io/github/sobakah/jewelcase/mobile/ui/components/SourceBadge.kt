package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.matching.Source

/** Spotify's green: its guidelines allow the icon in green, black or white (DESIGN.md §7.6). */
private val SpotifyGreen = Color(0xFF1ED760)

/**
 * Where a song plays from (DESIGN.md §6.3), the same in every list: nothing for library songs
 * (the normal case), Spotify's icon for streams. Unavailable songs' rows are greyed out, the
 * icon with them.
 */
@Composable
fun SourceBadge(source: Source, modifier: Modifier = Modifier) {
    if (source.playsFromLibrary) return
    Icon(
        painterResource(R.drawable.ic_spotify),
        contentDescription = stringResource(
            if (source is Source.Unavailable) R.string.source_unavailable else R.string.source_spotify
        ),
        tint = SpotifyGreen,
        modifier = modifier.size(16.dp)
    )
}
