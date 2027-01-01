package io.github.sobakah.jewelcase.mobile.library

import java.io.StringReader
import java.net.URI
import java.net.URLDecoder
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

/**
 * Playlist files, M3U/M3U8 and XSPF, as Jewelcase reads and writes them (its
 * `core/src/playlist_files.rs`), for a phone that knows its songs only by their path below the
 * music folder:
 * - written paths are relative to the music folder (`RM/Indigo/01 Yun.flac`), so a file saved
 *   there works in other players, and Jewelcase reads them relative to the playlist's folder;
 * - XSPF also gives a Spotify song's URI as `<identifier>` (Jewelcase passes over it), and a
 *   song without a file its title, artist, album and length; M3U8 lists files only;
 * - read locations are whatever the file says (Jewelcase's absolute paths, `file://` URIs,
 *   relative paths): [matchPath] finds the library file whose path they end with.
 */
object PlaylistFiles {
    data class Entry(
        /** A path or `file://` URI, as written; `/`-separated after reading. */
        val location: String? = null,
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val durationMs: Long? = null,
        val spotifyUri: String? = null
    )

    enum class Format(val extension: String, val mimeType: String) {
        M3u8("m3u8", "audio/x-mpegurl"),
        Xspf("xspf", "application/xspf+xml")
    }

    /** A playlist file's text: UTF-8, else Windows-1252, which M3U files of older Windows programs are in. */
    fun decode(bytes: ByteArray): String = try {
        bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        String(bytes, charset("windows-1252"))
    }

    /** A playlist file's name (the XSPF title, else [fileName] without its extension) and entries. */
    fun read(text: String, fileName: String): Pair<String, List<Entry>> {
        val name = fileName.substringBeforeLast('.').ifEmpty { fileName }
        val xml =
            fileName.endsWith(".xspf", ignoreCase = true) ||
                text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("<")
        if (!xml) return name to parseM3u(text)
        val (title, entries) = parseXspf(text)
        return (title ?: name) to entries
    }

    /** `#EXTINF:<seconds>,<artist> - <title>` before each location; other `#` lines are passed over. */
    fun parseM3u(text: String): List<Entry> {
        val entries = mutableListOf<Entry>()
        var pending = Entry()
        for (raw in text.lineSequence()) {
            val line = raw.trim().trimStart('\uFEFF')
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF:")) {
                val info = line.removePrefix("#EXTINF:")
                val duration = info.substringBefore(',').trim().toDoubleOrNull()?.takeIf { it > 0 }
                val label = if (',' in info) info.substringAfter(',') else ""
                val artist = label.substringBefore(" - ", "").takeIf { " - " in label }
                pending = pending.copy(
                    durationMs = duration?.let { (it * 1000).toLong() },
                    artist = artist?.trim()?.ifEmpty { null },
                    title = (if (artist != null) label.substringAfter(" - ") else label).trim().ifEmpty { null }
                )
                continue
            }
            if (line.startsWith("#")) continue
            entries += pending.copy(location = localPath(line, uri = false))
            pending = Entry()
        }
        // A location that isn't a file (a stream's URL) still has its title to be found by.
        return entries.filter { it.location != null || it.title != null }
    }

    /** XSPF version 1: its title and tracks (location, identifier, title, creator, album, duration). */
    fun parseXspf(text: String): Pair<String?, List<Entry>> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            // The JDK's parser takes this; Android's knows only two features and refuses the rest
            // (and reads no external entities anyway).
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(text)))
        val root = doc.documentElement
        fun Element.child(tag: String): String? {
            val nodes = childNodes
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                if (node is Element && node.tagName.substringAfter(':') == tag) {
                    return node.textContent.trim().ifEmpty { null }
                }
            }
            return null
        }
        fun Element.children(tag: String): List<String> {
            val nodes = childNodes
            return (0 until nodes.length).mapNotNull { i ->
                (nodes.item(i) as? Element)?.takeIf { it.tagName.substringAfter(':') == tag }?.textContent?.trim()
            }
        }
        val tracks = root.getElementsByTagName("track")
        val entries = (0 until tracks.length).map { i ->
            val track = tracks.item(i) as Element
            Entry(
                location = track.children("location").firstNotNullOfOrNull { localPath(it, uri = true) },
                title = track.child("title"),
                artist = track.child("creator"),
                album = track.child("album"),
                durationMs = track.child("duration")?.toLongOrNull(),
                spotifyUri = track.children("identifier").firstOrNull { it.startsWith("spotify:track:") }
            )
        }
        return root.child("title") to entries
    }

    /** M3U8 with `#EXTINF` lines: the entries with a location (files), others left out. */
    fun writeM3u8(entries: List<Entry>): String = buildString {
        append("#EXTM3U\n")
        for (entry in entries) {
            val location = entry.location ?: continue
            val seconds = entry.durationMs?.let { it / 1000 } ?: -1
            val label = when {
                entry.artist != null && entry.title != null -> "${entry.artist} - ${entry.title}"
                else -> entry.title.orEmpty()
            }
            append("#EXTINF:$seconds,$label\n$location\n")
        }
    }

    /** XSPF version 1: every entry, a file as a relative URI, a Spotify song by its identifier. */
    fun writeXspf(name: String, entries: List<Entry>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<playlist version=\"1\" xmlns=\"http://xspf.org/ns/0/\">\n")
        append("  <title>${escape(name)}</title>\n  <trackList>\n")
        for (entry in entries) {
            append("    <track>\n")
            entry.location?.let { append("      <location>${escape(uriReference(it))}</location>\n") }
            entry.spotifyUri?.let { append("      <identifier>${escape(it)}</identifier>\n") }
            entry.title?.let { append("      <title>${escape(it)}</title>\n") }
            entry.artist?.let { append("      <creator>${escape(it)}</creator>\n") }
            entry.album?.let { append("      <album>${escape(it)}</album>\n") }
            entry.durationMs?.let { append("      <duration>$it</duration>\n") }
            append("    </track>\n")
        }
        append("  </trackList>\n</playlist>\n")
    }

    /**
     * The library file whose path below the music folder [location] ends with (on a folder
     * boundary; the longest such path), from [ids] (by path); null: none.
     */
    fun matchPath(location: String, ids: Map<String, Long>): Long? =
        generateSequence(location.trimStart('/')) { it.substringAfter('/', "").ifEmpty { null } }
            .firstNotNullOfOrNull(ids::get)

    /**
     * A location as a `/`-separated path: `file://` URIs and (XSPF) relative URI references
     * decoded, Windows separators turned; remote URLs and other schemes give null.
     */
    private fun localPath(location: String, uri: Boolean): String? {
        val text = location.trim()
        if (text.isEmpty()) return null
        val scheme = Regex("^([A-Za-z][A-Za-z0-9+.-]+):").find(text)?.groupValues?.get(1)?.lowercase()
        val path = when {
            // Also one written unencoded (file:///C:/Music/My Song.flac).
            scheme == "file" -> runCatching { URI(text).path }.getOrNull()
                ?: text.removePrefix(text.substring(0, 5)).replace(Regex("^//[^/]*"), "")

            // Remote; anything else with a colon is a path (a drive letter, "AC:DC/…").
            scheme in REMOTE_SCHEMES -> return null

            uri -> runCatching { URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text)

            else -> text
        } ?: return null
        return path.replace('\\', '/').ifEmpty { null }
    }

    /** A relative path as a URI reference, as Jewelcase's `file_uri`: RFC 3986's unreserved and `/` kept, the rest UTF-8 percent-encoded. */
    private fun uriReference(path: String): String = buildString {
        for (byte in path.toByteArray(Charsets.UTF_8)) {
            val c = byte.toInt() and 0xFF
            if ((c < 0x80 && c.toChar().isLetterOrDigit()) || c.toChar() in "-._~/") {
                append(c.toChar())
            } else {
                append('%').append("%02X".format(c))
            }
        }
    }

    private val REMOTE_SCHEMES = setOf(
        "http", "https", "ftp", "sftp", "smb", "rtsp", "rtmp", "mms", "spotify", "content", "data"
    )

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;")
}
