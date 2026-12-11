package io.github.sobakah.jewelcase.mobile.ui.player

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.core.HanReading
import io.github.sobakah.jewelcase.mobile.core.LyricLine
import io.github.sobakah.jewelcase.mobile.core.LyricsResult
import io.github.sobakah.jewelcase.mobile.core.LyricsSource
import io.github.sobakah.jewelcase.mobile.core.SongLyrics
import io.github.sobakah.jewelcase.mobile.library.db.SongLanguageEntity
import io.github.sobakah.jewelcase.mobile.lyrics.LyricsFinder
import io.github.sobakah.jewelcase.mobile.lyrics.LyricsRequest
import io.github.sobakah.jewelcase.mobile.lyrics.activeLine
import io.github.sobakah.jewelcase.mobile.lyrics.lineTimes
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.settings.LyricsLayout
import io.github.sobakah.jewelcase.mobile.ui.components.DelayedLoadingIndicator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the lyrics view knows: still looking, or the answer for a song (`null`: nothing to show). */
private sealed interface Loaded {
    data object Looking : Loaded

    data class Done(val mediaId: String, val found: LyricsFinder.Found?) : Loaded
}

/**
 * The chosen reading of the song [mediaId]: its key (`null`: none, nothing to keep by) and the
 * choice. A song change leaves the last song's for a moment: [forSong] passes only the song's own.
 */
internal data class Choice(val mediaId: String, val song: String?, val language: String?)

/** This choice if it is [mediaId]'s, else `null` (not known yet). */
internal fun Choice?.forSong(mediaId: String): Choice? = this?.takeIf { it.mediaId == mediaId }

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
    /** Where the song is: read for the current line only, which changes far less often. */
    position: () -> Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** The synced lines' start times once known (none for unsynced or no lyrics): the seek bar ticks there. */
    onLineTimes: (List<Long>) -> Unit = {}
) {
    val container = (LocalContext.current.applicationContext as JewelcaseApplication).container
    val layout by container.settings.lyricsLayout.collectAsStateWithLifecycle(LyricsLayout.OriginalTop)
    val romanize by container.settings.lyricsRomanize.collectAsStateWithLifecycle(null)
    val request = LyricsRequest(song.mediaId, song.title, song.artist, song.album, song.durationMs)
    // The reading chosen for the song (Mandarin, Cantonese), as it changes.
    val choice by produceState<Choice?>(null, song.mediaId) {
        value = null
        val key = container.lyrics.songKey(request)
        if (key == null) {
            value = Choice(song.mediaId, null, null)
            return@produceState
        }
        container.library.dao.songLanguage(key).collect { value = Choice(song.mediaId, key, it) }
    }
    val loaded by produceState<Loaded>(Loaded.Looking, song.mediaId, romanize, choice) {
        // Another reading of the same song: the lines stay until the new ones are there.
        if ((value as? Loaded.Done)?.mediaId != song.mediaId) value = Loaded.Looking
        val automatically = romanize ?: return@produceState
        val chosen = choice.forSong(song.mediaId) ?: return@produceState
        value = Loaded.Done(song.mediaId, container.lyrics.find(request, automatically, chosen.language))
    }
    val scope = rememberCoroutineScope()
    val choose: ((String?) -> Unit)? = choice.forSong(song.mediaId)?.song?.let { key ->
        { language: String? ->
            scope.launch {
                if (language == null) {
                    container.library.dao.forgetSongLanguage(key)
                } else {
                    container.library.dao.chooseSongLanguage(
                        SongLanguageEntity(key, language, System.currentTimeMillis())
                    )
                }
            }
        }
    }
    LaunchedEffect(loaded) {
        val lyrics = ((loaded as? Loaded.Done)?.found?.result as? LyricsResult.Lyrics)?.lyrics
        onLineTimes(if (lyrics?.synced == true) lineTimes(lyrics.lines) else emptyList())
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (val state = loaded) {
            Loaded.Looking -> DelayedLoadingIndicator()

            is Loaded.Done -> when (val result = state.found?.result) {
                is LyricsResult.Lyrics -> Lines(
                    result.lyrics,
                    state.found.autoRomanized,
                    position,
                    layout,
                    onSeek,
                    reading = state.found.reading?.takeIf { layout != LyricsLayout.OriginalOnly },
                    chosen = choice.forSong(song.mediaId)?.language,
                    onChoose = choose
                )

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
    position: () -> Long,
    layout: LyricsLayout,
    onSeek: (Long) -> Unit,
    reading: HanReading? = null,
    chosen: String? = null,
    onChoose: ((String?) -> Unit)? = null
) {
    val listState = rememberLazyListState()
    // Composed again when the line changes, not at every tick of the position.
    val active by remember(lyrics, position) {
        derivedStateOf { if (lyrics.synced) activeLine(lyrics.lines, position()) else -1 }
    }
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 4.dp)
        ) {
            Text(
                stringResource(lyrics.source.label()) +
                    if (autoRomanized) " · " + stringResource(R.string.lyrics_romanized_automatically) else "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (reading != null && onChoose != null) ReadingMenu(reading, chosen, onChoose)
        }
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

/**
 * How the lyrics' Chinese reads, and the choice for the song: Mandarin (Pīnyīn), Cantonese
 * (Jyutping), or by itself again (the desktop's pill over its lyrics).
 */
@Composable
private fun ReadingMenu(reading: HanReading, chosen: String?, onChoose: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = stringResource(
        if (reading == HanReading.CANTONESE) R.string.lyrics_reading_cantonese else R.string.lyrics_reading_mandarin
    )
    val described = stringResource(R.string.lyrics_reading_description, name)
    Box {
        TextButton(
            onClick = { open = true },
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.heightIn(min = 32.dp).semantics { contentDescription = described }
        ) {
            Text(
                name,
                style = MaterialTheme.typography.labelMedium
            )
            Icon(painterResource(R.drawable.ic_keyboard_arrow_down), contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                "zh" to R.string.lyrics_reading_choose_mandarin,
                "yue" to R.string.lyrics_reading_choose_cantonese,
                null to R.string.lyrics_reading_automatic
            ).forEach { (language, label) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    trailingIcon = if (language == chosen) {
                        { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        open = false
                        if (language != chosen) onChoose(language)
                    }
                )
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
