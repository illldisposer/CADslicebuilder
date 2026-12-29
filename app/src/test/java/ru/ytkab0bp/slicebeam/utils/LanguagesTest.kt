package ru.ytkab0bp.slicebeam.utils

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import ru.ytkab0bp.slicebeam.BuildConfig
import ru.ytkab0bp.slicebeam.slic3r.Slic3rLocalization
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class LanguagesTest {
    private val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
    private val placeholder = Regex("""%(?:\d+\$)?[-+.\d]*[a-zA-Z]|\{\d\}""")
    private fun signs(text: String) = placeholder.findAll(text).map { it.value }.sorted().toList()

    @After fun german() = AppLanguage.use(AppLanguage.GERMAN)

    /** name to text; list and plural entries count one by one. */
    private fun texts(folder: String): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(main, "res/$folder/strings.xml")).documentElement
        val out = LinkedHashMap<String, String>()
        for (i in 0 until root.childNodes.length) {
            val node = root.childNodes.item(i) as? Element ?: continue
            if (node.getAttribute("translatable") == "false") continue
            val name = node.getAttribute("name")
            if (node.tagName == "string") out[name] = node.textContent
            else if (node.tagName == "string-array") {
                val items = node.getElementsByTagName("item")
                for (k in 0 until items.length) out["$name[$k]"] = items.item(k).textContent
            } else out["$name{}"] = node.getElementsByTagName("item").let { it.item(it.length - 1).textContent }
        }
        return out
    }

    @Test fun everyTextExistsInAllFourLanguages() {
        val english = texts("values")
        for (folder in listOf("values-de", "values-ru", "values-tr")) {
            val other = texts(folder)
            assertEquals(folder, emptySet<String>(), english.keys - other.keys)
            assertEquals(folder, emptyList<String>(), english.filter { (key, text) -> signs(text) != signs(other.getValue(key)) }.keys.toList())
        }
    }

    @Test fun messagesInTheCodeAreTranslated() {
        val german = "Der Drucker hat den Upload von {0} abgelehnt (HTTP {1}).{2}"
        assertEquals("Der Drucker hat den Upload von a.gcode abgelehnt (HTTP 500).", tr(german, "a.gcode", 500, ""))
        AppLanguage.use(AppLanguage.ENGLISH)
        assertEquals("The printer rejected the upload of a.gcode (HTTP 500).", tr(german, "a.gcode", 500, ""))
        AppLanguage.use(AppLanguage.TURKISH)
        assertEquals("Kapat", tr("Schließen"))
        assertEquals("nicht übersetzt", tr("nicht übersetzt"))
        for ((key, texts) in Texts.table) for (text in texts) assertEquals(key, signs(key), signs(text))
    }

    @Test fun everyMessageUsedInTheCodeIsInTheTable() {
        val call = Regex("""\btr\("((?:[^"\\]|\\.)*)"""")
        val used = File(main, "java").walk().filter { it.extension == "kt" }.flatMap { file -> call.findAll(file.readText()).map { it.groupValues[1] } }.toSet()
        assertTrue(used.size > 200)
        assertEquals(emptySet<String>(), used.map { it.replace("\\n", "\n") }.toSet() - Texts.table.keys)
    }

    @Test fun slicerTextsExistInRussianAndTurkish() {
        fun load(code: String) = File(main, "assets/localization/$code.po").inputStream().use(Slic3rLocalization::fromPo)
        assertEquals("Katman Yüksekliği", load("tr").get("Layer height"))
        assertTrue(load("ru").get("Layer height").startsWith("Высота"))
    }

    @Test fun germanIsTheDefault() {
        assertEquals(AppLanguage.GERMAN, AppLanguage.of(null))
        assertEquals(AppLanguage.GERMAN, AppLanguage.of("fr"))
        assertEquals(listOf("de", "en", "ru", "tr"), AppLanguage.values().map { it.code })
    }

    @Test fun updateTextBelongsToThisVersion() {
        val json = listOf(File("../update/info.json"), File("update/info.json")).first { it.isFile }.readText()
        val news = UpdateNews.parse(json, BuildConfig.VERSION_NAME)
        assertNotNull(news)
        for (language in AppLanguage.values()) assertTrue(news!!.title(language.code).isNotEmpty() && news.text(language.code).isNotEmpty())
        assertNull(UpdateNews.parse(json, "0.0.1"))
    }
}
