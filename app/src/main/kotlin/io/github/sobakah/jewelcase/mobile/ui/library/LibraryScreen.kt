package io.github.sobakah.jewelcase.mobile.ui.library

import android.os.Environment
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState

/** The phone's shared Music folder, where the picker opens (DESIGN.md §4.1). */
private val musicFolderUri = DocumentsContract.buildDocumentUri(
    "com.android.externalstorage.documents",
    "primary:${Environment.DIRECTORY_MUSIC}"
)

@Composable
fun LibraryScreen(modifier: Modifier = Modifier, viewModel: LibraryViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.folderChosen(uri)
    }
    val choose = { chooseFolder.launch(musicFolderUri) }

    when (val s = state) {
        LibraryViewModel.State.NoFolder -> EmptyState(
            icon = painterResource(R.drawable.ic_library_music_filled),
            title = stringResource(R.string.library_empty_title),
            body = stringResource(R.string.library_empty_body),
            modifier = modifier,
            action = {
                Button(onClick = choose) { Text(stringResource(R.string.library_choose_folder)) }
            }
        )

        is LibraryViewModel.State.Scanning -> Column(
            modifier = modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(stringResource(R.string.library_scanning), style = MaterialTheme.typography.titleMedium)
            if (s.total > 0) {
                LinearWavyProgressIndicator(progress = { s.done.toFloat() / s.total })
            } else {
                LinearWavyProgressIndicator()
            }
        }

        is LibraryViewModel.State.Scanned -> Column(
            modifier = modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                pluralStringResource(R.plurals.library_spike_songs, s.songs, s.songs),
                style = MaterialTheme.typography.headlineSmallEmphasized
            )
            Text(stringResource(R.string.library_spike_isrc, s.withIsrc))
            Text(stringResource(R.string.library_spike_lyrics, s.withLyrics, s.withSyncedLyrics))
            Text(stringResource(R.string.library_spike_unreadable, s.unreadable))
            Text(
                stringResource(R.string.library_spike_time, s.listMillis, s.readMillis),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = choose, modifier = Modifier.padding(top = 16.dp)) {
                Text(stringResource(R.string.library_choose_other_folder))
            }
        }
    }
}
