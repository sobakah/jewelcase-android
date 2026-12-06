package io.github.sobakah.jewelcase.mobile.ui.settings

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.KeptAmount
import io.github.sobakah.jewelcase.mobile.library.KeptData
import io.github.sobakah.jewelcase.mobile.library.KeptKind
import kotlinx.coroutines.launch

/**
 * Settings → *Kept on This Phone*: what the app keeps from online sources and to be quicker,
 * each kind with how much and a *Clear* button (Jewelcase's *Kept on This Computer*).
 */
@Composable
fun KeptSection(kept: KeptData) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Raised after a clear: the amounts are read again.
    var round by remember { mutableIntStateOf(0) }
    var clearing by rememberSaveable { mutableStateOf<KeptKind?>(null) }
    KeptKind.entries.forEach { kind ->
        val amount by produceState<KeptAmount?>(null, kind, round) { value = kept.amount(kind) }
        ListItem(
            supportingContent = {
                Text(stringResource(kind.body()) + "\n" + (amount?.let { describe(it) } ?: ""))
            },
            trailingContent = {
                TextButton(onClick = { clearing = kind }, enabled = amount?.empty == false) {
                    Text(stringResource(R.string.kept_clear))
                }
            }
        ) { Text(stringResource(kind.title())) }
    }

    clearing?.let { kind ->
        val title = stringResource(kind.title())
        val cleared = stringResource(R.string.kept_cleared, title)
        AlertDialog(
            onDismissRequest = { clearing = null },
            title = { Text(stringResource(R.string.kept_clear_title, title)) },
            text = { Text(stringResource(kind.question())) },
            confirmButton = {
                TextButton(onClick = {
                    clearing = null
                    scope.launch {
                        kept.clear(kind)
                        round++
                        Toast.makeText(context, cleared, Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.kept_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { clearing = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun describe(amount: KeptAmount): String {
    val context = LocalContext.current
    val size = amount.bytes?.let { Formatter.formatShortFileSize(context, it) }
    return when {
        amount.empty -> stringResource(R.string.kept_nothing)

        amount.count != null && size != null ->
            pluralStringResource(R.plurals.kept_pictures_size, amount.count, amount.count, size)

        amount.count != null -> pluralStringResource(R.plurals.kept_count, amount.count, amount.count)

        else -> size.orEmpty()
    }
}

private fun KeptKind.title() = when (this) {
    KeptKind.Pictures -> R.string.kept_pictures
    KeptKind.CoverThumbnails -> R.string.kept_thumbnails
    KeptKind.Spotify -> R.string.kept_spotify
    KeptKind.Lyrics -> R.string.kept_lyrics
    KeptKind.Romanized -> R.string.kept_romanized
    KeptKind.About -> R.string.kept_about
    KeptKind.ArtistPictures -> R.string.kept_artist_pictures
}

private fun KeptKind.body() = when (this) {
    KeptKind.Pictures -> R.string.kept_pictures_body
    KeptKind.CoverThumbnails -> R.string.kept_thumbnails_body
    KeptKind.Spotify -> R.string.kept_spotify_body
    KeptKind.Lyrics -> R.string.kept_lyrics_body
    KeptKind.Romanized -> R.string.kept_romanized_body
    KeptKind.About -> R.string.kept_about_body
    KeptKind.ArtistPictures -> R.string.kept_artist_pictures_body
}

private fun KeptKind.question() = when (this) {
    KeptKind.Pictures -> R.string.kept_pictures_question
    KeptKind.CoverThumbnails -> R.string.kept_thumbnails_question
    KeptKind.Spotify -> R.string.kept_spotify_question
    KeptKind.Lyrics -> R.string.kept_lyrics_question
    KeptKind.Romanized -> R.string.kept_romanized_question
    KeptKind.About -> R.string.kept_about_question
    KeptKind.ArtistPictures -> R.string.kept_artist_pictures_question
}
