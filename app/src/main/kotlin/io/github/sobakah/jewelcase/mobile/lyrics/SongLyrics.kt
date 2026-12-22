package io.github.sobakah.jewelcase.mobile.lyrics

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import io.github.sobakah.jewelcase.mobile.core.HanReading
import io.github.sobakah.jewelcase.mobile.core.LyricLine
import io.github.sobakah.jewelcase.mobile.core.LyricsResult
import io.github.sobakah.jewelcase.mobile.core.SongLyrics
import io.github.sobakah.jewelcase.mobile.core.lyricsWithGenres
import io.github.sobakah.jewelcase.mobile.core.readLyrics
import io.github.sobakah.jewelcase.mobile.core.romanizedSidecarName
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
import io.github.sobakah.jewelcase.mobile.playback.MediaIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A song's folder as far as lyrics go: its files, their text, the song's own lyrics. */
interface LyricsFolder {
    /** The files in [folderPath] (below the music folder, "" for its top): name → document URI. */
    fun list(folderPath: String): Map<String, String>

    fun readText(uri: String): String?

    /** The file's lyrics (Rust `read_lyrics`), with the sidecars' text. */
    fun readLyrics(
        uri: String,
        fileName: String,
        lrc: String?,
        romanized: String?,
        txt: String?,
        title: String?
    ): LyricsResult
}

/**
 * A library song's lyrics in Jewelcase's order (CONCEPT.md §5): `Song.lrc`, the tags, `Song.txt`,
 * with the romanization from `Song.ja-Latn.lrc` / `Song.romaji.lrc` (Rust picks it by name).
 */
fun libraryLyrics(folder: LyricsFolder, relativePath: String, documentUri: String, title: String?): LyricsResult {
    val folderPath = relativePath.substringBeforeLast('/', "")
    val name = relativePath.substringAfterLast('/')
    val stem = name.substringBeforeLast('.')
    val files = folder.list(folderPath)
    // Windows programs start a text file with a byte order mark; it isn't part of the first line.
    val text = { file: String? -> file?.let(files::get)?.let(folder::readText)?.removePrefix("\uFEFF") }
    return folder.readLyrics(
        documentUri,
        name,
        lrc = text("$stem.lrc"),
        romanized = text(romanizedSidecarName(name, files.keys.toList())),
        txt = text("$stem.txt"),
        title = title
    )
}

/** Which sidecars a library song has, `Song.lrc` and `Song.txt` (Details, as on the desktop). */
data class SidecarFiles(val lrc: Boolean, val txt: Boolean)

fun sidecarFiles(folder: LyricsFolder, relativePath: String): SidecarFiles {
    val stem = relativePath.substringAfterLast('/').substringBeforeLast('.')
    val files = folder.list(relativePath.substringBeforeLast('/', ""))
    return SidecarFiles(lrc = "$stem.lrc" in files, txt = "$stem.txt" in files)
}

/** The music folder through the Storage Access Framework (only reads). */
class SafLyricsFolder(private val resolver: ContentResolver, private val treeUri: Uri) : LyricsFolder {
    override fun list(folderPath: String): Map<String, String> {
        var folderId = DocumentsContract.getTreeDocumentId(treeUri)
        for (segment in folderPath.split('/').filter { it.isNotEmpty() }) {
            folderId = children(folderId).entries.firstOrNull { it.key == segment }?.value ?: return emptyMap()
        }
        return children(folderId).mapValues { (_, id) ->
            DocumentsContract.buildDocumentUriUsingTree(treeUri, id).toString()
        }
    }

    /** Name → document ID. */
    private fun children(folderId: String): Map<String, String> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderId)
        val found = mutableMapOf<String, String>()
        resolver.query(uri, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1) ?: continue
                    found[name] = cursor.getString(0)
                }
            }
        return found
    }

    override fun readText(uri: String): String? = runCatching {
        resolver.openInputStream(uri.toUri())?.use { it.readBytes().decodeToString() }
    }.getOrNull()

    override fun readLyrics(
        uri: String,
        fileName: String,
        lrc: String?,
        romanized: String?,
        txt: String?,
        title: String?
    ): LyricsResult = resolver.openFileDescriptor(uri.toUri(), "r")?.use {
        readLyrics(it.fd, fileName, lrc, romanized, txt, title)
    } ?: LyricsResult.NoLyrics
}

/** What the lyrics view needs to find a song's lyrics (from the player's state). */
data class LyricsRequest(
    val mediaId: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long
)

/**
 * The lyrics of the song that plays (DESIGN.md §8): a library song's from its file and sidecars,
 * a Spotify song's from LRCLIB. The last few are kept in memory.
 */
class LyricsFinder(
    private val folder: suspend () -> LyricsFolder?,
    private val track: suspend (Long) -> TrackEntity?,
    private val spotify: SpotifyLyrics,
    /** The romanization for lyrics without one ([autoRomanized]): a line, and how its Han reads. */
    private val romanize: (String, HanReading) -> String?,
    /** Romanizations made before; `null`: made each time. */
    private val kept: KeptRomanizations? = null,
    private val log: (String) -> Unit = {}
) {
    /**
     * Lyrics to show, whether their romanization is Android's ([autoRomanized]), and how their
     * Chinese reads ([chineseReading]; `null`: no choice to make).
     */
    data class Found(val result: LyricsResult, val autoRomanized: Boolean, val reading: HanReading? = null)

    private val recent = object : LinkedHashMap<String, LyricsResult>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsResult>?) = size > KEEP
    }

    /**
     * `null`: nothing to show yet and nothing known (LRCLIB not asked: off, or waiting).
     * [romanizeAutomatically]: the setting *Romanize Automatically*. [language]: the reading
     * chosen for the song ([songReading]).
     */
    suspend fun find(request: LyricsRequest, romanizeAutomatically: Boolean, language: String? = null): Found? {
        val found = lyrics(request) ?: return null
        if (!romanizeAutomatically || found !is LyricsResult.Lyrics) return Found(found, false)
        val lyrics = found.lyrics
        val reading = chineseReading(lyrics, language)
        // A choice left from before counts only where the menu shows.
        val chosen = language.takeIf { reading != null }
        val romanized = withContext(Dispatchers.Default) {
            val make = { it: SongLyrics ->
                autoRomanized(it, reading = { l -> songReading(l, chosen) }, romanize = romanize)
            }
            if (kept != null) kept.romanized(lyrics, chosen, make) else make(lyrics)
        } ?: return Found(found, false, reading)
        return Found(LyricsResult.Lyrics(romanized), true, reading)
    }

    /**
     * The key a song's chosen reading is kept by: a Spotify song's URI, a library song's
     * `file:` and its path in the music folder (as the desktop, whose paths are its own).
     */
    suspend fun songKey(request: LyricsRequest): String? = MediaIds.streamUri(request.mediaId)
        ?: MediaIds.parse(request.mediaId)?.let { parsed -> track(parsed.trackId)?.let { "file:${it.relativePath}" } }

    /** Settings cleared what's kept: the lyrics held in memory go too. */
    fun forgetKept() = synchronized(recent) { recent.clear() }

    /** A library song's sidecars; `null` without the folder, or when it can't be read. */
    suspend fun sidecars(entity: TrackEntity): SidecarFiles? {
        val source = folder() ?: return null
        return withContext(Dispatchers.IO) { readOrNull { sidecarFiles(source, entity.relativePath) } }
    }

    private suspend fun lyrics(request: LyricsRequest): LyricsResult? {
        synchronized(recent) { recent[request.mediaId] }?.let { return it }
        // Shown as no lyrics, but not kept: the file or the permission may come back.
        var unread = false
        val found = MediaIds.streamUri(request.mediaId)?.let { uri ->
            spotify.lyrics(uri, request.title, request.artist.orEmpty(), request.album, request.durationMs)
        } ?: MediaIds.parse(request.mediaId)?.let { parsed ->
            val entity = track(parsed.trackId) ?: return null
            val source = folder() ?: return null
            withContext(Dispatchers.IO) {
                val read = readOrNull {
                    libraryLyrics(source, entity.relativePath, entity.documentUri, entity.title)
                }
                when (read) {
                    // Cantopop reads as Cantonese (Jyutping).
                    is LyricsResult.Lyrics -> LyricsResult.Lyrics(lyricsWithGenres(read.lyrics, entity.genres))

                    else -> read.also { unread = it == null }
                }
            }
        } ?: return LyricsResult.NoLyrics.takeIf { unread }
        synchronized(recent) { recent[request.mediaId] = found }
        return found
    }

    /**
     * What [read] gives; `null` when the song's folder or file can't be read: deleted since the
     * scan, or without the folder's permission. What a provider throws then isn't only IOExceptions.
     */
    private fun <T> readOrNull(read: () -> T): T? = try {
        read()
    } catch (e: Exception) {
        log("lyrics can't be read: $e")
        null
    }

    private companion object {
        const val KEEP = 20
    }
}

/** The start times of synced lines (none for unsynced lyrics): where the seek bar ticks. */
fun lineTimes(lines: List<LyricLine>): List<Long> = lines.mapNotNull { it.timeMs?.toLong() }.distinct()

/** Whether moving from [fromMs] to [toMs], either way, passes a line's start ([lineTimes]). */
fun crossesLine(times: List<Long>, fromMs: Long, toMs: Long): Boolean {
    val low = minOf(fromMs, toMs)
    val high = maxOf(fromMs, toMs)
    return low != high && times.any { it > low && it <= high }
}

/** The line that is sung at [positionMs]: the last one that started; -1 before the first. */
fun activeLine(lines: List<LyricLine>, positionMs: Long): Int {
    var active = -1
    for ((index, line) in lines.withIndex()) {
        val time = line.timeMs?.toLong() ?: return -1
        if (time > positionMs) break
        active = index
    }
    return active
}
