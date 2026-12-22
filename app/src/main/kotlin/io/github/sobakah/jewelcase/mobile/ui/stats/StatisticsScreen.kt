package io.github.sobakah.jewelcase.mobile.ui.stats

import android.app.Application
import android.content.res.Resources
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.core.PlayEntry
import io.github.sobakah.jewelcase.mobile.core.Ranked
import io.github.sobakah.jewelcase.mobile.core.Summary
import io.github.sobakah.jewelcase.mobile.core.Trend
import io.github.sobakah.jewelcase.mobile.core.creditsNaming
import io.github.sobakah.jewelcase.mobile.core.listeningSummary
import io.github.sobakah.jewelcase.mobile.library.db.AlbumPicture
import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import io.github.sobakah.jewelcase.mobile.library.db.loggedArtists
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.ui.LocalSongActions
import io.github.sobakah.jewelcase.mobile.ui.PageKey
import io.github.sobakah.jewelcase.mobile.ui.components.ConnectedChoice
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.unansweredToast
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A period's statistics, ready to show. */
data class StatsPage(
    val period: StatsPeriod,
    val summary: Summary,
    /** Listening time per bucket (ms). */
    val timeline: List<Pair<Bucket, Long>>,
    /** The log's rows by id (a Ranked's `trackId`): covers, pages, playing. */
    val rows: Map<Long, PlayLogEntity>,
    /** The most played artists by lowercase name. */
    val artists: Map<String, StatsArtist>,
    /** The most played albums' and songs' pictures, by row id; none where nothing is known yet. */
    val albumPictures: Map<Long, AlbumPicture>,
    val songPictures: Map<Long, AlbumPicture>,
    /** The library's albums among the most played: row id → album key. */
    val albumKeys: Map<Long, String>,
    /** The rows' songs the library has, by track id. */
    val inLibrary: Set<Long>,
    /** Whether plays are being logged. */
    val logging: Boolean
) {
    /** Spotify songs shown without a picture. */
    val songsWithoutPicture: List<String>
        get() = summary.albums.take(TOP_ALBUMS).filter { it.trackId !in albumPictures }.withUri() +
            summary.songs.take(TOP_SONGS).filter { it.trackId !in songPictures }.withUri()

    private fun List<Ranked>.withUri() = mapNotNull { rows[it.trackId]?.spotifyUri }
}

/**
 * An artist in the statistics: [key] in the library (null: not there), their picture, and the
 * Spotify songs of theirs played in the period, most played first (to find their Spotify page).
 */
data class StatsArtist(val name: String, val key: String?, val imageUrl: String?, val songs: List<String> = emptyList())

/** The least time between two readings of the page for new pictures. */
private const val PICTURES_MS = 1_000L

@OptIn(ExperimentalCoroutinesApi::class)
class StatisticsViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container
    private val settings = container.settings
    private val stats = container.statsDao
    private val dao = container.library.dao

    val page: StateFlow<StatsPage?> =
        combine(
            settings.statisticsPeriod,
            stats.count(),
            // Written one after another as they're found: not the whole page again for each.
            stats.pictures().conflate().transform {
                emit(it)
                delay(PICTURES_MS)
            },
            settings.listeningStats
        ) { period, _, _, logging ->
            period to logging
        }.mapLatest { (period, logging) -> withContext(Dispatchers.Default) { load(period, logging) } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        // Pictures found are written down, and the page is read again with them.
        viewModelScope.launch {
            page.filterNotNull().collect { page ->
                val shown = { this@StatisticsViewModel.page.value?.period == page.period }
                container.playPictures.songs(page.songsWithoutPicture, shown)
                val (library, others) = page.artists.values.filter { it.imageUrl == null }.partition { it.key != null }
                library.forEach { artist ->
                    dao.artist(artist.key!!).first()?.let { container.artistPictures.lookUp(it) }
                }
                container.playPictures.artists(others.map { it.name }, shown)
            }
        }
    }

    fun setPeriod(period: StatsPeriod) {
        viewModelScope.launch { settings.setStatisticsPeriod(period) }
    }

    private suspend fun load(period: StatsPeriod, logging: Boolean): StatsPage {
        val resources = getApplication<Application>().resources
        val patterns =
            DayPatterns(resources.getString(R.string.stats_day_long), resources.getString(R.string.stats_day_short))
        val locale = resources.configuration.locales[0]
        val buckets = buckets(period, ZonedDateTime.now(), stats.firstPlay(), locale, patterns)
        val from = buckets.first().start
        val to = buckets.last().end
        val current = stats.plays(from, to)
        // The period before, as long (none for All Time: nothing to compare with).
        val previous = if (period == StatsPeriod.All) emptyList() else stats.plays(from - (to - from), from)
        val knownNames = stats.artistNames().map { it.lowercase(Locale.ROOT) }
        val summary = listeningSummary(current.map(::entry), previous.map(::entry), knownNames)
        val timeline = buckets.map { bucket ->
            bucket to current.filter { it.played >= bucket.start && it.played < bucket.end }.sumOf { it.msPlayed }
        }
        val library = dao.artists().first().associateBy { it.name.lowercase(Locale.ROOT) }
        val artists = summary.artists.take(TOP_ARTISTS).associate { ranked ->
            val key = ranked.name.lowercase(Locale.ROOT)
            val known = library[key]
            val image = known?.imageUrl ?: container.shelfDao.knownNamed(ranked.name).first()?.imageUrl
                ?: stats.artistFound(ranked.name)?.imageUrl
            key to
                StatsArtist(
                    ranked.name,
                    known?.key,
                    image,
                    if (known ==
                        null
                    ) {
                        songsCreditedTo(ranked.name, current, knownNames)
                    } else {
                        emptyList()
                    }
                )
        }
        val rows = current.associateBy { it.id }
        val tracks = dao.tracksById(current.mapNotNull { it.trackId }.distinct()).associateBy { it.id }

        // A song's own cover, else its album's from whatever names it (the song may be gone).
        suspend fun picture(row: PlayLogEntity): AlbumPicture? =
            tracks[row.trackId]?.coverKey?.let { AlbumPicture(it, null, row.trackId) }
                ?: row.imageUrl?.let { AlbumPicture(null, it, null) }
                ?: stats.albumPicture(row.album, row.albumArtist ?: row.artist)
        val songPictures = summary.songs.take(TOP_SONGS).mapNotNull { song ->
            rows[song.trackId]?.let { picture(it) }?.let { song.trackId to it }
        }.toMap()
        val albumPictures = HashMap<Long, AlbumPicture>()
        val albumKeys = HashMap<Long, String>()
        for (album in summary.albums.take(TOP_ALBUMS)) {
            val row = rows[album.trackId] ?: continue
            // The library's cover before the image of the song played last.
            val found = stats.albumPicture(album.name, album.artist)
            val shown = found?.takeIf { it.coverKey != null && tracks[row.trackId]?.coverKey == null }
                ?: picture(row) ?: found
            shown?.let { albumPictures[album.trackId] = it }
            (tracks[row.trackId]?.id ?: found?.trackId)?.let { dao.albumKeyOf(it) }
                ?.let { albumKeys[album.trackId] = it }
        }
        return StatsPage(
            period, summary, timeline, rows, artists, albumPictures, songPictures, albumKeys, tracks.keys, logging
        )
    }

    private fun entry(row: PlayLogEntity) = PlayEntry(
        played = row.played,
        msPlayed = row.msPlayed.coerceAtLeast(0).toULong(),
        trackId = row.id,
        title = row.title,
        artist = row.artist,
        album = row.album,
        albumArtist = row.albumArtist,
        genre = row.genre
    )
}

/**
 * The Spotify songs among [plays] whose credit names [name] as the statistics count it (whole
 * names, [known] staying whole: "IU" isn't in "Julius"), most played first.
 */
internal fun songsCreditedTo(name: String, plays: List<PlayLogEntity>, known: List<String>): List<String> {
    val spotify = plays.filter { it.spotifyUri?.startsWith("spotify:track:") == true }
    val credits = spotify.mapNotNull { it.artist ?: it.albumArtist }.distinct()
    val naming = credits.zip(creditsNaming(name, credits, known)).filter { it.second }.mapTo(HashSet()) { it.first }
    return spotify.filter { (it.artist ?: it.albumArtist) in naming }
        .groupingBy { it.spotifyUri!! }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
}

/**
 * Listening statistics (Jewelcase's, CONCEPT.md §6.3): a week, a month, a year or all time;
 * the totals, listening time as bars, and the most played artists, albums, songs and genres,
 * each with how it moved against the period before.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatisticsScreen(open: (PageKey) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val viewModel = viewModel { StatisticsViewModel(app) }
    val page by viewModel.page.collectAsStateWithLifecycle()
    val player = LocalPlayer.current
    val actions = LocalSongActions.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current

    /** A Spotify artist being looked for: taps meanwhile ask nothing more. */
    var looking by remember { mutableStateOf<String?>(null) }

    /** The library's artist, else the Spotify artist found through their songs; null: nowhere to go. */
    fun openArtist(artist: StatsArtist): (() -> Unit)? = when {
        artist.key != null -> {
            { open(PageKey.ArtistPage(artist.key)) }
        }

        actions == null || artist.songs.isEmpty() -> null

        else -> {
            {
                if (looking == null) {
                    looking = artist.name
                    scope.launch {
                        try {
                            val page = actions.links.artistNamed(artist.name, artist.songs)
                            if (page != null) {
                                open(page)
                            } else {
                                Toast.makeText(
                                    context,
                                    resources.getString(R.string.stats_artist_not_found, artist.name),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            unansweredToast(context)
                        } finally {
                            looking = null
                        }
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.stats_title)) },
            navigationIcon = {
                IconButton(onClick = back) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                }
            }
        )
        val shown = page ?: return@Column
        ConnectedChoice(
            periods.map { it.second },
            periods.indexOfFirst { it.first == shown.period },
            onSelect = { viewModel.setPeriod(periods[it].first) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        val summary = shown.summary
        if (summary.plays == 0u) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(if (shown.logging) R.string.stats_nothing else R.string.stats_off),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            return@Column
        }
        val since = when (shown.period) {
            StatsPeriod.Week -> R.string.stats_since_week
            StatsPeriod.Month -> R.string.stats_since_month
            StatsPeriod.Year -> R.string.stats_since_year
            StatsPeriod.All -> null
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "totals") { Totals(summary) }
            item(key = "timeline") { Timeline(shown.timeline) }
            if (summary.artists.isNotEmpty()) {
                item(key = "artists-h") { Heading(R.string.stats_top_artists) }
                item(key = "artists") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(summary.artists.take(TOP_ARTISTS), key = { it.name }) { artist ->
                            val known = shown.artists[artist.name.lowercase(Locale.ROOT)]
                            Tile(
                                artist,
                                since,
                                round = true,
                                coverKey = null,
                                imageUrl = known?.imageUrl,
                                onClick = known?.let { artist -> openArtist(artist) }
                            )
                        }
                    }
                }
            }
            if (summary.albums.isNotEmpty()) {
                item(key = "albums-h") { Heading(R.string.stats_top_albums) }
                item(key = "albums") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(summary.albums.take(TOP_ALBUMS), key = { "${it.name}\u001f${it.artist}" }) { album ->
                            val picture = shown.albumPictures[album.trackId]
                            Tile(
                                album,
                                since,
                                round = false,
                                coverKey = picture?.coverKey,
                                imageUrl = picture?.imageUrl,
                                onClick = shown.albumKeys[album.trackId]?.let { { open(PageKey.AlbumPage(it)) } }
                            )
                        }
                    }
                }
            }
            val songs = summary.songs.take(TOP_SONGS)
            val queue = songs.mapNotNull { shown.queueSong(it) }
            if (songs.isNotEmpty()) {
                item(key = "songs-h") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(end = 16.dp)
                    ) {
                        Box(Modifier.weight(1f)) { Heading(R.string.stats_top_songs) }
                        FilledTonalButton(onClick = {
                            player.playSongs(queue, 0, "stats")
                        }) { Text(stringResource(R.string.stats_play)) }
                    }
                }
                itemsIndexed(songs, key = { _, s -> "${s.name}\u001f${s.artist}" }) { place, song ->
                    val own = shown.queueSong(song)
                    SongRow(
                        place + 1,
                        song,
                        since,
                        shown.songPictures[song.trackId],
                        onClick = own?.let { { player.playSongs(queue, queue.indexOf(it), "stats") } }
                    )
                }
            }
            if (summary.genres.isNotEmpty()) {
                item(key = "genres-h") { Heading(R.string.stats_top_genres) }
                val genres = summary.genres.take(TOP_GENRES)
                val most = genres.first().plays.toFloat()
                items(genres, key = { "genre:${it.name}" }) { genre -> GenreRow(genre, most, since) }
            }
        }
    }
}

/** The song to play again: its file, else on Spotify; null when neither is there. */
private fun StatsPage.queueSong(song: Ranked): QueueSong? {
    val row = rows[song.trackId] ?: return null
    if (row.trackId in inLibrary) return QueueSong.Library(row.trackId!!)
    val image = row.imageUrl ?: songPictures[song.trackId]?.imageUrl
    return row.spotifyUri?.let {
        QueueSong.Stream(it, row.title, loggedArtists(row.artist, row.albumArtist), row.album, row.durationMs, image)
    }
}

private val periods = listOf(
    StatsPeriod.Week to R.string.stats_week,
    StatsPeriod.Month to R.string.stats_month,
    StatsPeriod.Year to R.string.stats_year,
    StatsPeriod.All to R.string.stats_all
)

@Composable
private fun Heading(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() }
    )
}

/** Time listened, plays, songs, artists. */
@Composable
private fun Totals(summary: Summary) {
    val tiles = listOf(
        listened(summary.msPlayed.toLong()) to stringResource(R.string.stats_time),
        summary.plays.toString() to pluralStringResource(R.plurals.stats_plays_label, summary.plays.toInt()),
        summary.songs.size.toString() to pluralStringResource(R.plurals.stats_songs_label, summary.songs.size),
        summary.artists.size.toString() to pluralStringResource(R.plurals.stats_artists_label, summary.artists.size)
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        tiles.forEach { (value, label) ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {}
            ) {
                Column(
                    Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // "123 h 45 min" and "Wiedergaben" shrink until they fit their tile.
                    val number = MaterialTheme.typography.titleLarge
                    Text(value, style = number, maxLines = 1, autoSize = upTo(number))
                    val name = MaterialTheme.typography.labelMedium
                    Text(
                        label,
                        style = name,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        autoSize = upTo(name)
                    )
                }
            }
        }
    }
}

private fun upTo(style: TextStyle) = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = style.fontSize)

/** Listening time as bars; TalkBack reads the buckets that have any. */
@Composable
private fun Timeline(timeline: List<Pair<Bucket, Long>>) {
    val most = (timeline.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
    val bar = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val resources = LocalResources.current
    val spoken = timeline.filter {
        it.second > 0
    }.joinToString("; ") { (b, ms) -> "${b.name}: ${listened(resources, ms)}" }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) {
            contentDescription = spoken
        }
    ) {
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val slot = size.width / timeline.size
            val width = (slot * BAR_SHARE).coerceIn(1f, BAR_MAX.toPx())
            val corner = minOf(width / 2, BAR_CORNER.toPx())
            timeline.forEachIndexed { i, (_, ms) ->
                val height = if (ms == 0L) 2.dp.toPx() else (size.height * ms / most).coerceAtLeast(2.dp.toPx())
                drawRoundRect(
                    color = if (ms == 0L) empty else bar,
                    topLeft = androidx.compose.ui.geometry.Offset(i * slot + (slot - width) / 2, size.height - height),
                    size = androidx.compose.ui.geometry.Size(width, height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner)
                )
            }
        }
        // Each label starts under its bar and may run past it (most are empty), but not past the chart.
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            val slot = constraints.maxWidth.toFloat() / timeline.size
            val end = constraints.maxWidth
            timeline.forEachIndexed { i, (bucket, _) ->
                if (bucket.label.isNotEmpty()) {
                    Text(
                        bucket.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.layout { text, space ->
                            val label = text.measure(space.copy(minWidth = 0))
                            layout(label.width, label.height) {
                                label.placeRelative(minOf((slot * i).roundToInt(), end - label.width), 0)
                            }
                        }
                    )
                }
            }
        }
    }
}

/** An artist (round) or album: picture, name, plays and time, and its move. */
@Composable
private fun Tile(
    ranked: Ranked,
    since: Int?,
    round: Boolean,
    coverKey: String?,
    imageUrl: String?,
    onClick: (() -> Unit)?
) {
    // Its own label, so TalkBack names a tile cut off at the screen's edge too.
    val label = listOfNotNull(ranked.name, ranked.artist?.takeIf { !round }, plays(ranked)).joinToString(", ")
    Column(
        Modifier.width(112.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = label }
    ) {
        Box {
            Cover(
                coverKey,
                if (round) CircleShape else RoundedCornerShape(12.dp),
                Modifier.size(112.dp),
                imageUrl = imageUrl,
                placeholder = if (round) R.drawable.ic_person else R.drawable.ic_album
            )
        }
        Text(
            ranked.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp)
        )
        ranked.artist?.takeIf { !round }?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                plays(ranked),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f, fill = false)
            )
            TrendBadge(ranked.trend, since)
        }
    }
}

@Composable
private fun SongRow(place: Int, song: Ranked, since: Int?, picture: AlbumPicture?, onClick: (() -> Unit)?) {
    ListItem(
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    place.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(28.dp).padding(end = 8.dp)
                )
                Cover(picture?.coverKey, RoundedCornerShape(8.dp), Modifier.size(44.dp), imageUrl = picture?.imageUrl)
            }
        },
        supportingContent = {
            Text(
                listOfNotNull(song.artist, plays(song)).joinToString(" · "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = { TrendBadge(song.trend, since) },
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    ) { Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun GenreRow(genre: Ranked, most: Float, since: Int?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(genre.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                plays(genre),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TrendBadge(genre.trend, since)
        }
        LinearProgressIndicator(
            progress = { genre.plays.toFloat() / most },
            drawStopIndicator = {},
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
        )
    }
}

/** ↑3, ↓2 or New; nothing for the same place or nothing to compare with. */
@Composable
private fun TrendBadge(trend: Trend?, since: Int?) {
    if (trend == null || since == null) return
    val sinceText = stringResource(since)
    val (shown, spoken) = when (trend) {
        Trend.New -> stringResource(R.string.stats_new) to stringResource(R.string.stats_new_spoken, sinceText)

        is Trend.Moved -> when {
            trend.places > 0 ->
                "↑${trend.places}" to
                    pluralStringResource(R.plurals.stats_up, trend.places, trend.places, sinceText)

            trend.places < 0 ->
                "↓${-trend.places}" to
                    pluralStringResource(R.plurals.stats_down, -trend.places, -trend.places, sinceText)

            else -> return
        }
    }
    Text(
        shown,
        style = MaterialTheme.typography.labelSmall,
        color = when {
            trend is Trend.Moved && trend.places < 0 -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.primary
        },
        modifier = Modifier.padding(start = 6.dp).semantics { contentDescription = spoken }
    )
}

@Composable
private fun plays(ranked: Ranked) = pluralStringResource(
    R.plurals.stats_plays,
    ranked.plays.toInt(),
    ranked.plays.toInt(),
    listened(ranked.msPlayed.toLong())
)

@Composable
private fun listened(ms: Long) = listened(LocalResources.current, ms)

/** "2 h 5 min", "12 min", "45 s". */
private fun listened(resources: Resources, ms: Long): String {
    val minutes = (ms + 30_000) / 60_000
    return when {
        ms < 60_000 -> resources.getString(R.string.stats_seconds, ms / 1000)
        minutes < 60 -> resources.getString(R.string.stats_minutes, minutes)
        else -> resources.getString(R.string.stats_hours, minutes / 60, minutes % 60)
    }
}

private const val TOP_SONGS = 20
private const val TOP_ARTISTS = 8
private const val TOP_ALBUMS = 8
private const val TOP_GENRES = 6
private const val BAR_SHARE = 0.7f
private val BAR_MAX = 32.dp
private val BAR_CORNER = 4.dp
