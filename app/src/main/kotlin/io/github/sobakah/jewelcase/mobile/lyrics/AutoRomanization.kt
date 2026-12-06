package io.github.sobakah.jewelcase.mobile.lyrics

import android.icu.text.Transliterator
import io.github.sobakah.jewelcase.mobile.core.SongLyrics
import io.github.sobakah.jewelcase.mobile.core.isLatin
import io.github.sobakah.jewelcase.mobile.core.lyricsJapanese
import io.github.sobakah.jewelcase.mobile.core.romanizeCjk
import io.github.sobakah.jewelcase.mobile.library.db.AutoRomanizedEntity
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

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
 * The romanizer's version: raise it when [AndroidRomanizer] or the core's `romanize_cjk` writes
 * different lines, so what [KeptRomanizations] kept is made anew.
 */
const val ROMANIZER_VERSION = 1

/** Where [KeptRomanizations] keeps its lines (Room's `auto_romanized` in the app). */
interface RomanizationStore {
    suspend fun entry(key: String): AutoRomanizedEntity?

    suspend fun save(entry: AutoRomanizedEntity)
}

/**
 * [autoRomanized]'s answers, kept by the lyrics' lines (and [version]), so a song played again
 * isn't romanized again: kakasi and ICU take a while for a long song. What was found to need
 * nothing is kept too.
 */
class KeptRomanizations(
    private val store: RomanizationStore,
    private val version: Int = ROMANIZER_VERSION,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** As [autoRomanized]; [make] is it, called only for lyrics not kept. */
    suspend fun romanized(lyrics: SongLyrics, make: (SongLyrics) -> SongLyrics?): SongLyrics? {
        if (lyrics.dual) return null
        val key = key(lyrics)
        store.entry(key)?.let { kept ->
            val lines = kept.lines ?: return null
            apply(lyrics, lines)?.let { return it }
        }
        val made = make(lyrics)
        store.save(AutoRomanizedEntity(key, made?.let(::encode), clock()))
        return made
    }

    private fun key(lyrics: SongLyrics): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("$version\n".toByteArray())
        lyrics.lines.forEach { digest.update((it.primary + "\n").toByteArray()) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun encode(lyrics: SongLyrics): String =
        JSONArray().apply { lyrics.lines.forEach { put(it.secondary ?: JSONObject.NULL) } }.toString()

    /** The kept lines put back; `null` if they can't be read or don't fit. */
    private fun apply(lyrics: SongLyrics, json: String): SongLyrics? = try {
        val array = JSONArray(json)
        if (array.length() != lyrics.lines.size) {
            null
        } else {
            lyrics.copy(
                lines = lyrics.lines.mapIndexed { i, line ->
                    if (line.secondary != null || array.isNull(i)) line else line.copy(secondary = array.getString(i))
                },
                dual = true
            )
        }
    } catch (_: JSONException) {
        null
    }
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
