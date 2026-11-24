package io.github.sobakah.jewelcase.mobile.ui.components

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.sync.SyncController

/** One entry of a tab's ⋮ menu. */
data class TabMenuItem(val label: Int, val onClick: () -> Unit)

/**
 * A tab's bar, the same on the Library and the Playlists: its title, or the open search's field
 * (Back, or the arrow, closes it); the search, the view's own buttons ([actions]: sort, grid or
 * list) and the ⋮ menu, whose [menu] entries come before the desktop sync (with a sync folder
 * set), *Statistics* and *Settings*.
 */
@Composable
fun TabTopBar(
    title: String,
    query: String?,
    onQuery: (String?) -> Unit,
    searchHint: String,
    menu: List<TabMenuItem>,
    onStatistics: () -> Unit,
    onSettings: () -> Unit,
    actions: @Composable () -> Unit = {}
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val sync = rememberDesktopSync()
    BackHandler(enabled = query != null) { onQuery(null) }
    TopAppBar(
        title = {
            if (query == null) {
                Text(title)
            } else {
                TextField(
                    value = query,
                    onValueChange = { onQuery(it) },
                    placeholder = { Text(searchHint, maxLines = 1) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
        },
        navigationIcon = {
            if (query != null) {
                IconButton(onClick = { onQuery(null) }) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.library_search_close))
                }
            }
        },
        actions = {
            if (query == null) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(painterResource(R.drawable.ic_search), searchHint)
                }
            } else if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.search_clear))
                }
            }
            actions()
            Box {
                IconButton(onClick = { open = true }) {
                    Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options))
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    val entries = menu + listOfNotNull(
                        sync?.let { TabMenuItem(R.string.settings_sync, it) },
                        TabMenuItem(R.string.stats_title, onStatistics),
                        TabMenuItem(R.string.settings_title, onSettings)
                    )
                    entries.forEach { entry ->
                        DropdownMenuItem(
                            text = { Text(stringResource(entry.label)) },
                            onClick = {
                                open = false
                                entry.onClick()
                            }
                        )
                    }
                }
            }
        }
    )
}

/** The desktop sync now, saying how it went; `null` without a sync folder. */
@Composable
private fun rememberDesktopSync(): (() -> Unit)? {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = (context.applicationContext as JewelcaseApplication).container
    val syncFolder by container.settings.syncFolder.collectAsStateWithLifecycle(null)
    if (syncFolder == null) return null
    return {
        container.desktopSync.syncNow { state ->
            Toast.makeText(context, syncSaid(resources, state), Toast.LENGTH_SHORT).show()
        }
    }
}

/** How a sync from the menu went, as a toast says it (Settings' words). */
private fun syncSaid(resources: android.content.res.Resources, state: SyncController.State): String = when (state) {
    is SyncController.State.Done -> when {
        state.devices.isEmpty() -> resources.getString(R.string.settings_sync_alone)
        state.synced.isEmpty() -> resources.getString(R.string.settings_sync_all_off)
        else -> resources.getString(R.string.settings_sync_done, state.synced.joinToString(", "))
    }

    is SyncController.State.Failed -> resources.getString(R.string.settings_sync_failed, state.reason)

    else -> ""
}
