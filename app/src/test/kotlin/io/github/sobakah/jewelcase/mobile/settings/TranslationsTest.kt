package io.github.sobakah.jewelcase.mobile.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Every text has its translation, with the same placeholders; the lists of languages agree. */
class TranslationsTest {
    private val res = File("src/main/res")

    /** name → its forms (a string: one; plurals: by quantity); texts not to translate left out. */
    private fun texts(folder: String): Map<String, Map<String, String>> {
        val root = parse(File(res, "$folder/strings.xml"))
        val texts = mutableMapOf<String, Map<String, String>>()
        for (element in root.elements("string") + root.elements("plurals")) {
            if (element.getAttribute("translatable") == "false") continue
            val forms = if (element.tagName == "string") {
                mapOf("" to element.textContent)
            } else {
                element.elements("item").associate { it.getAttribute("quantity") to it.textContent }
            }
            texts[element.getAttribute("name")] = forms
        }
        return texts
    }

    private fun parse(file: File): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement

    private fun Element.elements(tag: String): List<Element> =
        getElementsByTagName(tag).let { found -> (0 until found.length).map { found.item(it) as Element } }

    private fun placeholders(text: String) = Regex("%(\\d+\\$)?[ds]").findAll(text).map { it.value }.sorted().toList()

    private val translated = AppLanguage.entries.mapNotNull { it.tag?.substringBefore('-') }.filter { it != "en" }

    @Test
    fun everyTextIsTranslatedWithItsPlaceholders() {
        val english = texts("values")
        assertTrue(english.size > 600)
        for (language in translated) {
            val texts = texts("values-$language")
            assertEquals("missing in $language", emptySet<String>(), english.keys - texts.keys)
            assertEquals("only in $language", emptySet<String>(), texts.keys - english.keys)
            for ((name, forms) in english) {
                assertEquals("$language: $name's forms", forms.keys, texts.getValue(name).keys)
                for ((quantity, text) in forms) {
                    val translation = texts.getValue(name).getValue(quantity)
                    assertTrue("$language: $name is empty", translation.isNotBlank())
                    assertEquals("$language: $name $quantity", placeholders(text), placeholders(translation))
                }
            }
        }
    }

    @Test
    fun theListsOfLanguagesAgree() {
        val offered = parse(File(res, "xml/locales_config.xml")).elements("locale").map {
            it.getAttribute("android:name")
        }
        assertEquals(AppLanguage.entries.mapNotNull { it.tag }, offered)
        val folders = res.list().orEmpty().filter { File(res, "$it/strings.xml").exists() }
        assertEquals(setOf("values") + translated.map { "values-$it" }, folders.toSet())
        val filters = Regex("localeFilters \\+= listOf\\((.*)\\)").find(File("build.gradle.kts").readText())!!
        assertEquals(
            listOf("en") + translated,
            Regex("\"(.+?)\"").findAll(filters.groupValues[1]).map { it.groupValues[1] }.toList()
        )
    }

    @Test
    fun aLocaleIsTheLanguageItSpeaks() {
        assertEquals(AppLanguage.System, AppLanguage.of(null))
        assertEquals(AppLanguage.German, AppLanguage.of("de-AT"))
        assertEquals(AppLanguage.English, AppLanguage.of("en-US"))
        assertEquals(AppLanguage.System, AppLanguage.of("fr-FR"))
    }
}
