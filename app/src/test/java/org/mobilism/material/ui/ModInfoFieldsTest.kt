package org.mobilism.material.ui

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class ModInfoFieldsTest {
    @Test fun buzzKillPackageInfoBeforeModInfoKeepsAllLocales() {
        val codes = ("af am ar as az be bg bn bs ca cs da de el en-AU en-CA en-GB en-IN en-XC es es-419 es-US " +
            "et eu fa fi fr fr-CA gl gu hi hr hu hy id in is it iw ja ka kk km kn ko ky lo lt lv mk ml mn mr ms " +
            "my nb ne nl no or pa pl pt pt-BR pt-PT ro ru si sk sl sq sr sr-Latn sv sw ta te th tl tr uk ur uz vi " +
            "zh zh-CN zh-HK zh-TW zu").split(' ')
        val html = "<b>What's new:</b><br>- Lots of fixes<br><b>Package Info:</b><br>" +
            "<span style='color:#008000'><span style='font-weight:bold'>● Supported Languages: " +
            codes.joinToString(", ") + ";<br>● Supported Cpu Architecture: Armeabi-v7a, Arm64-v8a, X86, X86_64;" +
            "<br>● Supported Screen Dpi: Ldpi, Mdpi, Tvdpi, Hdpi, Xhdpi, Xxhdpi, Xxxhdpi.</span></span>" +
            "<br><b>Mod Info:</b><br>Additional details"
        val url = "https://forum.mobilism.org/viewtopic.php?t=6481804"
        val body = ReleaseContentParser.parse(html, emptyList(), url).bodyHtml
        val mod = ReleaseSections.parse(body, cleanUp = true).single { it.kind == ReleaseSection.Mod }
        val field = ModInfoFields.parse(mod.html, url, false).filterIsInstance<ModInfoPart.Languages>().single()
        assertEquals(codes, field.values)
        assertTrue(field.expandable)
    }

    private fun parts(html: String, markdown: Boolean = false) = ModInfoFields.parse(html, "https://forum.mobilism.org/", markdown)

    @Test fun separatesOnlyRecognizedFieldsAndKeepsTheOtherMarkup() {
        val result = parts("<b>◉ Premium Unlocked<br>➡️ Languages:af, am, ar, en-XC, es-419,<br>" +
            "iw, sr-Latn, zh-TW<br>➡ Screen DPIs: 120dpi, 160 DPI, 240dpi<br>" +
            "Credit: <a href='https://example.org'>Author</a></b><br>This app has no advertisements")
        assertEquals(4, result.size)
        assertEquals("◉ Premium Unlocked", Jsoup.parse((result[0] as ModInfoPart.Body).html).selectFirst("b")!!.text())
        val languages = result[1] as ModInfoPart.Languages
        assertEquals(listOf("af","am","ar","en-XC","es-419","iw","sr-Latn","zh-TW"), languages.values)
        assertTrue(languages.expandable)
        assertEquals(listOf("120", "160", "240"), (result[2] as ModInfoPart.Densities).values)
        val remaining = Jsoup.parse((result[3] as ModInfoPart.Body).html)
        assertEquals("https://example.org", remaining.selectFirst("b a")!!.attr("href"))
        assertTrue(remaining.text().endsWith("This app has no advertisements"))
    }

    @Test fun recognizesLabelsOnSeparateLinesAndPreservesShortLists() {
        val result = parts("<b>Supported languages:</b><br>English, French<br><b>Screen densities</b><br>320 / 480")
        assertEquals(listOf(ModInfoPart.Languages(listOf("English", "French")), ModInfoPart.Densities(listOf("320", "480"))), result)
        assertFalse((result.first() as ModInfoPart.Languages).expandable)
    }

    @Test fun packageInfoAfterNoChangelogUsesTheExpandableLanguagesRow() {
        val codes = ("af am ar as az be bg bn bs ca cs da de el en-AU en-CA en-GB en-IN en-XC es es-US et eu fa fi " +
            "fr fr-CA gl gu hi hr hu hy in is it iw ja ka kk km kn ko ky lo lt lv mk ml mn mr ms my nb ne nl or pa pl " +
            "pt pt-BR pt-PT ro ru si sk sl sq sr sr-Latn sv sw ta te th tl tr uk ur uz vi zh-CN zh-HK zh-TW zu").split(' ')
        val cpu = "● Supported Cpu Architecture: Armeabi-v7a, Arm64-v8a, X86_64;"
        val dpi = "● Supported Screen Dpi: Ldpi, Mdpi, Tvdpi, Hdpi, Xhdpi, Xxhdpi, Xxxhdpi."
        val url = "https://forum.mobilism.org/viewtopic.php?t=6475645"
        val html = "<b>What's new:</b><br>No Changelog<br><b>Package Info:<br>● Supported Languages: " +
            codes.joinToString(", ") + ";<br>$cpu<br>$dpi</b>"
        val body = ReleaseContentParser.parse(html, emptyList(), url).bodyHtml
        val sections = ReleaseSections.parse(body, cleanUp = true).associateBy { it.kind }
        assertEquals("No Changelog", sections[ReleaseSection.Changes]?.changelogPlaceholder)
        val fields = ModInfoFields.parse(sections.getValue(ReleaseSection.Mod).html, url, markdown = false)
        val languages = fields.filterIsInstance<ModInfoPart.Languages>().single()
        assertTrue(languages.expandable)
        assertEquals(codes, languages.values)
        assertEquals(listOf("Armeabi-v7a", "Arm64-v8a", "X86_64"),
            fields.filterIsInstance<ModInfoPart.Architectures>().single().values)
        assertEquals(dpi, Jsoup.parse(fields.filterIsInstance<ModInfoPart.Body>().single().html).text())
    }

    @Test fun architectureListStopsAtDensitiesAndPreservesCredits() {
        val result = parts("<b>➡ CPU architectures: arm64-v8a, armeabi-v7a,<br>x86, x86_64<br>" +
            "Screen densities: 120, 160, 240, 320, 480, 640 dpi<br>Credit: Original author</b>")
        assertEquals(ModInfoPart.Architectures(listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")), result[0])
        assertEquals(ModInfoPart.Densities(listOf("120", "160", "240", "320", "480", "640")), result[1])
        assertEquals("Credit: Original author", Jsoup.parse((result[2] as ModInfoPart.Body).html).select("b").text())
        assertTrue(parts("CPU architectures: see device requirements").isEmpty())
        assertTrue(parts("<code>CPU architectures: x86</code>").isEmpty())
    }

    @Test fun usesTheListStructureAcrossLinesAndPreservesUnfamiliarEntries() {
        val known = listOf("en", "fr", "de", "it", "ja", "ko", "es", "pt-BR", "zh-HK")
        for (unfamiliar in listOf("zz-ZZ", "Example (Northern)", "b+sr+Latn", "Custom (A & B)")) {
            val html = "<b>Languages: en, $unfamiliar,<br>" + known.drop(1).joinToString(", ") +
                "<br>Screen DPIs: 320, 480</b>"
            val result = parts(html)
            assertEquals(ModInfoPart.Languages(listOf("en", unfamiliar) + known.drop(1)), result.first())
            assertEquals(ModInfoPart.Densities(listOf("320", "480")), result.last())
        }
        val mostlyUnlisted = listOf("en", "zz-ZZ", "b+qz+Latn", "Example (Northern)", "Example Language")
        assertEquals(ModInfoPart.Languages(mostlyUnlisted),
            parts("Languages: " + mostlyUnlisted.joinToString(", ")).single())
        assertEquals(ModInfoPart.Languages(listOf("zz-Latn", "qx-ZZ", "b+qz+Latn", "qz_US")),
            parts("Locales: zz-Latn, qx-ZZ<br>b+qz+Latn, qz_US").single())
        val wrapped = parts("Languages: " + known.joinToString(",&nbsp;") +
            ",<br>b+sr+Latn,<br>This app has no advertisements")
        assertEquals(ModInfoPart.Languages(known + "b+sr+Latn"), wrapped.first())
        assertEquals("This app has no advertisements", Jsoup.parse((wrapped.last() as ModInfoPart.Body).html).text())
    }

    @Test fun keepsProseQuotesCodeAndLinkedValuesIntact() {
        listOf("Languages: you can do this", "Languages: we can do it", "Languages: English, choose another in settings",
            "Screen density: 120dpi on old phones", "<pre>Languages: en, de</pre>",
            "<blockquote>Screen DPIs: 120, 480</blockquote>", "<b>Locales:</b> <a href='/guide'>fr</a>").forEach {
            assertTrue(it, parts(it).isEmpty())
        }
    }
}
