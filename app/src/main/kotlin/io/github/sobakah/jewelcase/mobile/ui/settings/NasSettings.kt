package io.github.sobakah.jewelcase.mobile.ui.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.nas.NasPull
import io.github.sobakah.jewelcase.mobile.nas.PullRow
import io.github.sobakah.jewelcase.mobile.nas.WebDav
import io.github.sobakah.jewelcase.mobile.settings.NasSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → NAS (DESIGN.md §4.4): the WebDAV server, its certificate, Android 17's local
 * network permission, the music folder's write permission, the pull and the files gone from
 * the NAS. [onChooseMusicFolder]: the Library's folder picker (chosen again for writing).
 */
@Composable
fun NasSection(folderChosen: Boolean, onChooseMusicFolder: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as JewelcaseApplication).container
    val pull = container.nasPull
    val settings = container.settings
    val nas by settings.nas.collectAsStateWithLifecycle(null)
    val state by pull.state.collectAsStateWithLifecycle()
    val gone by pull.gone.collectAsStateWithLifecycle()
    val lastPull by settings.lastPull.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    // Permissions change outside the app (Settings → Apps): looked at again on coming back.
    var checks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        checks++
        onPauseOrDispose { }
    }
    val localNetwork = remember(checks) { pull.hasLocalNetwork() }
    var canWrite by remember { mutableStateOf(true) }
    LaunchedEffect(checks, folderChosen) { canWrite = pull.canWriteFolder() }
    val askLocalNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        checks++
    }
    var pending by remember { mutableStateOf<NasPull.State.Ready?>(null) }
    // The pull's notification: asked once when a pull starts; it runs without it too.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.let { pull.start(it.plan) }
        pending = null
    }
    val chooseCertificate = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                }.getOrNull()
            }.orEmpty()
            val blocks = WebDav.certificateBlocks(text)
            if (WebDav.parseCertificates(blocks).isEmpty()) {
                Toast.makeText(context, R.string.settings_nas_certificate_none, Toast.LENGTH_LONG).show()
            } else {
                settings.setNasCertificates(blocks)
            }
        }
    }

    ListItem(
        supportingContent = { Text(nas?.address ?: stringResource(R.string.settings_nas_not_set)) },
        modifier = Modifier.clickable { editing = true }
    ) { Text(stringResource(R.string.settings_nas_server)) }

    val current = nas
    if (current != null) {
        val certificates = remember(current.certificates) { WebDav.parseCertificates(current.certificates).size }
        ListItem(
            supportingContent = {
                Text(
                    if (certificates == 0) {
                        stringResource(R.string.settings_nas_certificate_system)
                    } else {
                        pluralStringResource(R.plurals.settings_nas_certificates, certificates, certificates)
                    }
                )
            },
            trailingContent = {
                if (certificates > 0) {
                    IconButton(onClick = { scope.launch { settings.setNasCertificates(null) } }) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            stringResource(R.string.settings_nas_certificate_remove)
                        )
                    }
                }
            },
            modifier = Modifier.clickable { chooseCertificate.launch(arrayOf("*/*")) }
        ) { Text(stringResource(R.string.settings_nas_certificate)) }

        if (!localNetwork) {
            ListItem(
                supportingContent = { Text(stringResource(R.string.settings_nas_local_network_body)) },
                modifier = Modifier.clickable { askLocalNetwork.launch(LOCAL_NETWORK) }
            ) { Text(stringResource(R.string.settings_nas_local_network)) }
        }
        if (folderChosen && !canWrite) {
            ListItem(
                supportingContent = { Text(stringResource(R.string.settings_nas_folder_write_body)) },
                modifier = Modifier.clickable(onClick = onChooseMusicFolder)
            ) { Text(stringResource(R.string.settings_nas_folder_write)) }
        }

        val pulling = state is NasPull.State.Pulling
        ListItem(
            supportingContent = { Text(pullStatus(context, state, lastPull)) },
            modifier = Modifier.clickable(enabled = state !is NasPull.State.Checking && localNetwork) {
                val s = state
                when (PullRow.tap(s)) {
                    PullRow.Tap.STOP -> pull.stop()

                    PullRow.Tap.START -> if (s is NasPull.State.Ready) {
                        if (needsNotificationPermission(context)) {
                            pending = s
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            pull.start(s.plan)
                        }
                    }

                    PullRow.Tap.CHECK -> pull.check()

                    PullRow.Tap.NOTHING -> Unit
                }
            }
        ) {
            Text(stringResource(if (pulling) R.string.settings_nas_pull_stop else R.string.settings_nas_pull))
        }

        if (PullRow.offersCheckAgain(state)) {
            ListItem(
                supportingContent = { Text(stringResource(R.string.settings_nas_check_again_body)) },
                modifier = Modifier.clickable(enabled = localNetwork) { pull.check() }
            ) { Text(stringResource(R.string.settings_nas_check_again)) }
        }

        if (gone.isNotEmpty() && !pulling) {
            ListItem(
                supportingContent = {
                    Text(pluralStringResource(R.plurals.settings_nas_gone_body, gone.size, gone.size))
                },
                modifier = Modifier.clickable { deleting = true }
            ) { Text(stringResource(R.string.settings_nas_gone)) }
        }
    }

    if (editing) {
        NasDialog(
            current = nas,
            hasPassword = remember { pull.password.load() != null },
            test = pull::test,
            onSave = { saved, password ->
                scope.launch {
                    settings.setNas(saved)
                    if (password != null) withContext(Dispatchers.IO) { pull.password.save(password) }
                    if (saved == null) withContext(Dispatchers.IO) { pull.password.save(null) }
                }
                editing = false
            },
            onDismiss = { editing = false }
        )
    }

    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(pluralStringResource(R.plurals.settings_nas_gone_title, gone.size, gone.size)) },
            text = { Text(stringResource(R.string.settings_nas_gone_text)) },
            confirmButton = {
                TextButton(onClick = {
                    pull.deleteGone()
                    deleting = false
                }) { Text(stringResource(R.string.settings_nas_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

private fun needsNotificationPermission(context: Context) =
    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

/** What the pull row says. */
@Composable
private fun pullStatus(context: Context, state: NasPull.State, lastPull: Long?): String {
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val last = lastPull?.let { DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), 60_000L).toString() }
    return when (state) {
        NasPull.State.Idle -> last?.let { stringResource(R.string.settings_nas_last_pull, it) }
            ?: stringResource(R.string.settings_nas_check)

        NasPull.State.Checking -> stringResource(R.string.settings_nas_checking)

        is NasPull.State.Ready -> {
            val plan = state.plan
            when {
                plan.download.isNotEmpty() ->
                    pluralStringResource(
                        R.plurals.settings_nas_to_pull,
                        plan.download.size,
                        plan.download.size,
                        size(plan.bytes)
                    )

                plan.adopt.isNotEmpty() ->
                    pluralStringResource(R.plurals.settings_nas_adopt, plan.adopt.size, plan.adopt.size)

                else -> stringResource(
                    R.string.settings_nas_up_to_date,
                    last ?: stringResource(R.string.settings_sync_never)
                )
            }
        }

        is NasPull.State.Pulling -> pluralStringResource(
            R.plurals.settings_nas_pulling,
            state.progress.totalFiles,
            state.progress.doneFiles,
            state.progress.totalFiles,
            size(state.progress.doneBytes),
            size(state.progress.totalBytes)
        )

        is NasPull.State.Done -> {
            val result = state.result
            pluralStringResource(R.plurals.settings_nas_pulled, result.downloaded, result.downloaded) +
                if (result.failed.isEmpty()) {
                    ""
                } else {
                    pluralStringResource(
                        R.plurals.settings_nas_pull_failed_files,
                        result.failed.size,
                        result.failed.size,
                        result.failed.first().second
                    )
                }
        }

        is NasPull.State.NoRoom -> stringResource(R.string.settings_nas_no_room, size(state.needed), size(state.free))

        is NasPull.State.Failed -> stringResource(R.string.settings_nas_failed, state.reason)
    }
}

/**
 * The NAS's WebDAV server: address, user, password, its music and sync folders. *Save* tests the
 * connection first; when that fails, it says why and *Save* saves anyway on a second tap (away
 * from home the NAS doesn't answer).
 */
@Composable
private fun NasDialog(
    current: NasSettings?,
    hasPassword: Boolean,
    test: suspend (NasSettings, String?) -> String?,
    onSave: (NasSettings?, String?) -> Unit,
    onDismiss: () -> Unit
) {
    var address by rememberSaveable { mutableStateOf(current?.address.orEmpty()) }
    var user by rememberSaveable { mutableStateOf(current?.user.orEmpty()) }
    var password by rememberSaveable { mutableStateOf("") }
    var music by rememberSaveable { mutableStateOf(current?.musicFolder ?: NasSettings.MUSIC) }
    var sync by rememberSaveable { mutableStateOf(current?.syncFolder ?: NasSettings.SYNC) }
    var problem by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val valid = WebDav.normalize(address) != null && user.isNotBlank()

    fun settings() = NasSettings(
        address = address.trim(),
        user = user.trim(),
        musicFolder = music.trim().trim('/').ifEmpty { NasSettings.MUSIC },
        syncFolder = sync.trim().trim('/').ifEmpty { NasSettings.SYNC },
        certificates = current?.certificates.orEmpty()
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.nas_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.nas_dialog_text))
                Field(address, {
                    address = it
                    problem = null
                }, R.string.nas_address, KeyboardType.Uri)
                Field(user, {
                    user = it
                    problem = null
                }, R.string.nas_user)
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        problem = null
                    },
                    label = {
                        Text(stringResource(if (hasPassword) R.string.nas_password_kept else R.string.nas_password))
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )
                Field(music, {
                    music = it
                    problem = null
                }, R.string.nas_music_folder)
                Field(sync, {
                    sync = it
                    problem = null
                }, R.string.nas_sync_folder)
                when {
                    testing -> Text(stringResource(R.string.nas_testing))
                    problem != null -> Text(problem!!, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid && !testing,
                onClick = {
                    val chosen = settings()
                    val newPassword = password.ifEmpty { null }
                    if (problem != null) {
                        onSave(chosen, newPassword) // tested and failed: saved anyway
                        return@TextButton
                    }
                    testing = true
                    scope.launch {
                        val why = test(chosen, newPassword)
                        testing = false
                        if (why == null) onSave(chosen, newPassword) else problem = why
                    }
                }
            ) { Text(stringResource(R.string.nas_save)) }
        },
        dismissButton = {
            if (current != null) {
                TextButton(onClick = { onSave(null, null) }) { Text(stringResource(R.string.nas_forget)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    )
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: Int, type: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth()
    )
}

/** Asked only from Android 17 on (NasPull.hasLocalNetwork is true below it, so the row is hidden). */
@android.annotation.SuppressLint("InlinedApi")
private const val LOCAL_NETWORK = Manifest.permission.ACCESS_LOCAL_NETWORK
