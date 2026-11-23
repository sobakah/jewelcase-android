package io.github.sobakah.jewelcase.mobile.ui.player

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.core.LyricLine
import io.github.sobakah.jewelcase.mobile.core.LyricsResult
import io.github.sobakah.jewelcase.mobile.core.LyricsSource
import io.github.sobakah.jewelcase.mobile.core.SongLyrics
import io.github.sobakah.jewelcase.mobile.lyrics.LyricsFinder
import io.github.sobakah.jewelcase.mobile.lyrics.LyricsRequest
import io.github.sobakah.jewelcase.mobile.lyrics.activeLine
import io.github.sobakah.jewelcase.mobile.lyrics.lineTimes
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.settings.LyricsLayout
import io.github.sobakah.jewelcase.mobile.ui.components.DelayedLoadingIndicator
import kotlinx.coroutines.delay

/** What the lyrics view knows: still looking, or the answer (`null`: nothing to show). */
private sealed interface Loaded {
    data object Looking : Loaded

    data class Done(val found: LyricsFinder.Found?) : Loaded
}

/**
 * The lyrics of the song that plays (DESIGN.md §7.3): synced lines centred, the current one
 * large and moved into place with a spring, the others dimmed; a tap on a line seeks there;
 * after a scroll by hand the view stops following for 3 s. Dual lines follow the *Lyrics
 * Layout* setting. A label says where the lyrics come from. Spotify songs ask LRCLIB, only while
 * this is on screen.
 */
@Composable
fun LyricsView(
    song: PlayerConnection.Song,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** The synced lines' start times once known (none for unsynced or no lyrics): the seek bar ticks there. */
    onLineTimes: (List<Long>) -> Unit = {}
) {
    val container = (LocalContext.current.applicationContext as JewelcaseApplication).container
    val layout by container.settings.lyricsLayout.collectAsStateWithLifecycle(LyricsLayout.OriginalTop)
    val romanize by container.settings.lyricsRomanize.collectAsStateWithLifecycle(null)
    val request = LyricsRequest(song.mediaId, song.title, song.artist, song.album, song.durationMs)
    val loaded by produceState<Loaded>(Loaded.Looking, song.mediaId, romanize) {
        value = Loaded.Looking
        val automatically = romanize ?: return@produceState
        value = Loaded.Done(container.lyrics.find(request, automatically))
    }
    LaunchedEffect(loaded) {
        val lyrics = ((loaded as? Loaded.Done)?.found?.result as? LyricsResult.Lyrics)?.lyrics
        onLineTimes(if (lyrics?.synced == true) lineTimes(lyrics.lines) else emptyList())
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (val state = loaded) {
            Loaded.Looking -> DelayedLoadingIndicator()

            is Loaded.Done -> when (val result = state.found?.result) {
                is LyricsResult.Lyrics -> Lines(result.lyrics, state.found.autoRomanized, positionMs, layout, onSeek)

                LyricsResult.Instrumental -> Note(stringResource(R.string.lyrics_instrumental))

                LyricsResult.NoLyrics -> Note(
                    stringResource(if (song.isStream) R.string.lyrics_none_lrclib else R.string.lyrics_none)
                )

                // Not asked: LRCLIB off, or waiting after it was busy; a library song's folder gone.
                null -> Note(
                    stringResource(if (song.isStream) R.string.lyrics_spotify_not_asked else R.string.lyrics_none)
                )
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(24.dp)
    )
}

@Composable
private fun Lines(
    lyrics: SongLyrics,
    autoRomanized: Boolean,
    positionMs: Long,
    layout: LyricsLayout,
    onSeek: (Long) -> Unit
) {
    val listState = rememberLazyListState()
    val active = if (lyrics.synced) activeLine(lyrics.lines, positionMs) else -1
    // When the user last scrolled by hand (their drags and flings, not the view's own scrolling);
    // following pauses for 3 s after it.
    var touchedAt by remember { mutableLongStateOf(0L) }
    val byHand = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) touchedAt = SystemClock.elapsedRealtime()
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                touchedAt = SystemClock.elapsedRealtime()
                return Velocity.Zero
            }
        }
    }
    LaunchedEffect(active, touchedAt) {
        if (active < 0) return@LaunchedEffect
        val wait = touchedAt + RESUME_AFTER_MS - SystemClock.elapsedRealtime()
        if (wait > 0) delay(wait)
        listState.animateScrollToItem(active)
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(lyrics.source.label()) +
                if (autoRomanized) " · " + stringResource(R.string.lyrics_romanized_automatically) else "",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // The current line sits a third of the way down; the first and last can get there too.
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = maxHeight / 3, bottom = maxHeight * 2 / 3),
                modifier = Modifier.fillMaxSize().nestedScroll(byHand)
            ) {
                itemsIndexed(lyrics.lines) { index, line ->
                    Line(
                        line,
                        layout,
                        when {
                            !lyrics.synced -> LineState.Plain
                            index == active -> LineState.Current
                            index < active -> LineState.Past
                            else -> LineState.Coming
                        },
                        onClick = line.timeMs?.takeIf { lyrics.synced }?.let { time -> { onSeek(time.toLong()) } }
                    )
                }
            }
        }
    }
}

private enum class LineState { Plain, Past, Current, Coming }

@Composable
private fun Line(line: LyricLine, layout: LyricsLayout, state: LineState, onClick: (() -> Unit)?) {
    val motion = MaterialTheme.motionScheme
    val alpha by animateFloatAsState(
        when (state) {
            LineState.Plain, LineState.Current -> 1f
            LineState.Coming -> 0.55f
            LineState.Past -> 0.35f
        },
        motion.defaultEffectsSpec(),
        label = "alpha"
    )
    val scale by animateFloatAsState(
        if (state ==
            LineState.Current
        ) {
            1f
        } else {
            0.92f
        },
        motion.defaultSpatialSpec(),
        label = "scale"
    )
    val secondary = line.secondary
    val (large, small) = when {
        layout == LyricsLayout.OriginalOnly || secondary == null -> line.primary to null
        layout == LyricsLayout.RomanizationTop -> secondary to line.primary
        else -> line.primary to secondary
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
            }
    ) {
        Text(
            // An empty line in synced lyrics is a pause between verses.
            large.ifEmpty { "♪" },
            style = if (state == LineState.Current) {
                MaterialTheme.typography.headlineSmallEmphasized
            } else {
                MaterialTheme.typography.headlineSmall
            },
            textAlign = TextAlign.Center
        )
        small?.let {
            Text(
                it,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** Jewelcase's labels for where lyrics came from. */
private fun LyricsSource.label() = when (this) {
    LyricsSource.LRC_FILE -> R.string.lyrics_source_lrc_file
    LyricsSource.TEXT_FILE -> R.string.lyrics_source_text_file
    LyricsSource.EMBEDDED -> R.string.lyrics_source_in_the_file
    LyricsSource.ONLINE -> R.string.lyrics_source_lrclib
}

private const val RESUME_AFTER_MS = 3_000L
