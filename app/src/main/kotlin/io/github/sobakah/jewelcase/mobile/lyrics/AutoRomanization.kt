package io.github.sobakah.jewelcase.mobile.lyrics

import android.icu.text.Transliterator
import io.github.sobakah.jewelcase.mobile.core.SongLyrics
import io.github.sobakah.jewelcase.mobile.core.isLatin
import io.github.sobakah.jewelcase.mobile.core.lyricsJapanese
import io.github.sobakah.jewelcase.mobile.core.romanizeCjk

/**
 * Lyrics without a romanization get one line by line from [romanize] (DESIGN.md §8): Japanese
 * and Chinese through the Rust core (kakasi, pinyin), Korean through Android's transliteration.
 * [romanize] is told whether the song's Han reads as Japanese ([japanese]: it has kana).
 * Lyrics that have any romanization (from the file, or from LRCLIB's other versions) keep
 * theirs; Latin lines need none; a line [romanize] can't do stays single. `null`: nothing
 * changed.
 */
fun autoRomanized(
    lyrics: SongLyrics,
    japanese: (List<String>) -> Boolean = ::lyricsJapanese,
    romanize: (String, Boolean) -> String?
): SongLyrics? {
    if (lyrics.dual) return null
    var changed = false
    val readAsJapanese = japanese(lyrics.lines.map { it.primary })
    val lines = lyrics.lines.map { line ->
        if (line.secondary != null || line.primary.isBlank() || isLatin(line.primary)) return@map line
        val romanized = romanize(line.primary, readAsJapanese)?.trim()?.takeIf { it.isNotEmpty() && it != line.primary }
            ?: return@map line
        changed = true
        line.copy(secondary = romanized)
    }
    return if (changed) lyrics.copy(lines = lines, dual = true) else null
}

/**
 * Romanizes a lyrics line: kana and Han through the Rust core ([romanizeCjk]: kakasi, as the
 * desktop's lyrembed, and pinyin for Chinese; the owner's choice of 2026-11-25), then Hangul
 * through Android's ICU transliteration (`Hangul-Latin`; the owner: Korean works well so). ICU
 * spells letter by letter (사랑해 → salanghae, not lyrembed's saranghae).
 */
class AndroidRomanizer {
    private val transliterator by lazy { Transliterator.getInstance("Hangul-Latin; Hiragana-Latin; Katakana-Latin") }

    fun romanize(line: String, japanese: Boolean): String? {
        val text = romanizeCjk(line, japanese) ?: line
        if (!text.codePoints().anyMatch(::needsIcu)) return text.takeIf { it != line }
        val romanized = transliterator.transliterate(text)
        // ICU separates ambiguous syllables with hyphens ("gyeong-go"); the line had none.
        return (if ('-' in line) romanized else romanized.replace("-", "")).takeIf { it != line }
    }

    private fun needsIcu(c: Int) = Character.UnicodeScript.of(c).let {
        it == Character.UnicodeScript.HANGUL || it == Character.UnicodeScript.HIRAGANA ||
            it == Character.UnicodeScript.KATAKANA
    }
}
