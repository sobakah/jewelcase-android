package io.github.sobakah.jewelcase.mobile.lyrics

import io.github.sobakah.jewelcase.mobile.core.LyricLine
import io.github.sobakah.jewelcase.mobile.core.LyricsSource
import io.github.sobakah.jewelcase.mobile.core.SongLyrics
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
        ) {
            romanizer[it]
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
        assertNull(autoRomanized(lyrics("사랑해" to "saranghae", "또 만나" to null, dual = true)) { romanizer[it] })
        // Only Latin, or nothing the romanizer can do (kanji).
        assertNull(autoRomanized(lyrics("Hello" to null)) { romanizer[it] })
        assertNull(autoRomanized(lyrics("夜に駆ける" to null)) { null })
    }
}
