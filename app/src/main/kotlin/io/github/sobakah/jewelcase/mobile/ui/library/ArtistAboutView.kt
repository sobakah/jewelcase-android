package io.github.sobakah.jewelcase.mobile.ui.library

import android.content.Context
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.AboutQuery
import io.github.sobakah.jewelcase.mobile.library.db.ArtistAboutEntity
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyUris
import io.github.sobakah.jewelcase.mobile.ui.components.DelayedLoadingIndicator
import io.github.sobakah.jewelcase.mobile.ui.spotify.Asked
import io.github.sobakah.jewelcase.mobile.words
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** How asking about an artist went: not asked, asking, Online off, failed. */
sealed interface AboutAsk {
    data object Idle : AboutAsk

    data object Asking : AboutAsk

    data object Off : AboutAsk

    data class Failed(val reason: String) : AboutAsk
}

/**
 * Whether what a page pulled down asked for is still under way: [releases] counts only where the
 * page asks for them ([asksReleases]; not for an artist who isn't followed), or it'd never end.
 */
fun stillAsking(releases: Asked, about: AboutAsk, asksReleases: Boolean = true): Boolean =
    (asksReleases && releases is Asked.Asking) || about == AboutAsk.Asking

/**
 * An artist page's *About* (the owner, 2026-11-25: a short text and links, as on the desktop,
 * but only when opened below the name): what's kept, and asking as the page opens, so it's
 * usually there when *About* is opened. [query] says who the artist is.
 */
class ArtistAboutState(
    private val scope: CoroutineScope,
    private val app: JewelcaseApplication,
    key: String,
    private val query: suspend () -> AboutQuery
) {
    val about: StateFlow<ArtistAboutEntity?> =
        app.container.library.dao.about(key).stateIn(scope, SharingStarted.Eagerly, null)
    private val _ask = MutableStateFlow<AboutAsk>(AboutAsk.Idle)
    val ask: StateFlow<AboutAsk> = _ask.asStateFlow()

    init {
        open()
    }

    /**
     * Asks, unless it was looked up lately ([force]: again now, the page pulled down). The
     * lookup runs on in the app when the page closes ([ArtistAboutLookup]).
     */
    fun open(force: Boolean = false) {
        if (_ask.value == AboutAsk.Asking) return
        scope.launch {
            if (app.container.settings.onlineLookups.first() != true) {
                _ask.value = AboutAsk.Off
                return@launch
            }
            _ask.value = AboutAsk.Asking
            _ask.value = try {
                app.container.artistAbout.about(query(), Locale.getDefault().language, force)
                AboutAsk.Idle
            } catch (e: IOException) {
                AboutAsk.Failed(e.words(app))
            }
        }
    }
}

/**
 * *About* under an artist's name: a button with a chevron; opened, Wikipedia's summary, where
 * it's from, and the links (Spotify, Wikipedia, MusicBrainz, the website). Asked when opened.
 */
@Composable
fun ArtistAbout(
    about: ArtistAboutEntity?,
    ask: AboutAsk,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val turn by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
        val state = stringResource(if (expanded) R.string.artist_about_shown else R.string.artist_about_hidden)
        TextButton(onClick = onToggle, modifier = Modifier.semantics { stateDescription = state }) {
            Text(stringResource(R.string.artist_about))
            Icon(
                painterResource(R.drawable.ic_keyboard_arrow_down),
                contentDescription = null,
                modifier = Modifier.padding(start = 4.dp).size(20.dp).rotate(turn)
            )
        }
        AnimatedVisibility(expanded) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            ) {
                val found = about != null && (about.mbid != null || about.wikidataId != null || about.spotifyId != null)
                when {
                    ask == AboutAsk.Asking && about == null -> DelayedLoadingIndicator()

                    ask == AboutAsk.Off && about == null -> Note(stringResource(R.string.artist_about_off))

                    ask is AboutAsk.Failed && about == null -> Note(
                        stringResource(R.string.artist_about_failed, ask.reason)
                    )

                    about != null && !found -> Note(stringResource(R.string.artist_about_none))
                }
                about?.bio?.let { bio ->
                    Text(bio, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(R.string.artist_about_from_wikipedia),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (about != null && found) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        about.spotifyId?.let { id ->
                            AssistChip(
                                onClick = { SpotifyUris.open(context, "spotify:artist:$id") },
                                label = { Text(stringResource(R.string.artist_link_spotify)) }
                            )
                        }
                        about.wikipediaUrl?.let { url ->
                            AssistChip(onClick = {
                                browse(context, url)
                            }, label = { Text(stringResource(R.string.artist_link_wikipedia)) })
                        }
                        about.mbid?.let { mbid ->
                            AssistChip(
                                onClick = { browse(context, "https://musicbrainz.org/artist/$mbid") },
                                label = { Text(stringResource(R.string.artist_link_musicbrainz)) }
                            )
                        }
                        about.website?.let { url ->
                            AssistChip(onClick = {
                                browse(context, url)
                            }, label = { Text(stringResource(R.string.artist_link_website)) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
}

private fun browse(context: Context, url: String) = CustomTabsIntent.Builder().build().launchUrl(context, url.toUri())
