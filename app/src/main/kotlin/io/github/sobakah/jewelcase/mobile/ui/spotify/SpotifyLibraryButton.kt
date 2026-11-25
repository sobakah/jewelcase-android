package io.github.sobakah.jewelcase.mobile.ui.spotify

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyException
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * A save or follow on its way to Spotify (Jewelcase's: the button waits meanwhile), and what it
 * came to in a toast. The button is its own undo.
 */
class SpotifyLibraryToggle(private val scope: CoroutineScope, private val context: Context) {
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** [change] throws as SpotifyApi; [done] is the toast's text once it's made. */
    fun set(on: Boolean, change: suspend (Boolean) -> Unit, done: (Boolean) -> String) {
        if (_busy.value) return
        _busy.value = true
        scope.launch {
            val said = try {
                change(on)
                done(on)
            } catch (e: SpotifyException.Status) {
                if (e.status == 403) {
                    context.getString(R.string.spotify_library_connect_again)
                } else {
                    context.getString(R.string.spotify_library_failed, e.message ?: e.javaClass.simpleName)
                }
            } catch (e: IOException) {
                val reason = if (e is SpotifyException.RateLimited) {
                    context.getString(R.string.spotify_wait_minutes, e.waitSeconds / 60 + 1)
                } else {
                    e.message ?: e.javaClass.simpleName
                }
                context.getString(R.string.spotify_library_failed, reason)
            } finally {
                _busy.value = false
            }
            Toast.makeText(context, said, Toast.LENGTH_SHORT).show()
        }
    }
}

/** Save on a Spotify album page, Follow on an artist's: + when not, ✓ when in the library. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpotifyLibraryButton(
    on: Boolean,
    busy: Boolean,
    artist: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val label = stringResource(
        when {
            artist && on -> R.string.spotify_following
            artist -> R.string.spotify_follow
            on -> R.string.spotify_saved_album
            else -> R.string.spotify_save_album
        }
    )
    ToggleButton(
        checked = on,
        onCheckedChange = onChange,
        enabled = !busy,
        modifier = modifier
    ) {
        Icon(painterResource(if (on) R.drawable.ic_check else R.drawable.ic_add), contentDescription = null)
        Text(label, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
    }
}
