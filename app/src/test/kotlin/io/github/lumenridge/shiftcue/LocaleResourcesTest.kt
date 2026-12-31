package io.github.lumenridge.shiftcue

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

class LocaleResourcesTest {
    private val main = File("src/main")
    private fun parse(file: File) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)

    @Test fun systemPickerOffersExactlyOurThreeLanguages() {
        val locales = parse(main.resolve("res/xml/locales_config.xml")).getElementsByTagName("locale")
        assertEquals(setOf("en", "zh-CN", "ja"), (0 until locales.length).map {
            (locales.item(it) as Element).getAttribute("android:name")
        }.toSet())
        val app = parse(main.resolve("AndroidManifest.xml")).getElementsByTagName("application").item(0) as Element
        assertEquals("@xml/locales_config", app.getAttribute("android:localeConfig"))
    }

    private val han = Regex("[\\p{IsHan}]")
    private val parameter = Regex("""%(\d+[$])?[-+ 0,(#]*\d*(?:\.\d+)?[a-zA-Z]""")

    private fun signatures(folder: String): Map<String, List<String>> = buildMap {
        for (file in main.resolve("res/$folder").listFiles().orEmpty().filter { it.extension == "xml" }) {
            val document = parse(file)
            for (type in listOf("string", "plurals")) {
                val entries = document.getElementsByTagName(type)
                for (index in 0 until entries.length) {
                    val entry = entries.item(index) as Element
                    val id = entry.getAttribute("name")
                    val forms = if (type == "string") listOf(entry) else {
                        val items = entry.getElementsByTagName("item")
                        (0 until items.length).map { items.item(it) as Element }.also { forms ->
                            assertTrue(id, forms.any { it.getAttribute("quantity") == "other" })
                            if (folder == "values") assertTrue(id, forms.any { it.getAttribute("quantity") == "one" })
                        }
                    }
                    val args = forms.map {
                        val text = it.textContent
                        assertTrue("$folder/$id", text.isNotBlank())
                        if (folder == "values" && id !in setOf("language_chinese", "language_japanese")) {
                            assertFalse("Unexpected Chinese in $id", han.containsMatchIn(text))
                        }
                        parameter.findAll(text.replace("%%", "")).map { token -> token.value }.sorted().toList()
                    }.distinct()
                    assertEquals("Different placeholder sets in $folder/$id: $args", 1, args.size)
                    assertNull("Duplicate $folder/$id", put("$type/$id", args.single()))
                }
            }
        }
    }

    @Test fun localizedResourcesHaveTheSameKeysAndFormatArguments() {
        val english = signatures("values")
        assertTrue("Missing default resources", "string/app_name" in english)
        for (folder in listOf("values-zh-rCN", "values-ja")) {
            val localized = signatures(folder)
            assertEquals("$folder keys", english.keys, localized.keys)
            for ((key, signature) in english) assertEquals("$folder/$key", signature, localized[key])
        }
    }

    @Test fun noEmbeddedChineseOutsideLegacyLogDecoder() {
        val files = main.walkTopDown().filter {
            it.extension in setOf("kt", "xml") && !it.relativeTo(main).invariantSeparatorsPath.startsWith("res/values")
                && it.name != "LegacyLog.kt"
        }
        val violations = files.flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                if (han.containsMatchIn(line.substringBefore("//"))) file.name + ":" + (index + 1) else null
            }
        }.toList()
        assertTrue("Use localized resources: $violations", violations.isEmpty())
    }
}
