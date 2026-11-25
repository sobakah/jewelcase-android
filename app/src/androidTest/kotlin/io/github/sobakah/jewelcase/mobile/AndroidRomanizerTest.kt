package io.github.sobakah.jewelcase.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.lyrics.AndroidRomanizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The lyrics' romanization on the phone: Rust's kakasi and pinyin, then Android's ICU for Hangul (DESIGN.md §8). */
@RunWith(AndroidJUnit4::class)
class AndroidRomanizerTest {
    private val romanizer = AndroidRomanizer()

    @Test
    fun hangulLetterByLetter() {
        assertEquals("salanghae love", romanizer.romanize("사랑해 love", false))
        // ICU's hyphens between syllables go ("gyeong-gohaneunde").
        assertEquals("na hogsi molla gyeonggohaneunde", romanizer.romanize("나 혹시 몰라 경고하는데", false))
        assertEquals("gat-i - gayo", romanizer.romanize("같이 - 가요", false))
        assertNull(romanizer.romanize("Hello", false))
    }

    @Test
    fun kanjiAndHanziThroughTheCore() {
        assertEquals("yoru ni kakeru", romanizer.romanize("夜に駆ける", true))
        assertEquals("mitsuketayo", romanizer.romanize("見つけたよ", true))
        assertEquals("wǒ ài nǐ", romanizer.romanize("我爱你", false))
        // Kanji and Hangul in one line: each its own way.
        assertEquals("salang ai", romanizer.romanize("사랑 愛", true))
    }
}
