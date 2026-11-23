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
import io.github.sobakah.jewelcase.mobile.ui.components.DelayedLoadingIndicator
import io.github.sobakah.jewelcase.mobile.ui.components.rememberSheetScroll
import io.github.sobakah.jewelcase.mobile.ui.components.sheetScroll
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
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
            Offer.Failed(e.message ?: e.javaClass.simpleName)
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        val scroll = rememberScrollState()
        val atTop = { scroll.value == 0 }
        Column(
            Modifier.sheetScroll(rememberSheetScroll(atTop), atTop)
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Text(
                stringResource(R.string.artist_picture_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.artist_picture_automatic)) },
                supportingContent = { Text(stringResource(R.string.artist_picture_automatic_body)) },
                leadingContent = { RadioButton(selected = chosen == null, onClick = null) },
                colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable {
                    if (chosen != null) viewModel.automatic()
                    onDismiss()
                }
            )

            Section(stringResource(R.string.artist_picture_spotify))
            when (val offer = spotify) {
                is Offer.Pictures -> {
                    if (offer.choices.isNotEmpty()) {
                        Choices(offer.choices, chosen?.url) { choose(it, ArtistPictures.SPOTIFY) }
                    } else if (account !is SpotifyAccount.State.Connected) {
                        Note(stringResource(R.string.artist_picture_spotify_not_connected))
                    } else if (offer.searched) {
                        Note(stringResource(R.string.artist_picture_spotify_none))
                    }
                    if (!offer.searched && account is SpotifyAccount.State.Connected) {
                        TextButton(
                            onClick = {
                                spotify = Offer.Asking
                                scope.launch {
                                    spotify = try {
                                        Offer.Pictures(viewModel.findOnSpotify().map { Choice(it.imageUrl!!, null) })
                                    } catch (e: IOException) {
                                        Offer.Failed(e.message ?: e.javaClass.simpleName)
                                    }
                                }
                            },
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) { Text(stringResource(R.string.artist_picture_find_spotify)) }
                    }
                }

                Offer.Asking -> Asking()

                is Offer.Failed -> Note(stringResource(R.string.artist_picture_failed, offer.reason))

                Offer.Off -> Unit
            }

            Section(stringResource(R.string.artist_picture_deezer_source))
            when (val offer = deezer) {
                is Offer.Pictures -> if (offer.choices.isEmpty()) {
                    Note(stringResource(R.string.artist_picture_deezer_none))
                } else {
                    Choices(
                        offer.choices.map {
                            it.copy(label = it.label?.toLongOrNull()?.let { n -> fans(n) })
                        },
                        chosen?.url
                    ) {
                        choose(it, ArtistPictures.SOURCE)
                    }
                }

                Offer.Asking -> Asking()

                Offer.Off -> Note(stringResource(R.string.artist_picture_deezer_off))

                is Offer.Failed -> Note(stringResource(R.string.artist_picture_failed, offer.reason))
            }

            Section(stringResource(R.string.artist_picture_own_section))
            if (chosen?.source == ArtistPictures.OWN && chosen.url != null) {
                Choices(listOf(Choice(chosen.url, null)), chosen.url) { onDismiss() }
            }
            OutlinedButton(
                onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            ) { Text(stringResource(R.string.artist_picture_own)) }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp).semantics { heading() }
    )
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp)
    )
}

@Composable
private fun Asking() {
    Row(Modifier.padding(horizontal = 24.dp)) { DelayedLoadingIndicator() }
}

/** Round pictures in a row; the chosen one ringed. */
@Composable
private fun Choices(choices: List<Choice>, chosen: String?, onChoose: (String) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp)
    ) {
        choices.forEach { choice ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(96.dp).clip(MaterialTheme.shapes.medium).clickable { onChoose(choice.url) }
            ) {
                val ring = if (choice.url == chosen) {
                    Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape)
                } else {
                    Modifier
                }
                Cover(
                    null,
                    CircleShape,
                    Modifier.size(88.dp).then(ring),
                    imageUrl = choice.url,
                    placeholder = R.drawable.ic_person
                )
                choice.label?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}
