package io.github.sobakah.jewelcase.mobile.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** *Recent Searches*, as Jewelcase keeps them. */
class RecentSearchesTest {
    @Test
    fun newestFirstOnceAtMostFiveAndNotTooShort() {
        var recent = emptyList<String>()
        listOf("ive", "exo", "  Growl ", "a", "bts", "txt", "IVE", "aespa").forEach {
            recent = withRecentSearch(recent, it)
        }
        assertEquals(listOf("aespa", "IVE", "txt", "bts", "Growl"), recent)
        // One kana or Hangul syllable is too short too; two are enough.
        assertEquals(recent, withRecentSearch(recent, "愛"))
        assertEquals("사랑", withRecentSearch(recent, "사랑").first())
    }
}
