package io.github.sobakah.jewelcase.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.lyrics.AndroidRomanizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Android's ICU transliteration as the lyrics use it (letter by letter, DESIGN.md §8). */
@RunWith(AndroidJUnit4::class)
class AndroidRomanizerTest {
    private val romanizer = AndroidRomanizer()

    @Test
    fun hangulAndKanaLetterByLetter() {
        assertEquals("salanghae love", romanizer.romanize("사랑해 love"))
        // ICU's hyphens between syllables go ("gyeong-gohaneunde").
        assertEquals("na hogsi molla gyeonggohaneunde", romanizer.romanize("나 혹시 몰라 경고하는데"))
        assertEquals("matane katakana", romanizer.romanize("またね カタカナ"))
    }

    @Test
    fun kanjiAreLeftAndTheLinesOwnHyphensStay() {
        assertNull(romanizer.romanize("夜に駆ける"))
        assertEquals("gat-i - gayo", romanizer.romanize("같이 - 가요"))
    }
}
