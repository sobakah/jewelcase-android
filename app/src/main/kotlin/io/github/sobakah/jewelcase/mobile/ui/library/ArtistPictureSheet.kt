package io.github.sobakah.jewelcase.mobile.ui.library

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.ArtistPictures
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAccount
import io.github.sobakah.jewelcase.mobile.ui.components.AutomaticChoice
import io.github.sobakah.jewelcase.mobile.ui.components.DelayedLoadingIndicator
import io.github.sobakah.jewelcase.mobile.ui.components.OwnPictureButton
import io.github.sobakah.jewelcase.mobile.ui.components.PictureAsking
import io.github.sobakah.jewelcase.mobile.ui.components.PictureChoice
import io.github.sobakah.jewelcase.mobile.ui.components.PictureChoices
import io.github.sobakah.jewelcase.mobile.ui.components.PictureNote
import io.github.sobakah.jewelcase.mobile.ui.components.PictureSection
import io.github.sobakah.jewelcase.mobile.ui.components.PictureSheet
import io.github.sobakah.jewelcase.mobile.ui.components.rememberSheetScroll
import io.github.sobakah.jewelcase.mobile.ui.components.sheetScroll
import io.github.sobakah.jewelcase.mobile.words
import java.io.IOException
import kotlinx.coroutines.launch

/** What a source has to offer: still asking, off, failed, or its pictures. */
private sealed interface Offer {
    data object Asking : Offer

    data object Off : Offer

    data class Failed(val reason: String) : Offer

    /** [searched]: Spotify was asked (else these are the artists already known). */
    data class Pictures(val choices: List<Choice>, val searched: Boolean = true) : Offer
}

private data class Choice(val url: String, val label: String?)

/**
 * Choosing a library artist's picture (the owner's wish): *Automatic* (a followed Spotify
 * artist's, else Deezer's), one of Spotify's (known ones without asking; *Find on Spotify*
 * asks once), one of Deezer's artists of the name (one request, with Online on), or a photo
 * from the phone. The one chosen is marked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistPictureSheet(viewModel: ArtistViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as JewelcaseApplication).container
    val entry by viewModel.pictureEntry.collectAsStateWithLifecycle()
    val account by container.spotifyAccount.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var spotify by remember { mutableStateOf<Offer>(Offer.Asking) }
    var deezer by remember { mutableStateOf<Offer>(Offer.Asking) }
    LaunchedEffect(Unit) {
        spotify = Offer.Pictures(viewModel.knownSpotify().map { Choice(it.imageUrl!!, null) }, searched = false)
    }
    val fans = @Composable { count: Long -> pluralStringResource(R.plurals.artist_picture_fans, count.toInt(), count) }
    LaunchedEffect(Unit) {
        deezer = try {
            viewModel.deezerCandidates()?.let { list ->
                Offer.Pictures(list.map { Choice(it.picture, it.fans.toString()) })
            }
                ?: Offer.Off
        } catch (e: IOException) {
            Offer.Failed(e.words(context))
        }
    }
    val failedText = stringResource(R.string.artist_picture_own_failed)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { photo ->
        if (photo != null) {
            viewModel.chooseOwn(photo) { Toast.makeText(context, failedText.format(it), Toast.LENGTH_LONG).show() }
            onDismiss()
        }
    }
    val chosen = entry?.takeIf { it.pinned }
    val choose = { url: String, source: String ->
        viewModel.choose(url, source)
        onDismiss()
    }

    val round = CircleShape
    val choices = { list: List<Choice> -> list.map { PictureChoice(it.url, url = it.url, label = it.label) } }
    PictureSheet(stringResource(R.string.artist_picture_title), onDismiss) {
        AutomaticChoice(
            stringResource(R.string.artist_picture_automatic),
            stringResource(R.string.artist_picture_automatic_body),
            selected = chosen == null
        ) {
            if (chosen != null) viewModel.automatic()
            onDismiss()
        }

        PictureSection(stringResource(R.string.artist_picture_spotify))
        when (val offer = spotify) {
            is Offer.Pictures -> {
                if (offer.choices.isNotEmpty()) {
                    PictureChoices(choices(offer.choices), chosen?.url, round, R.drawable.ic_person) {
                        choose(it.id, ArtistPictures.SPOTIFY)
                    }
                } else if (account !is SpotifyAccount.State.Connected) {
                    PictureNote(stringResource(R.string.artist_picture_spotify_not_connected))
                } else if (offer.searched) {
                    PictureNote(stringResource(R.string.artist_picture_spotify_none))
                }
                if (!offer.searched && account is SpotifyAccount.State.Connected) {
                    TextButton(
                        onClick = {
                            spotify = Offer.Asking
                            scope.launch {
                                spotify = try {
                                    Offer.Pictures(viewModel.findOnSpotify().map { Choice(it.imageUrl!!, null) })
                                } catch (e: IOException) {
                                    Offer.Failed(e.words(context))
                                }
                            }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp)
                    ) { Text(stringResource(R.string.artist_picture_find_spotify)) }
                }
            }

            Offer.Asking -> PictureAsking()

            is Offer.Failed -> PictureNote(stringResource(R.string.artist_picture_failed, offer.reason))

            Offer.Off -> Unit
        }

        PictureSection(stringResource(R.string.artist_picture_deezer_source))
        when (val offer = deezer) {
            is Offer.Pictures -> if (offer.choices.isEmpty()) {
                PictureNote(stringResource(R.string.artist_picture_deezer_none))
            } else {
                PictureChoices(
                    choices(offer.choices.map { it.copy(label = it.label?.toLongOrNull()?.let { n -> fans(n) }) }),
                    chosen?.url,
                    round,
                    R.drawable.ic_person
                ) {
                    choose(it.id, ArtistPictures.SOURCE)
                }
            }

            Offer.Asking -> PictureAsking()

            Offer.Off -> PictureNote(stringResource(R.string.artist_picture_deezer_off))

            is Offer.Failed -> PictureNote(stringResource(R.string.artist_picture_failed, offer.reason))
        }

        PictureSection(stringResource(R.string.artist_picture_own_section))
        if (chosen?.source == ArtistPictures.OWN && chosen.url != null) {
            PictureChoices(
                listOf(PictureChoice(chosen.url, url = chosen.url)),
                chosen.url,
                round,
                R.drawable.ic_person
            ) {
                onDismiss()
            }
        }
        OwnPictureButton(stringResource(R.string.artist_picture_own)) {
            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
}
