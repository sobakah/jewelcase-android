package io.github.sobakah.jewelcase.mobile.lyrics

import io.github.sobakah.jewelcase.mobile.core.LyricLine
import io.github.sobakah.jewelcase.mobile.core.LyricsResult
import io.github.sobakah.jewelcase.mobile.library.db.OnlineLyricsEntity
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
import io.github.sobakah.jewelcase.mobile.playback.MediaIds
import java.io.FileNotFoundException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SongLyricsTest {
    /** A folder of names; each file's text is its name, and readLyrics records what it got. */
    private class Folder(private val files: Map<String, List<String>>) : LyricsFolder {
        var got: List<String?>? = null

        override fun list(folderPath: String) = files[folderPath].orEmpty().associateWith { "doc:$folderPath/$it" }

        override fun readText(uri: String) = "text of ${uri.substringAfterLast('/')}"

        override fun readLyrics(
            uri: String,
            fileName: String,
            lrc: String?,
            romanized: String?,
            txt: String?,
            title: String?
        ): LyricsResult {
            got = listOf(uri, fileName, lrc, romanized, txt, title)
            return LyricsResult.NoLyrics
        }
    }

    private val song = TrackEntity(
        id = 1, relativePath = "Song.mp3", documentUri = "doc:/Song.mp3", lastModified = 1, size = 1, added = 1,
        coverKey = null, title = "Song", artist = null, album = null, albumArtist = null, albumArtists = emptyList(),
        albumArtistSort = null, disc = null, number = null, year = null, genres = emptyList(), mbAlbumId = null,
        mbReleaseGroupId = null, mbAlbumArtistIds = emptyList(), releaseComment = null, releaseType = null,
        compilation = false, isrc = null, barcode = null, gainTrackDb = null, gainAlbumDb = null, peakTrack = null,
        peakAlbum = null, hasLyrics = false, lyricsSynced = false, hasCover = false, durationMs = 1_000,
        format = "MP3", bitrate = null, sampleRate = null, bitDepth = null, channels = null
    )

    private val noSpotify = SpotifyLyrics(
        Lrclib("test", "http://127.0.0.1:1"),
        object : OnlineLyricsStore {
            override suspend fun get(uri: String) = null

            override suspend fun put(lyrics: OnlineLyricsEntity) = Unit
        },
        enabled = { false }
    )

    @Test
    fun theSongsOwnSidecarsFromItsFolder() {
        val folder = Folder(
            mapOf(
                "A/B" to listOf(
                    "01 Song.flac",
                    "01 Song.lrc",
                    "01 Song.ja-Latn.lrc",
                    "01 Song.txt",
                    "02 Other.lrc",
                    "01 Song (Live).romaji.lrc"
                )
            )
        )
        libraryLyrics(folder, "A/B/01 Song.flac", "doc:A/B/01 Song.flac", "Song")
        assertEquals(
            listOf(
                "doc:A/B/01 Song.flac",
                "01 Song.flac",
                "text of 01 Song.lrc",
                "text of 01 Song.ja-Latn.lrc",
                "text of 01 Song.txt",
                "Song"
            ),
            folder.got
        )
    }

    @Test
    fun noSidecarsAndASongAtTheTop() {
        val folder = Folder(mapOf("" to listOf("Song.mp3", "Other.lrc")))
        libraryLyrics(folder, "Song.mp3", "doc:/Song.mp3", null)
        assertEquals(listOf("doc:/Song.mp3", "Song.mp3", null, null, null, null), folder.got)
    }

    @Test
    fun theSidecarsDetailsShowsAreTheSongsOwn() {
        val folder = Folder(mapOf("A/B" to listOf("01 Song.flac", "01 Song.lrc", "02 Other.txt")))
        assertEquals(SidecarFiles(lrc = true, txt = false), sidecarFiles(folder, "A/B/01 Song.flac"))
        assertEquals(SidecarFiles(lrc = false, txt = true), sidecarFiles(folder, "A/B/02 Other.mp3"))
        assertEquals(SidecarFiles(lrc = false, txt = false), sidecarFiles(folder, "Top.mp3"))
    }

    @Test
    fun theLineBeingSung() {
        val lines = listOf(1_000L, 3_000L, 3_000L, 8_000L).map { LyricLine(it.toULong(), "x", null) }
        assertEquals(-1, activeLine(lines, 999))
        assertEquals(0, activeLine(lines, 1_000))
        // Two lines at one time: the later one (the earlier is passed at once).
        assertEquals(2, activeLine(lines, 5_000))
        assertEquals(3, activeLine(lines, 60_000))
        assertEquals(-1, activeLine(listOf(LyricLine(null, "plain", null)), 5_000))
    }

    @Test
    fun theSeekBarTicksWhereALineStarts() {
        val lines = listOf(1_000L, 3_000L, 3_000L, 8_000L).map { LyricLine(it.toULong(), "x", null) }
        val times = lineTimes(lines)
        assertEquals(listOf(1_000L, 3_000L, 8_000L), times)
        assertEquals(true, crossesLine(times, 2_500, 3_000))
        assertEquals(true, crossesLine(times, 9_000, 7_000))
        assertEquals(false, crossesLine(times, 3_000, 7_999))
        assertEquals(false, crossesLine(times, 3_000, 3_000))
        assertEquals(emptyList<Long>(), lineTimes(listOf(LyricLine(null, "plain", null))))
    }

    /** The song's file was deleted since the scan, or the folder's permission is gone. */
    @Test
    fun aFileThatCantBeReadShowsNoLyricsAndIsTriedAgain() = runBlocking {
        val readable = Folder(mapOf("" to listOf("Song.mp3", "Song.lrc")))
        var failure: Exception? = FileNotFoundException("gone")
        val folder = object : LyricsFolder by readable {
            override fun list(folderPath: String) = failure?.let { throw it } ?: readable.list(folderPath)
        }
        val finder = LyricsFinder({ folder }, { song }, noSpotify, { _, _ -> null })
        val request = LyricsRequest(MediaIds.track(1, "album:x"), "Song", null, null, 1_000)

        assertEquals(LyricsResult.NoLyrics, finder.find(request, false)?.result)
        assertNull(finder.sidecars(song))
        failure = SecurityException("no permission")
        assertEquals(LyricsResult.NoLyrics, finder.find(request, false)?.result)
        assertNull("nothing read yet", readable.got)

        failure = null
        finder.find(request, false)
        assertEquals("read again once it can be", "text of Song.lrc", readable.got?.get(2))
        assertEquals(SidecarFiles(lrc = true, txt = false), finder.sidecars(song))
    }

    @Test
    fun aSidecarAddedWhileTheAppRunsShowsAtOnce() = runBlocking {
        val files = mutableListOf("Song.mp3")
        val folder = Folder(mapOf("" to files))
        val finder = LyricsFinder({ folder }, { song }, noSpotify, { _, _ -> null })
        val request = LyricsRequest(MediaIds.track(1, "album:x"), "Song", null, null, 1_000)
        finder.find(request, false)
        assertNull(folder.got?.get(2))
        files += "Song.lrc"
        finder.find(request, false)
        assertEquals("text of Song.lrc", folder.got?.get(2))
    }

    @Test
    fun aByteOrderMarkIsntPartOfTheLyrics() {
        val names = Folder(mapOf("" to listOf("Song.mp3", "Song.lrc")))
        val folder = object : LyricsFolder by names {
            override fun readText(uri: String) = "\uFEFF[00:01.00]First line"
        }
        libraryLyrics(folder, "Song.mp3", "doc:/Song.mp3", null)
        assertEquals("[00:01.00]First line", names.got?.get(2))
    }
}
