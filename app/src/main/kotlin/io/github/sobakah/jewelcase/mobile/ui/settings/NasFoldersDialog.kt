package io.github.sobakah.jewelcase.mobile.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.nas.ExcludedFolders
import io.github.sobakah.jewelcase.mobile.ui.components.DelayedLoadingIndicator
import io.github.sobakah.jewelcase.mobile.words
import kotlin.coroutines.cancellation.CancellationException

/**
 * Settings → NAS → *Folders to Pull* (DESIGN.md §4.4): the NAS's folders, one level at a time,
 * those with a tick pulled. A tap on a name opens the folder, unless it's left out as a whole; a
 * dash: only some of what's in it. [folders] lists a folder's own; when the NAS doesn't answer,
 * those left out are still there to be ticked again.
 */
@Composable
internal fun NasFoldersDialog(
    excluded: Set<String>,
    folders: suspend (String) -> List<String>,
    onSave: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    // Lists, which the saved state takes.
    var out by rememberSaveable { mutableStateOf(ArrayList(excluded)) }
    var path by rememberSaveable { mutableStateOf("") }
    val listed = remember { mutableStateMapOf<String, List<String>>() }
    var problem by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    LaunchedEffect(path) {
        problem = null
        if (path in listed) return@LaunchedEffect
        try {
            listed[path] = folders(path)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = e.words(context)
        }
    }
    val leftOut = remember(out) { ExcludedFolders(out) }
    val names = remember(listed[path], path) {
        val known = listed[path].orEmpty()
        val below = if (path.isEmpty()) "" else "$path/"
        val gone = excluded.filter { it.startsWith(below) }
            .map { it.removePrefix(below).substringBefore('/') }
            .filter { it !in known }
        (known + gone.distinct()).sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_nas_folders)) },
        text = {
            BackHandler(enabled = path.isNotEmpty()) { path = path.substringBeforeLast('/', "") }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.nas_folders_text))
                if (path.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { path = path.substringBeforeLast('/', "") }) {
                            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                        }
                        Text(path, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    }
                }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (path !in listed && problem == null) {
                    DelayedLoadingIndicator(Modifier.align(Alignment.CenterHorizontally))
                } else if (names.isEmpty() && problem == null) {
                    Text(stringResource(R.string.nas_folders_none))
                }
                LazyColumn(Modifier.heightIn(max = LIST_HEIGHT)) {
                    items(names, key = { "$path/$it" }) { name ->
                        val folder = if (path.isEmpty()) name else "$path/$name"
                        val isOut = leftOut.has(folder)
                        FolderRow(
                            name,
                            when {
                                isOut -> ToggleableState.Off
                                leftOut.someIn(folder) -> ToggleableState.Indeterminate
                                else -> ToggleableState.On
                            },
                            onToggle = { out = ArrayList(ExcludedFolders.change(out.toSet(), folder, !isOut)) },
                            onOpen = { path = folder }.takeIf { !isOut }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(out.toSet()) }) { Text(stringResource(R.string.nas_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun FolderRow(name: String, state: ToggleableState, onToggle: () -> Unit, onOpen: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        TriStateCheckbox(state, onClick = onToggle, modifier = Modifier.semantics { contentDescription = name })
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .then(if (onOpen == null) Modifier else Modifier.clickable(onClick = onOpen))
        ) {
            Text(
                name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (onOpen == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f).padding(vertical = 8.dp)
            )
            if (onOpen != null) Icon(painterResource(R.drawable.ic_keyboard_arrow_right), contentDescription = null)
        }
    }
}

private val LIST_HEIGHT = 360.dp
