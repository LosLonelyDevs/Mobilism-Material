package org.mobilism.material

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class TranslationTest {
    private val root = File(requireNotNull(System.getProperty("mobilism.root")))
    private val modules = listOf("app", "core/data", "core/designsystem")
    private val placeholder = Regex("""%(?:[0-9]+\$)?[-#+ 0,(]*[0-9]*(?:\.[0-9]+)?[a-zA-Z]""")

    @Test fun translationsHaveEnglishDefaultsAndPreserveFormatArguments() {
        val errors = mutableListOf<String>()
        for (module in modules) {
            val folder = root.resolve("$module/src/main/res")
            val defaults = formats(folder.resolve("values/strings.xml"))
            for (directory in folder.listFiles().orEmpty()) {
                val target = directory.resolve("strings.xml")
                if (!directory.name.startsWith("values-") || !target.isFile) continue
                val translated = formats(target)
                for ((key, actual) in translated) {
                    val expected = defaults[key] ?: if (key.startsWith("plurals/")) {
                        defaults[key.substringBeforeLast('/') + "/other"]
                    } else null
                    if (actual != expected) errors += "${target.relativeTo(root)} $key expected $expected, got $actual"
                }
            }
        }
        assertTrue(errors.joinToString("\n"), errors.isEmpty())
    }

    private fun formats(file: File): Map<String, List<String>> = buildMap {
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        val resources = factory.newDocumentBuilder().parse(file).documentElement
        for (i in 0 until resources.childNodes.length) {
            val entry = resources.childNodes.item(i) as? Element ?: continue
            if (entry.getAttribute("translatable") == "false") continue
            val name = entry.getAttribute("name")
            when (entry.tagName) {
                "string" -> put("string/$name", arguments(entry))
                "plurals" -> {
                    val items = entry.getElementsByTagName("item")
                    // Android falls back by resource, not by individual plural quantity.
                    require((0 until items.length).any { (items.item(it) as Element).getAttribute("quantity") == "other" }) {
                        "$file needs an other form for $name"
                    }
                    for (j in 0 until items.length) {
                        val item = items.item(j) as Element
                        put("plurals/$name/${item.getAttribute("quantity")}", arguments(item))
                    }
                }
            }
        }
    }

    private fun arguments(element: Element) =
        placeholder.findAll(element.textContent.replace("%%", "")).map { it.value }.sorted().toList()
}
