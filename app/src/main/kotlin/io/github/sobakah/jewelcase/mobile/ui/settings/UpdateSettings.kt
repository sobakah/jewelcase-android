package io.github.sobakah.jewelcase.mobile.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.ui.components.UpdateDialog
import io.github.sobakah.jewelcase.mobile.updates.Updates
import kotlinx.coroutines.launch

/** Settings → About: the app's own updates (DESIGN.md §3.3). Nothing in a debug build, which has none. */
@Composable
fun UpdateSection() {
    val container = (LocalContext.current.applicationContext as JewelcaseApplication).container
    val updates = container.updates
    val supported by updates.supported.collectAsStateWithLifecycle()
    if (!supported) return
    val state by updates.state.collectAsStateWithLifecycle()
    val checks by container.settings.checkUpdates.collectAsStateWithLifecycle(true)
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf(false) }

    SwitchRow(R.string.settings_updates, R.string.settings_updates_body, checks) { on ->
        scope.launch {
            container.settings.setCheckUpdates(on)
            updates.checkIfDue()
        }
    }
    UpdateRow(state, onCheck = updates::check, onOpen = { open = true })
    if (open) UpdateDialog(updates, state, onDismiss = { open = false })
}

/** How the check went, and a tap to check, or to see what's new. */
@Composable
fun UpdateRow(state: Updates.State, onCheck: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    val release = when (state) {
        is Updates.State.Available -> state.release
        is Updates.State.Downloading -> state.release
        is Updates.State.Installing -> state.release
        else -> null
    }
    ListItem(
        supportingContent = {
            Text(
                when (state) {
                    Updates.State.Idle -> stringResource(R.string.settings_update_tap)

                    Updates.State.Checking -> stringResource(R.string.settings_update_checking)

                    Updates.State.UpToDate -> stringResource(R.string.settings_update_current)

                    is Updates.State.Failed -> stringResource(R.string.settings_update_failed, state.reason)

                    is Updates.State.Available -> state.problem ?: stringResource(R.string.settings_update_new)

                    is Updates.State.Downloading -> stringResource(
                        R.string.update_downloading,
                        Formatter.formatShortFileSize(context, state.done),
                        Formatter.formatShortFileSize(context, state.release.apk.size)
                    )

                    is Updates.State.Installing -> stringResource(R.string.update_installing)
                }
            )
        },
        modifier = Modifier.clickable(enabled = state != Updates.State.Checking) {
            if (release == null) onCheck() else onOpen()
        }
    ) {
        Text(
            release?.let { stringResource(R.string.settings_update_to, it.version.toString()) }
                ?: stringResource(R.string.settings_update_check)
        )
    }
}
