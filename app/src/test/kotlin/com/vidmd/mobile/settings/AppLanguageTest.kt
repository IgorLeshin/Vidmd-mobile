package com.vidmd.mobile.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class AppLanguageTest {
    @Test
    fun `matches a supported language with or without region`() {
        assertEquals("ru", AppLanguage.matchSupported("ru"))
        assertEquals("uk", AppLanguage.matchSupported("uk-UA"))
        assertEquals("de", AppLanguage.matchSupported("DE-at"))
        assertNull(AppLanguage.matchSupported("it-IT"))
    }

    /** Unit tests run with the module directory (app/) as the working directory. */
    private val res = File("src/main/res")

    @Test
    fun `picker list matches locales_config and the values folders`() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(res, "xml/locales_config.xml"))
        val nodes = doc.getElementsByTagName("locale")
        val configured = (0 until nodes.length).map {
            nodes.item(it).attributes.getNamedItem("android:name").nodeValue
        }
        val supported = AppLanguage.SUPPORTED.map { it.first }
        assertEquals(supported, configured)
        // English is the unqualified values/ folder; every other language has its own.
        supported.filter { it != "en" }.forEach {
            assert(File(res, "values-$it/strings.xml").isFile) { "missing values-$it/strings.xml" }
        }
    }

    @Test
    fun `every translation has the same keys and placeholders as English`() {
        val english = strings(File(res, "values/strings.xml")).filterKeys { it != "app_name" }
        AppLanguage.SUPPORTED.map { it.first }.filter { it != "en" }.forEach { lang ->
            val translated = strings(File(res, "values-$lang/strings.xml"))
            assertEquals("keys of values-$lang", english.keys.sorted(), translated.keys.sorted())
            english.forEach { (key, text) ->
                assertEquals("placeholders of $key in values-$lang", placeholders(text), placeholders(translated.getValue(key)))
            }
        }
    }

    private fun strings(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).associate {
            val n = nodes.item(it)
            n.attributes.getNamedItem("name").nodeValue to n.textContent
        }
    }

    private fun placeholders(text: String): List<String> =
        Regex("""%\d+\$[sd]""").findAll(text).map { it.value }.sorted().toList()
}
