package io.github.sobakah.jewelcase.mobile.ui.library

import android.os.Environment
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState

/** The phone's shared Music folder, where the picker opens (DESIGN.md §4.1). */
private val musicFolderUri = DocumentsContract.buildDocumentUri(
    "com.android.externalstorage.documents",
    "primary:${Environment.DIRECTORY_MUSIC}"
)

@Composable
fun LibraryScreen(modifier: Modifier = Modifier, viewModel: LibraryViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val songs by viewModel.songCount.collectAsStateWithLifecycle()
    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.folderChosen(uri)
    }
    val choose = { chooseFolder.launch(musicFolderUri) }

    when (val s = state) {
        Library.State.Starting -> Unit

        Library.State.NoFolder, Library.State.FolderLost -> EmptyState(
            icon = painterResource(R.drawable.ic_library_music_filled),
            title = stringResource(R.string.library_empty_title),
            body = stringResource(
                if (s == Library.State.FolderLost) R.string.library_folder_lost else R.string.library_empty_body
            ),
            modifier = modifier,
            action = { Button(onClick = choose) { Text(stringResource(R.string.library_choose_folder)) } }
        )

        is Library.State.Scanning -> Column(
            modifier = modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(stringResource(R.string.library_scanning), style = MaterialTheme.typography.titleMedium)
            if (s.total > 0) {
                Text(stringResource(R.string.library_scanning_progress, s.done, s.total))
                LinearWavyProgressIndicator(progress = { s.done.toFloat() / s.total })
            } else {
                LinearWavyProgressIndicator()
            }
        }

        is Library.State.Ready, is Library.State.Failed -> Column(
            modifier = modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                pluralStringResource(R.plurals.library_songs, songs, songs),
                style = MaterialTheme.typography.headlineSmallEmphasized
            )
            if (s is Library.State.Failed) {
                Text(stringResource(R.string.library_scan_failed, s.reason), textAlign = TextAlign.Center)
            }
            (s as? Library.State.Ready)?.last?.let { last ->
                Text(
                    stringResource(
                        R.string.library_last_scan,
                        last.read,
                        last.removed,
                        last.unreadable.size,
                        last.listMillis + last.readMillis
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 16.dp)) {
                OutlinedButton(onClick = choose) { Text(stringResource(R.string.library_choose_other_folder)) }
                Button(onClick = viewModel::rescan) { Text(stringResource(R.string.library_rescan)) }
            }
        }
    }
}
