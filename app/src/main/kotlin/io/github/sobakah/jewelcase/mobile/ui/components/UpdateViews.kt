package io.github.sobakah.jewelcase.mobile.ui.components

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.updates.Release
import io.github.sobakah.jewelcase.mobile.updates.Updates

/** A newer release, over the mini player on every tab (Jewelcase's banner): a tap says what's new. */
@Composable
fun UpdateBanner(release: Release, onOpen: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.update_available, release.version.toString()),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClickLabel = stringResource(R.string.update_whats_new), onClick = onOpen)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            )
            IconButton(onClick = onLater) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.update_later))
            }
        }
    }
}

/**
 * What's new in the release found, then its download and installation; closes itself when there's
 * nothing to install any more.
 */
@Composable
fun UpdateDialog(
    state: Updates.State,
    onInstall: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    val release = when (state) {
        is Updates.State.Available -> state.release

        is Updates.State.Downloading -> state.release

        is Updates.State.Installing -> state.release

        else -> {
            LaunchedEffect(Unit) { onDismiss() }
            return
        }
    }
    val asked = state as? Updates.State.Available
    AlertDialog(
        // A tap beside it doesn't stop a download, nor hide it.
        onDismissRequest = { if (asked != null) onDismiss() },
        title = { Text(stringResource(R.string.update_available, release.version.toString())) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                when (state) {
                    is Updates.State.Downloading -> Progress(state.done, release.apk.size)

                    is Updates.State.Installing -> Text(stringResource(R.string.update_installing))

                    else -> {
                        asked?.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        // First: the notes may be long, and this would be below them, unseen.
                        Text(stringResource(R.string.update_closes, size(release.apk.size)))
                        if (release.notes.isNotEmpty()) Text(release.notes)
                    }
                }
            }
        },
        confirmButton = {
            if (asked != null) {
                TextButton(onClick = onInstall) { Text(stringResource(R.string.update_install)) }
            } else {
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            }
        },
        dismissButton = if (asked == null) {
            null
        } else {
            {
                TextButton(onClick = {
                    onSkip()
                    onDismiss()
                }) { Text(stringResource(R.string.update_skip)) }
                TextButton(onClick = {
                    onLater()
                    onDismiss()
                }) { Text(stringResource(R.string.update_later)) }
            }
        }
    )
}

/** [UpdateDialog] of the app's own updates. */
@Composable
fun UpdateDialog(updates: Updates, state: Updates.State, onDismiss: () -> Unit) = UpdateDialog(
    state,
    onInstall = updates::install,
    onLater = updates::later,
    onSkip = updates::skip,
    onCancel = updates::cancel,
    onDismiss = onDismiss
)

@Composable
private fun Progress(done: Long, total: Long) {
    Text(stringResource(R.string.update_downloading, size(done), size(total)))
    LinearProgressIndicator(progress = { done.toFloat() / total }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun size(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)
