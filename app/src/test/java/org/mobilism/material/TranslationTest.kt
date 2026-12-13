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

    @Test fun hungarianCoversAllModulesAndPreservesFormatArguments() {
        // Start enforcing parity when the translation first lands in any module.
        val folders = modules.map { root.resolve("$it/src/main/res") }
        if (folders.none { it.resolve("values-hu/strings.xml").exists() }) return
        val errors = mutableListOf<String>()
        folders.forEach { folder ->
            val target = folder.resolve("values-hu/strings.xml")
            val translated = if (target.exists()) formats(target) else emptyMap()
            formats(folder.resolve("values/strings.xml")).forEach { (key, expected) ->
                val actual = translated[key]
                if (actual != expected) errors += "${target.relativeTo(root)} $key expected $expected, got ${actual ?: "missing"}"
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
