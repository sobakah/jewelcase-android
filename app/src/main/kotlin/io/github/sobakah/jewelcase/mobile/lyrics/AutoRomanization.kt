package io.github.sobakah.jewelcase.mobile.lyrics

import android.icu.text.Transliterator
import io.github.sobakah.jewelcase.mobile.core.SongLyrics
import io.github.sobakah.jewelcase.mobile.core.isLatin

/**
 * Lyrics without a romanization get one line by line from [romanize] (DESIGN.md §8, the
 * owner's choice: Android's own transliteration). Lyrics that have any romanization (from the
 * file, or from LRCLIB's other versions) keep theirs; Latin lines need none; a line [romanize]
 * can't do (kanji) stays single. `null`: nothing changed.
 */
fun autoRomanized(lyrics: SongLyrics, romanize: (String) -> String?): SongLyrics? {
    if (lyrics.dual) return null
    var changed = false
    val lines = lyrics.lines.map { line ->
        if (line.secondary != null || line.primary.isBlank() || isLatin(line.primary)) return@map line
        val romanized = romanize(line.primary)?.trim()?.takeIf { it.isNotEmpty() && it != line.primary }
            ?: return@map line
        changed = true
        line.copy(secondary = romanized)
    }
    return if (changed) lyrics.copy(lines = lines, dual = true) else null
}

/**
 * Android's ICU transliteration for Korean and Japanese kana (`Hangul-Latin`, `Hiragana-Latin`,
 * `Katakana-Latin`). It spells letter by letter (사랑해 → salanghae, not lyrembed's
 * saranghae). Lines with Han characters are left: ICU would read kanji as Chinese pinyin.
 */
class AndroidRomanizer {
    private val transliterator by lazy { Transliterator.getInstance("Hangul-Latin; Hiragana-Latin; Katakana-Latin") }

    fun romanize(line: String): String? {
        if (line.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }) return null
        val romanized = transliterator.transliterate(line)
        // ICU separates ambiguous syllables with hyphens ("gyeong-go"); the line had none.
        return if ('-' in line) romanized else romanized.replace("-", "")
    }
}
