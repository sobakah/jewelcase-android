package io.github.sobakah.jewelcase.mobile.lyrics

import io.github.sobakah.jewelcase.mobile.core.HanReading
import io.github.sobakah.jewelcase.mobile.core.LyricLine
import io.github.sobakah.jewelcase.mobile.core.LyricsSource
import io.github.sobakah.jewelcase.mobile.core.SongLyrics
import io.github.sobakah.jewelcase.mobile.core.lyricsHanReading
import io.github.sobakah.jewelcase.mobile.core.lyricsWithGenres
import io.github.sobakah.jewelcase.mobile.core.romanizeCjk
import io.github.sobakah.jewelcase.mobile.library.db.AutoRomanizedEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoRomanizationTest {
    private val romanizer = mapOf("사랑해" to "salanghae", "또 만나" to "tto manna")

    private fun lyrics(vararg lines: Pair<String, String?>, dual: Boolean = false, language: String? = null) =
        SongLyrics(
            lines.mapIndexed { i, (primary, secondary) -> LyricLine((i * 1000).toULong(), primary, secondary) },
            synced = true,
            dual = dual,
            source = LyricsSource.ONLINE,
            language = language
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

    /** How Han reads is the song's: a kanji-only line in a song with kana is Japanese. */
    @Test
    fun hanIsReadAsTheSongsLanguage() {
        val asked = mutableListOf<Pair<String, HanReading>>()
        val ask = { song: SongLyrics ->
            asked.clear()
            autoRomanized(song) { line, reading ->
                asked += line to reading
                null
            }
            asked.toList()
        }
        assertEquals(
            listOf("東京" to HanReading.JAPANESE, "夜に駆ける" to HanReading.JAPANESE),
            ask(lyrics("東京" to null, "夜に駆ける" to null))
        )
        assertEquals(listOf("我爱你" to HanReading.MANDARIN), ask(lyrics("我爱你" to null)))
        assertEquals(listOf("我愛你" to HanReading.CANTONESE), ask(lyrics("我愛你" to null, language = "yue")))
    }

    /** A Cantopop genre makes lyrics without a more precise tag Cantonese. */
    @Test
    fun cantopopGenresReadAsCantonese() {
        val song = lyrics("我愛你" to null)
        assertEquals("yue", lyricsWithGenres(song, listOf("Pop", "Cantopop")).language)
        assertNull(lyricsWithGenres(song, listOf("Mandopop")).language)
        assertEquals("cmn", lyricsWithGenres(song.copy(language = "cmn"), listOf("Cantopop")).language)
        assertEquals(HanReading.CANTONESE, lyricsHanReading(lyricsWithGenres(song, listOf("HK-Pop"))))
    }

    /** The Rust core through its bindings (kakasi, pinyin; `cjk.rs` has the cases). */
    @Test
    fun theCoreRomanizesKanjiAndHanzi() {
        assertEquals("yoru ni kakeru", romanizeCjk("夜に駆ける", HanReading.JAPANESE))
        assertEquals("wǒ ài nǐ", romanizeCjk("我爱你", HanReading.MANDARIN))
        assertEquals("ngo5 oi3 nei5", romanizeCjk("我愛你", HanReading.CANTONESE))
        assertNull(romanizeCjk("Hello", HanReading.JAPANESE))
        assertEquals(HanReading.JAPANESE, lyricsHanReading(lyrics("東京" to null, "夜に駆ける" to null)))
        assertEquals(HanReading.CANTONESE, lyricsHanReading(lyrics("我哋一齊" to null, "佢唔知" to null)))
    }

    private class MemoryRomanizations : RomanizationStore {
        val entries = mutableMapOf<String, AutoRomanizedEntity>()

        override suspend fun entry(key: String) = entries[key]

        override suspend fun save(entry: AutoRomanizedEntity) {
            entries[entry.key] = entry
        }
    }

    @Test
    fun romanizationsAreKeptAndMadeAgainForANewRomanizer() = runBlocking {
        val store = MemoryRomanizations()
        var made = 0
        val make = { l: SongLyrics ->
            made++
            autoRomanized(l) { line, _ -> romanizer[line] }
        }
        val song = lyrics("사랑해" to null, "Hello" to null, "또 만나" to null)
        val kept = KeptRomanizations(store)
        val first = kept.romanized(song, null, make)
        assertEquals(first, KeptRomanizations(store).romanized(song, null, make))
        assertEquals(1, made)
        assertEquals(listOf("salanghae", null, "tto manna"), first?.lines?.map { it.secondary })

        // Nothing to romanize is kept too; lyrics with their own are left alone.
        assertNull(kept.romanized(lyrics("Hello" to null), null, make))
        assertNull(kept.romanized(lyrics("Hello" to null), null, make))
        assertNull(kept.romanized(lyrics("사랑해" to "saranghae", dual = true), null, make))
        assertEquals(2, made)

        // Another language tag: made anew (it can make Chinese Cantonese).
        kept.romanized(song.copy(language = "yue"), null, make)
        assertEquals(3, made)

        // Another romanizer: made anew; a damaged entry too.
        KeptRomanizations(store, version = ROMANIZER_VERSION + 1).romanized(song, null, make)
        assertEquals(4, made)
        store.entries.replaceAll { _, e -> e.copy(lines = e.lines?.let { "[" }) }
        assertEquals(first, kept.romanized(song, null, make))
        assertEquals(5, made)
    }

    @Test
    fun theReadingMenuIsForChineseThePhoneRomanizes() {
        // Chinese without kana: Mandarin by itself, Cantonese once chosen, Mandarin again.
        val chinese = lyrics("我愛你" to null, "夢中人" to null)
        assertEquals(HanReading.MANDARIN, chineseReading(chinese))
        assertEquals(HanReading.CANTONESE, chineseReading(chinese, "yue"))
        // The choice comes before a Cantopop genre's hint.
        val cantopop = lyricsWithGenres(chinese, listOf("Cantopop"))
        assertEquals(HanReading.CANTONESE, chineseReading(cantopop))
        assertEquals(HanReading.MANDARIN, chineseReading(cantopop, "zh"))
        assertEquals(HanReading.CANTONESE, chineseReading(cantopop, null))
        // Japanese, Korean, and lyrics with their own romanization: no menu.
        assertNull(chineseReading(lyrics("東京" to null, "夜に駆ける" to null)))
        assertNull(chineseReading(lyrics("사랑해" to null)))
        assertNull(chineseReading(lyrics("我愛你" to "wo ai ni", dual = true)))
    }

    @Test
    fun aChosenReadingIsRomanizedAndKeptApart() = runBlocking {
        val store = object : RomanizationStore {
            val entries = mutableMapOf<String, AutoRomanizedEntity>()

            override suspend fun entry(key: String) = entries[key]

            override suspend fun save(entry: AutoRomanizedEntity) {
                entries[entry.key] = entry
            }
        }
        val kept = KeptRomanizations(store, clock = { 1L })
        val chinese = lyrics("我愛你" to null)
        val make = { chosen: String? ->
            { it: SongLyrics ->
                autoRomanized(it, { l -> songReading(l, chosen) }) { line, han -> romanizeCjk(line, han) }
            }
        }
        val mandarin = kept.romanized(chinese, null, make(null))!!
        val cantonese = kept.romanized(chinese, "yue", make("yue"))!!
        assertEquals("ngo5 oi3 nei5", cantonese.lines.single().secondary)
        assertTrue(mandarin.lines.single().secondary != cantonese.lines.single().secondary)
        assertEquals(2, store.entries.size)
    }

    /** Kanji-only lyrics tagged Japanese are romanized by kakasi: no Mandarin menu over them. */
    @Test
    fun kanjiOnlyJapaneseLyricsGetNoMenu() {
        val japanese = lyrics("東京駅" to null, "桜色" to null, language = "ja")
        assertEquals(HanReading.JAPANESE, lyricsHanReading(japanese))
        assertNull(chineseReading(japanese))
        // Not with a choice left from before either, and the reading stays Japanese.
        assertNull(chineseReading(japanese, "zh"))
        assertEquals(HanReading.JAPANESE, songReading(japanese, "zh"))
    }

    /** Korean lyrics with a few Hanja aren't Chinese; Chinese with a Korean word still is. */
    @Test
    fun koreanLyricsWithHanjaGetNoMenu() {
        assertNull(chineseReading(lyrics("사랑 (愛)" to null, "너를 기다려" to null)))
        assertEquals(HanReading.MANDARIN, chineseReading(lyrics("我愛你" to null, "我想你 사랑" to null)))
    }

    /** A chosen Mandarin wins over colloquial Cantonese characters, which read as Cantonese by themselves. */
    @Test
    fun aChosenReadingWinsOverColloquialCantonese() {
        val colloquial = lyrics("我哋一齊" to null, "佢唔知" to null, language = "zh")
        assertEquals(HanReading.CANTONESE, chineseReading(colloquial))
        assertEquals(HanReading.MANDARIN, chineseReading(colloquial, "zh"))
        val asked = mutableListOf<HanReading>()
        autoRomanized(colloquial, { songReading(it, "zh") }) { _, han ->
            asked += han
            null
        }
        assertEquals(listOf(HanReading.MANDARIN, HanReading.MANDARIN), asked)
    }

    /** The same lines and tag read by hand and by themselves are kept apart. */
    @Test
    fun aChosenMandarinIsKeptApartFromTheLyricsOwnReading() = runBlocking {
        val store = MemoryRomanizations()
        val kept = KeptRomanizations(store, clock = { 1L })
        val colloquial = lyrics("佢哋" to null, language = "zh")
        val make = { chosen: String? ->
            { it: SongLyrics ->
                autoRomanized(it, { l -> songReading(l, chosen) }) { line, han -> romanizeCjk(line, han) }
            }
        }
        val own = kept.romanized(colloquial, null, make(null))!!.lines.single().secondary
        val mandarin = kept.romanized(colloquial, "zh", make("zh"))!!.lines.single().secondary
        assertEquals(romanizeCjk("佢哋", HanReading.CANTONESE), own)
        assertEquals(romanizeCjk("佢哋", HanReading.MANDARIN), mandarin)
    }
}
