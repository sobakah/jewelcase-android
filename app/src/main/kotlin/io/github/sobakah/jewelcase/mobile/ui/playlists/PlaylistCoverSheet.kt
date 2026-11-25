package io.github.sobakah.jewelcase.mobile.ui.playlists

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.ui.components.AutomaticChoice
import io.github.sobakah.jewelcase.mobile.ui.components.OwnPictureButton
import io.github.sobakah.jewelcase.mobile.ui.components.PictureChoice
import io.github.sobakah.jewelcase.mobile.ui.components.PictureChoices
import io.github.sobakah.jewelcase.mobile.ui.components.PictureNote
import io.github.sobakah.jewelcase.mobile.ui.components.PictureSection
import io.github.sobakah.jewelcase.mobile.ui.components.PictureSheet

/**
 * *Change Cover…* of a playlist (the owner, 2026-11-25: as the artist picture's sheet):
 * *Automatic* (the phone's playlists: their songs' covers; Spotify keeps a cover once it was
 * sent, so its playlists have none), the covers of the albums in it, and a photo of one's own.
 */
@Composable
fun PlaylistCoverSheet(
    /** The playlist's songs' covers, one per album, in its order. */
    albums: List<PictureChoice>,
    /** `null`: no *Automatic* (Spotify's playlists); else whether it's in use. */
    automatic: Boolean?,
    /** Its own cover's address (the phone's playlists), shown under *Your Photos*. */
    own: String?,
    onAutomatic: () -> Unit,
    onAlbum: (PictureChoice) -> Unit,
    onPhoto: (Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { photo ->
        if (photo != null) {
            onPhoto(photo)
            onDismiss()
        }
    }
    val shape = RoundedCornerShape(12.dp)
    PictureSheet(stringResource(R.string.playlist_cover_title), onDismiss) {
        if (automatic != null) {
            AutomaticChoice(
                stringResource(R.string.artist_picture_automatic),
                stringResource(R.string.playlist_cover_automatic_body),
                selected = automatic
            ) {
                if (!automatic) onAutomatic()
                onDismiss()
            }
        }
        PictureSection(stringResource(R.string.playlist_cover_albums))
        if (albums.isEmpty()) {
            PictureNote(stringResource(R.string.playlist_cover_no_albums))
        } else {
            PictureChoices(albums, chosen = null, shape = shape, placeholder = R.drawable.ic_album) {
                onAlbum(it)
                onDismiss()
            }
        }
        PictureSection(stringResource(R.string.artist_picture_own_section))
        if (own != null) {
            PictureChoices(listOf(PictureChoice(own, url = own)), own, shape, R.drawable.ic_queue_music) { onDismiss() }
        }
        OwnPictureButton(stringResource(R.string.artist_picture_own)) {
            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
}

/** The covers of the albums among [songs] (cover key, else Spotify's image), each once, at most [MAX_ALBUMS]. */
fun albumCovers(songs: List<Pair<String?, String?>>): List<PictureChoice> = songs
    .filter { it.first != null || it.second != null }
    .distinctBy { it.first ?: it.second }
    .take(MAX_ALBUMS)
    .map { (key, url) -> PictureChoice(key ?: url!!, url = url, coverKey = key) }

private const val MAX_ALBUMS = 40
