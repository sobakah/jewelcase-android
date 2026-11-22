package io.github.sobakah.jewelcase.mobile.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.sobakah.jewelcase.mobile.playback.ReplayGainMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** The app's settings (DataStore). */
class Settings(private val context: Context) {

    /** The Spotify client ID the user entered; never built into the app (DESIGN.md §5.2). */
    val spotifyClientId: Flow<String?> = context.dataStore.data.map { it[SPOTIFY_CLIENT_ID] }

    suspend fun setSpotifyClientId(clientId: String?) {
        context.dataStore.edit {
            if (clientId.isNullOrBlank()) it.remove(SPOTIFY_CLIENT_ID) else it[SPOTIFY_CLIENT_ID] = clientId.trim()
        }
    }

    /** The music folder's document tree URI (DESIGN.md §4.1). */
    val musicFolder: Flow<String?> = context.dataStore.data.map { it[MUSIC_FOLDER] }

    suspend fun setMusicFolder(treeUri: String) {
        context.dataStore.edit { it[MUSIC_FOLDER] = treeUri }
    }

    /** ReplayGain: Off / Automatic / Track / Album (DESIGN.md §6.2; Jewelcase's default: auto). */
    val replayGain: Flow<ReplayGainMode> = context.dataStore.data.map { ReplayGainMode.fromKey(it[REPLAY_GAIN]) }

    suspend fun setReplayGain(mode: ReplayGainMode) {
        context.dataStore.edit { it[REPLAY_GAIN] = mode.key }
    }

    /** Restore the queue at start, paused where it was (on by default). */
    val restoreQueue: Flow<Boolean> = context.dataStore.data.map { it[RESTORE_QUEUE] ?: true }

    suspend fun setRestoreQueue(on: Boolean) {
        context.dataStore.edit { it[RESTORE_QUEUE] = on }
    }

    private companion object {
        val SPOTIFY_CLIENT_ID = stringPreferencesKey("spotify_client_id")
        val MUSIC_FOLDER = stringPreferencesKey("music_folder")
        val REPLAY_GAIN = stringPreferencesKey("replay_gain")
        val RESTORE_QUEUE = booleanPreferencesKey("restore_queue")
    }
}
