package io.github.sobakah.jewelcase.mobile.ui.settings

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.KeptAge
import io.github.sobakah.jewelcase.mobile.library.KeptAmount
import io.github.sobakah.jewelcase.mobile.library.KeptData
import io.github.sobakah.jewelcase.mobile.library.KeptKind
import kotlinx.coroutines.launch

/**
 * Settings → Online → *Kept on This Phone*: what the app keeps from online sources and to be
 * quicker (Jewelcase's *Kept on This Computer*). Folded, one row with the total; unfolded, each
 * kind with how much and *Clear*. Below it, *Clear Older Data…* for every kind at once.
 */
@Composable
fun KeptSection(kept: KeptData) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Raised after a clear: the amounts are read again.
    var round by remember { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var clearing by rememberSaveable { mutableStateOf<KeptKind?>(null) }
    var clearingOlder by rememberSaveable { mutableStateOf(false) }
    val total by produceState<KeptAmount?>(null, round) { value = kept.total() }

    val turn by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    val state = stringResource(if (expanded) R.string.kept_kinds_shown else R.string.kept_kinds_hidden)
    ListItem(
        supportingContent = {
            Text(
                total?.let {
                    if (it.empty) {
                        stringResource(R.string.kept_nothing)
                    } else {
                        stringResource(R.string.kept_total, Formatter.formatShortFileSize(context, it.bytes))
                    }
                }.orEmpty()
            )
        },
        trailingContent = {
            Icon(
                painterResource(R.drawable.ic_keyboard_arrow_down),
                contentDescription = null,
                modifier = Modifier.rotate(turn)
            )
        },
        modifier = Modifier
            .clickable { expanded = !expanded }
            .semantics { stateDescription = state }
    ) { Text(stringResource(R.string.settings_kept)) }

    // Down from the row, as About on an artist's page (a Column's default; out of one, it'd grow
    // sideways too).
    AnimatedVisibility(
        expanded,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = Modifier.testTag(KINDS_TAG)
    ) {
        Column(Modifier.padding(start = 16.dp)) {
            KeptKind.entries.forEach { kind ->
                val amount by produceState<KeptAmount?>(null, kind, round) { value = kept.amount(kind) }
                ListItem(
                    supportingContent = {
                        Text(stringResource(kind.body()) + "\n" + (amount?.let { describe(kind, it) }.orEmpty()))
                    },
                    trailingContent = {
                        TextButton(onClick = { clearing = kind }, enabled = amount?.empty == false) {
                            Text(stringResource(R.string.kept_clear))
                        }
                    }
                ) { Text(stringResource(kind.title())) }
            }
        }
    }

    ListItem(
        supportingContent = { Text(stringResource(R.string.kept_older_body)) },
        modifier = Modifier.clickable { clearingOlder = true }
    ) { Text(stringResource(R.string.kept_older)) }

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

    if (clearingOlder) {
        val cleared = stringResource(R.string.kept_older_cleared)
        var age by rememberSaveable { mutableStateOf(KeptAge.Month) }
        val older by produceState(emptyMap<KeptAge, KeptAmount>(), round) {
            value = KeptAge.entries.associateWith { kept.total(kept.cutoff(it)) }
        }
        AlertDialog(
            onDismissRequest = { clearingOlder = false },
            title = { Text(stringResource(R.string.kept_older_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Column(Modifier.selectableGroup()) {
                        KeptAge.entries.forEach { choice ->
                            ListItem(
                                leadingContent = { RadioButton(selected = choice == age, onClick = null) },
                                // On the dialog's own surface, not a box of their own.
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                supportingContent = {
                                    Text(
                                        older[choice]?.let {
                                            if (it.empty) {
                                                stringResource(R.string.kept_nothing)
                                            } else {
                                                Formatter.formatShortFileSize(context, it.bytes)
                                            }
                                        }.orEmpty()
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().selectable(
                                    selected = choice == age,
                                    role = Role.RadioButton,
                                    onClick = { age = choice }
                                )
                            ) { Text(stringResource(choice.label())) }
                        }
                    }
                    Text(
                        stringResource(R.string.kept_older_question),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = older[age]?.empty == false, onClick = {
                    clearingOlder = false
                    scope.launch {
                        kept.clearOlder(age)
                        round++
                        Toast.makeText(context, cleared, Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.kept_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { clearingOlder = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

/** The unfolded kinds, for tests. */
const val KINDS_TAG = "kept-kinds"

@Composable
private fun describe(kind: KeptKind, amount: KeptAmount): String {
    val size = Formatter.formatShortFileSize(LocalContext.current, amount.bytes)
    return when {
        amount.empty -> stringResource(R.string.kept_nothing)

        kind == KeptKind.Pictures || kind == KeptKind.CoverThumbnails ->
            pluralStringResource(R.plurals.kept_pictures_size, amount.count, amount.count, size)

        else -> pluralStringResource(R.plurals.kept_count, amount.count, amount.count, size)
    }
}

private fun KeptAge.label() = when (this) {
    KeptAge.Week -> R.string.kept_age_week
    KeptAge.Month -> R.string.kept_age_month
    KeptAge.ThreeMonths -> R.string.kept_age_three_months
    KeptAge.Year -> R.string.kept_age_year
}

private fun KeptKind.title() = when (this) {
    KeptKind.Pictures -> R.string.kept_pictures
    KeptKind.CoverThumbnails -> R.string.kept_thumbnails
    KeptKind.Spotify -> R.string.kept_spotify
    KeptKind.Lyrics -> R.string.kept_lyrics
    KeptKind.Romanized -> R.string.kept_romanized
    KeptKind.About -> R.string.kept_about
    KeptKind.ArtistPictures -> R.string.kept_artist_pictures
    KeptKind.Popular -> R.string.kept_popular
}

private fun KeptKind.body() = when (this) {
    KeptKind.Pictures -> R.string.kept_pictures_body
    KeptKind.CoverThumbnails -> R.string.kept_thumbnails_body
    KeptKind.Spotify -> R.string.kept_spotify_body
    KeptKind.Lyrics -> R.string.kept_lyrics_body
    KeptKind.Romanized -> R.string.kept_romanized_body
    KeptKind.About -> R.string.kept_about_body
    KeptKind.ArtistPictures -> R.string.kept_artist_pictures_body
    KeptKind.Popular -> R.string.kept_popular_body
}

private fun KeptKind.question() = when (this) {
    KeptKind.Pictures -> R.string.kept_pictures_question
    KeptKind.CoverThumbnails -> R.string.kept_thumbnails_question
    KeptKind.Spotify -> R.string.kept_spotify_question
    KeptKind.Lyrics -> R.string.kept_lyrics_question
    KeptKind.Romanized -> R.string.kept_romanized_question
    KeptKind.About -> R.string.kept_about_question
    KeptKind.ArtistPictures -> R.string.kept_artist_pictures_question
    KeptKind.Popular -> R.string.kept_popular_question
}
