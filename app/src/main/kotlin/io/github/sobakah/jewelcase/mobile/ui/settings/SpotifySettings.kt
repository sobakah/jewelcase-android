package io.github.sobakah.jewelcase.mobile.ui.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAccount
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAuth
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyUris
import java.security.MessageDigest

/**
 * Settings → Spotify (DESIGN.md §7.3): the client ID with its setup steps, the account, and
 * whether the Spotify app is there (it plays Spotify's songs).
 */
@Composable
fun SpotifySettings(
    account: SpotifyAccount.State,
    clientId: String?,
    /** Connected, but without a permission added since: offer *Connect Again*. */
    needsReconnect: Boolean,
    onEditClientId: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    val context = LocalContext.current
    var appInstalled by remember { mutableStateOf(spotifyInstalled(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { appInstalled = spotifyInstalled(context) }

    ListItem(
        supportingContent = {
            Text(clientId?.let { "${it.take(4)}…${it.takeLast(4)}" } ?: stringResource(R.string.spotify_client_id_none))
        },
        modifier = Modifier.clickable(onClick = onEditClientId)
    ) { Text(stringResource(R.string.spotify_client_id_title)) }

    when (account) {
        is SpotifyAccount.State.Connected -> {
            ListItem(
                supportingContent = { Text(stringResource(R.string.spotify_connected_as, account.name)) },
                trailingContent = {
                    TextButton(onClick = onDisconnect) { Text(stringResource(R.string.spotify_disconnect)) }
                }
            ) { Text(stringResource(R.string.spotify_account)) }
            if (needsReconnect && clientId != null) {
                ListItem(
                    supportingContent = {
                        Text(
                            account.problem?.let { stringResource(R.string.spotify_failed, it) }
                                ?: stringResource(R.string.spotify_reconnect_body)
                        )
                    },
                    modifier = Modifier.clickable(onClick = onConnect)
                ) { Text(stringResource(R.string.spotify_reconnect)) }
            }
        }

        SpotifyAccount.State.InBrowser, SpotifyAccount.State.Finishing -> ListItem(
            supportingContent = { Text(stringResource(R.string.spotify_finishing)) }
        ) { Text(stringResource(R.string.spotify_account)) }

        else -> ListItem(
            supportingContent = {
                Text(
                    when {
                        clientId == null -> stringResource(R.string.spotify_connect_needs_id)

                        account is SpotifyAccount.State.Failed -> stringResource(
                            R.string.spotify_failed,
                            account.reason
                        )

                        account == SpotifyAccount.State.LoggedOut -> stringResource(R.string.spotify_logged_out)

                        else -> stringResource(R.string.spotify_connect_body)
                    }
                )
            },
            modifier = Modifier.clickable(enabled = clientId != null, onClick = onConnect)
        ) { Text(stringResource(R.string.spotify_connect)) }
    }

    ListItem(
        supportingContent = {
            Text(stringResource(if (appInstalled) R.string.spotify_app_installed else R.string.spotify_app_missing))
        },
        modifier = Modifier.clickable(enabled = !appInstalled) {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, "market://details?id=${SpotifyUris.SPOTIFY_PACKAGE}".toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    ) { Text(stringResource(R.string.spotify_app)) }
}

/** The client ID, with the steps to make one (as Jewelcase's Preferences → Spotify). */
@Composable
fun ClientIdDialog(current: String?, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf(current.orEmpty()) }
    val valid = text.isBlank() || text.trim().matches(Regex("[0-9a-fA-F]{32}"))
    val fingerprint = remember(context) { signingFingerprint(context) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.spotify_client_id_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.spotify_setup_1))
                TextButton(
                    onClick = {
                        CustomTabsIntent.Builder().build().launchUrl(context, DASHBOARD.toUri())
                    }
                ) { Text(stringResource(R.string.spotify_open_dashboard)) }
                Text(stringResource(R.string.spotify_setup_2))
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Value(SpotifyAuth.REDIRECT_URI)
                        Text(stringResource(R.string.spotify_setup_3))
                        Value(context.packageName)
                        Text(stringResource(R.string.spotify_setup_4))
                        Value(fingerprint ?: "?")
                    }
                }
                Text(stringResource(R.string.spotify_setup_5))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.spotify_client_id_label)) },
                    singleLine = true,
                    isError = !valid,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.trim().ifEmpty { null }) }, enabled = valid) {
                Text(stringResource(R.string.spotify_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun Value(text: String) {
    Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
}

private const val DASHBOARD = "https://developer.spotify.com/dashboard"

private fun spotifyInstalled(context: Context) = try {
    context.packageManager.getPackageInfo(SpotifyUris.SPOTIFY_PACKAGE, 0)
    true
} catch (_: PackageManager.NameNotFoundException) {
    false
}

/** The SHA-1 of this app's signing certificate, as Spotify's dashboard asks for it ("AB:CD:…"). */
private fun signingFingerprint(context: Context): String? = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    val cert = info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray() ?: return null
    MessageDigest.getInstance("SHA-1").digest(cert).joinToString(":") { "%02X".format(it) }
}.getOrNull()
