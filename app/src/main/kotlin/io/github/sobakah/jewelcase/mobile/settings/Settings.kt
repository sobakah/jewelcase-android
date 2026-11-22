package io.github.sobakah.jewelcase.mobile.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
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

    private companion object {
        val SPOTIFY_CLIENT_ID = stringPreferencesKey("spotify_client_id")
        val MUSIC_FOLDER = stringPreferencesKey("music_folder")
    }
}
