package io.github.sobakah.jewelcase.mobile.lyrics

import io.github.sobakah.jewelcase.mobile.core.LyricLine
import io.github.sobakah.jewelcase.mobile.core.LyricsResult
import org.junit.Assert.assertEquals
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
}
