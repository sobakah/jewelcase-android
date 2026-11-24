package io.github.sobakah.jewelcase.mobile.ui.spotify

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.ui.PageKey
import io.github.sobakah.jewelcase.mobile.ui.library.AlbumRow
import io.github.sobakah.jewelcase.mobile.ui.library.AlbumTile
import io.github.sobakah.jewelcase.mobile.ui.library.ArtistItem
import io.github.sobakah.jewelcase.mobile.ui.library.ArtistTile

/**
 * A shelf's heading at the end of a library view (CONCEPT.md §9.8): "Saved on Spotify (12)",
 * folded or open (remembered), Spotify's things apart from the library's.
 */
@Composable
fun ShelfHeader(title: String, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val turn by animateFloatAsState(
        if (expanded) 0f else -90f,
        MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "chevron"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 4.dp, vertical = 12.dp)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).semantics {
                heading()
            }
        )
        Icon(
            painterResource(R.drawable.ic_keyboard_arrow_down),
            stringResource(if (expanded) R.string.shelf_fold else R.string.shelf_unfold),
            modifier = Modifier.rotate(turn)
        )
    }
}

/** Saved albums that aren't in the library, after the album grid. */
fun LazyGridScope.savedAlbumsShelf(
    albums: List<SpotifyAlbumEntity>,
    expanded: Boolean,
    onToggle: () -> Unit,
    open: (PageKey) -> Unit,
    /** As rows, when the library's albums are a list. */
    asList: Boolean = false
) {
    if (albums.isEmpty()) return
    item(key = "saved-header", span = { GridItemSpan(maxLineSpan) }) {
        ShelfHeader(stringResource(R.string.shelf_saved_albums, albums.size), expanded, onToggle)
    }
    if (!expanded) return
    items(albums, key = { "spotify:${it.id}" }) { album ->
        val onClick = { open(PageKey.SpotifyAlbumPage(album.id)) }
        if (asList) {
            AlbumRow(null, album.imageUrl, album.name, album.artists.joinToString(", "), onClick)
        } else {
            AlbumTile(null, album.imageUrl, album.name, album.artists.joinToString(", "), onClick)
        }
    }
}

/**
 * Followed artists that aren't in the library, after the artist list; with a note to connect
 * again when the login lacks the permission.
 */
fun LazyGridScope.followedArtistsShelf(
    artists: List<SpotifyArtistEntity>,
    needsPermission: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    open: (PageKey) -> Unit,
    /** As rows, when the library's artists are a list. */
    asList: Boolean = true
) {
    if (artists.isEmpty() && !needsPermission) return
    item(key = "followed-header", span = { GridItemSpan(maxLineSpan) }) {
        ShelfHeader(
            stringResource(R.string.shelf_followed_artists, artists.size),
            expanded,
            onToggle,
            if (asList) Modifier.padding(horizontal = 12.dp) else Modifier
        )
    }
    if (!expanded) return
    if (needsPermission) {
        item(key = "followed-permission", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                stringResource(R.string.shelf_followed_connect_again),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
    items(artists, key = { "spotify:${it.id}" }) { artist ->
        val details = artist.genres.take(2).joinToString(", ").ifEmpty { null }
        val onClick = { open(PageKey.SpotifyArtistPage(artist.id)) }
        if (asList) {
            ArtistItem(artist.name, details, artist.imageUrl, onClick)
        } else {
            ArtistTile(artist.name, details, artist.imageUrl, onClick)
        }
    }
}
