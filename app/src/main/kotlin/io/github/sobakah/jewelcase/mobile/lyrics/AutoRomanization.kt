package io.github.sobakah.jewelcase.mobile.lyrics

import android.icu.text.Transliterator
import io.github.sobakah.jewelcase.mobile.core.HanReading
import io.github.sobakah.jewelcase.mobile.core.SongLyrics
import io.github.sobakah.jewelcase.mobile.core.isLatin
import io.github.sobakah.jewelcase.mobile.core.lyricsHanReading
import io.github.sobakah.jewelcase.mobile.core.romanizeCjk
import io.github.sobakah.jewelcase.mobile.library.db.AutoRomanizedEntity
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Lyrics without a romanization get one line by line from [romanize] (DESIGN.md §8): Japanese
 * and Chinese through the Rust core (kakasi; pinyin, or Jyutping for Cantonese), Korean through
 * Android's transliteration. [romanize] is told how the song's Han reads ([reading]: Japanese
 * with kana, Cantonese with colloquial Cantonese characters, else by the language tag).
 * Lyrics that have any romanization (from the file, or from LRCLIB's other versions) keep
 * theirs; Latin lines need none; a line [romanize] can't do stays single. `null`: nothing
 * changed.
 */
fun autoRomanized(
    lyrics: SongLyrics,
    reading: (SongLyrics) -> HanReading = ::lyricsHanReading,
    romanize: (String, HanReading) -> String?
): SongLyrics? {
    if (lyrics.dual) return null
    var changed = false
    val han = reading(lyrics)
    val lines = lyrics.lines.map { line ->
        if (line.secondary != null || line.primary.isBlank() || isLatin(line.primary)) return@map line
        val romanized = romanize(line.primary, han)?.trim()?.takeIf { it.isNotEmpty() && it != line.primary }
            ?: return@map line
        changed = true
        line.copy(secondary = romanized)
    }
    return if (changed) lyrics.copy(lines = lines, dual = true) else null
}

/**
 * How Chinese lyrics' Han reads, for the reading menu over the lyrics (Mandarin or Cantonese, as
 * the desktop's), with the reading [chosen] for the song ([songReading]): only for lyrics with
 * Han and no kana that get [autoRomanized] (not those with a romanization of their own), not
 * for Korean lyrics with a few Hanja (more Hangul than Han), nor for Han read as Japanese (a
 * Japanese language tag); `null` otherwise.
 */
fun chineseReading(
    lyrics: SongLyrics,
    chosen: String? = null,
    reading: (SongLyrics) -> HanReading = ::lyricsHanReading
): HanReading? {
    if (lyrics.dual) return null
    val counts = mutableMapOf<Character.UnicodeScript, Int>()
    lyrics.lines.forEach { line ->
        line.primary.codePoints().forEach { counts.merge(Character.UnicodeScript.of(it), 1, Int::plus) }
    }
    val han = counts[Character.UnicodeScript.HAN] ?: 0
    val kana = Character.UnicodeScript.HIRAGANA in counts || Character.UnicodeScript.KATAKANA in counts
    if (han == 0 || kana || (counts[Character.UnicodeScript.HANGUL] ?: 0) > han) return null
    return songReading(lyrics, chosen, reading).takeIf { it != HanReading.JAPANESE }
}

/**
 * How the lyrics' Han reads with the reading [chosen] for the song ("zh" Mandarin, "yue"
 * Cantonese; `null`: by themselves, [reading]). The choice wins over the language tag, the
 * genres and colloquial Cantonese characters; lyrics read as Japanese stay Japanese.
 */
fun songReading(
    lyrics: SongLyrics,
    chosen: String?,
    reading: (SongLyrics) -> HanReading = ::lyricsHanReading
): HanReading {
    val automatic = reading(lyrics)
    if (automatic == HanReading.JAPANESE) return automatic
    return when (chosen) {
        "zh" -> HanReading.MANDARIN
        "yue" -> HanReading.CANTONESE
        else -> automatic
    }
}

/**
 * The romanizer's version: raise it when [AndroidRomanizer] or the core's `romanize_cjk` writes
 * different lines, so what [KeptRomanizations] kept is made anew.
 */
const val ROMANIZER_VERSION = 2

/** Where [KeptRomanizations] keeps its lines (Room's `auto_romanized` in the app). */
interface RomanizationStore {
    suspend fun romanized(key: String): AutoRomanizedEntity?

    suspend fun saveRomanized(romanized: AutoRomanizedEntity)
}

/**
 * [autoRomanized]'s answers, kept by the lyrics' lines and language tag (which may make them
 * Cantonese), the reading chosen for the song, and [version], so a song played again
 * isn't romanized again: kakasi and ICU take a while for a long song. What was found to need
 * nothing is kept too.
 */
class KeptRomanizations(
    private val store: RomanizationStore,
    private val version: Int = ROMANIZER_VERSION,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /**
     * As [autoRomanized]; [make] is it, called only for lyrics not kept. [chosen]: the reading
     * chosen for the song ([songReading]), kept apart from the lyrics' own.
     */
    suspend fun romanized(lyrics: SongLyrics, chosen: String? = null, make: (SongLyrics) -> SongLyrics?): SongLyrics? {
        if (lyrics.dual) return null
        val key = key(lyrics, chosen)
        store.romanized(key)?.let { kept ->
            val lines = kept.lines ?: return null
            apply(lyrics, lines)?.let { return it }
        }
        val made = make(lyrics)
        store.saveRomanized(AutoRomanizedEntity(key, made?.let(::encode), clock()))
        return made
    }

    private fun key(lyrics: SongLyrics, chosen: String?): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("$version\n".toByteArray())
        // Since version 2: the language tag (or the genre's "yue") can change the reading.
        digest.update("${lyrics.language.orEmpty()}\n".toByteArray())
        // A reading chosen by hand; none leaves the key as it was before choices.
        chosen?.let { digest.update("chosen:$it\n".toByteArray()) }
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
 * desktop's lyrembed, and pinyin for Mandarin, the owner's choice of 2026-11-25; Jyutping for
 * Cantonese, 2026-12-07), then Hangul
 * through Android's ICU transliteration (`Hangul-Latin`; the owner: Korean works well so). ICU
 * spells letter by letter (사랑해 → salanghae, not lyrembed's saranghae).
 */
class AndroidRomanizer {
    private val transliterator by lazy { Transliterator.getInstance("Hangul-Latin; Hiragana-Latin; Katakana-Latin") }

    fun romanize(line: String, reading: HanReading): String? {
        val text = romanizeCjk(line, reading) ?: line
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
