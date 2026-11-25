package io.github.sobakah.jewelcase.mobile.lyrics

import io.github.sobakah.jewelcase.mobile.core.LyricLine
import io.github.sobakah.jewelcase.mobile.core.LyricsSource
import io.github.sobakah.jewelcase.mobile.core.SongLyrics
import io.github.sobakah.jewelcase.mobile.core.lyricsJapanese
import io.github.sobakah.jewelcase.mobile.core.romanizeCjk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoRomanizationTest {
    private val romanizer = mapOf("사랑해" to "salanghae", "또 만나" to "tto manna")

    private fun lyrics(vararg lines: Pair<String, String?>, dual: Boolean = false) = SongLyrics(
        lines.mapIndexed { i, (primary, secondary) -> LyricLine((i * 1000).toULong(), primary, secondary) },
        synced = true,
        dual = dual,
        source = LyricsSource.ONLINE,
        language = null
    )

    @Test
    fun linesWithoutOneGetIt() {
        val result = autoRomanized(
            lyrics("사랑해" to null, "Hello" to null, "" to null, "夜に駆ける" to null, "또 만나" to null)
        ) { line, _ ->
            romanizer[line]
        }!!
        assertTrue(result.dual)
        assertEquals(
            listOf("salanghae", null, null, null, "tto manna"),
            result.lines.map { it.secondary }
        )
    }

    @Test
    fun lyricsWithARomanizationKeepTheirsAndNothingDoneIsNull() {
        // From the file or LRCLIB: any romanization wins, also over lines it left out.
        assertNull(
            autoRomanized(lyrics("사랑해" to "saranghae", "또 만나" to null, dual = true)) { line, _ -> romanizer[line] }
        )
        // Only Latin, or nothing the romanizer can do.
        assertNull(autoRomanized(lyrics("Hello" to null)) { line, _ -> romanizer[line] })
        assertNull(autoRomanized(lyrics("夜に駆ける" to null)) { _, _ -> null })
    }

    /** Whether Han reads as Japanese is the song's: a kanji-only line in a song with kana is Japanese. */
    @Test
    fun hanIsReadAsTheSongsLanguage() {
        val asked = mutableListOf<Pair<String, Boolean>>()
        autoRomanized(lyrics("東京" to null, "夜に駆ける" to null)) { line, japanese ->
            asked += line to japanese
            null
        }
        assertEquals(listOf("東京" to true, "夜に駆ける" to true), asked)
        asked.clear()
        autoRomanized(lyrics("我爱你" to null)) { line, japanese ->
            asked += line to japanese
            null
        }
        assertEquals(listOf("我爱你" to false), asked)
    }

    /** The Rust core through its bindings (kakasi, pinyin; `cjk.rs` has the cases). */
    @Test
    fun theCoreRomanizesKanjiAndHanzi() {
        assertEquals("yoru ni kakeru", romanizeCjk("夜に駆ける", true))
        assertEquals("wǒ ài nǐ", romanizeCjk("我爱你", false))
        assertNull(romanizeCjk("Hello", true))
        assertTrue(lyricsJapanese(listOf("東京", "夜に駆ける")))
    }
}
