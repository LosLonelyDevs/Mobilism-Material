package org.mobilism.material.settings

import androidx.compose.ui.graphics.Color
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.mobilism.material.designsystem.ThemeCatalog
import org.mobilism.material.designsystem.TokyoNight
import org.mobilism.material.designsystem.VsCodeTheme

class ThemeImportTest {
    private fun read(json: String) = ThemeImport.parse(json.toByteArray(), "Unnamed").themes.single()

    @Test fun templateUsesVsCodeKeysAndPreservesTokyoNightAccents() {
        val json = VsCodeTheme.template()
        val root = JSONObject(json)
        assertFalse(root.has("schemaVersion"))
        assertEquals("#7AA2F7", root.getJSONObject("colors").getString("button.background"))
        val parsed = read(json)
        assertEquals(TokyoNight.name, parsed.name)
        assertNotEquals(TokyoNight.id, parsed.id)
        assertEquals(TokyoNight.colors.primary, parsed.colors.primary)
        assertEquals(TokyoNight.colors.secondary, parsed.colors.secondary)
        assertEquals(TokyoNight.colors.background, parsed.colors.background)
        assertEquals(TokyoNight.originalPoster, parsed.originalPoster)
        assertEquals(parsed.colors.primary, ThemeCatalog.parse(ThemeCatalog.toJson(parsed)).colors.primary)
        val old = TokyoNight.copy(name = "Older", id = "older")
        assertEquals(old.id, read(ThemeCatalog.toJson(old)).id)
    }

    @Test fun supportsCommentsShorthandAlphaAndBarePalettes() {
        val theme = read("""{
            // a theme
            "name": "Light // Snow", "colors": {
              "editor.background": "#fff", /* white */
              "editor.foreground": "#123f", "button.background": "#001122ff",
            },
        }""")
        assertFalse(theme.isDark)
        assertEquals("Light // Snow", theme.name)
        assertEquals(Color(0xff112233), theme.colors.onBackground)
        assertEquals(Color(0xff001122), theme.colors.primary)
        assertTrue(read("""{"editor.background":"#111"}""").isDark)
        assertThrows(Exception::class.java) { read("""{"colors":{"button.background":"#zzzzzz"}}""") }
        assertThrows(Exception::class.java) { read("""{"colors":{}}""") }
    }

    @Test fun sparseThemesSeparateCardsFromTheCanvasInBothModes() {
        for (background in listOf("#101010", "#fafafa")) {
            val colors = read("""{"editor.background":"$background"}""").colors
            assertNotEquals(colors.background, colors.surfaceContainer)
            assertNotEquals(colors.surfaceContainer, colors.surfaceContainerHigh)
        }
        val explicit = read("""{"editor.background":"#111","sideBar.background":"#222","editorWidget.background":"#333"}""")
        assertEquals(Color(0xff222222), explicit.colors.surfaceContainer)
        assertEquals(Color(0xff333333), explicit.colors.surfaceContainerHigh)
    }

    private fun archive(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((path, data) in entries) {
                zip.putNextEntry(ZipEntry("extension/$path"))
                zip.write(data.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun registryPageResolvesPackageAndImportsOnlyDeclaredVariants() {
        val zip = archive(
            "images/logo.png" to "manifest logo",
            "images/unrelated.png" to "unrelated",
            "package.json" to """{"icon":"./images/logo.png","contributes":{"themes":[
                {"label":"%night.label%","path":"./themes/night.json","uiTheme":"vs-dark"},
                {"label":"Day","path":"./themes/day.json","uiTheme":"vs"}
            ]}}""",
            "package.nls.json" to """{"night.label":"Midnight"}""",
            "base.json" to """{"colors":{"editor.background":"#000","editor.foreground":"#eee"}}""",
            "themes/night.json" to """{"include":"../base.json","colors":{"button.background":"#abcdef"}}""",
            "themes/day.json" to """{"colors":{"editor.background":"#fff"}}""",
            "other.json" to """{"colors":{"editor.background":"#f00"}}""",
            "main.js" to "irrelevant",
        )
        val calls = mutableListOf<String>()
        val data = ThemeRegistry.download(" https://open-vsx.org/extension/Publisher/theme/?tab=overview ") { url, _ ->
            calls += url.toString()
            if (calls.size == 1) """{"files":{"download":"https://open-vsx.org/api/Publisher/theme/1.0/file/theme.vsix"}}""".toByteArray()
            else zip
        }
        assertEquals("https://open-vsx.org/api/Publisher/theme/latest", calls.first())
        assertEquals(2, calls.size)
        val pack = ThemeImport.parse(data, "Untitled")
        assertArrayEquals("manifest logo".toByteArray(), pack.logo)
        val themes = pack.themes
        assertEquals(listOf("Midnight", "Day"), themes.map { it.name })
        assertTrue(themes.first().isDark)
        assertEquals(Color.Black, themes.first().colors.background)
        assertEquals(Color(0xffabcdef), themes.first().colors.primary)
        assertFalse(themes.last().isDark)
    }

    @Test fun marketplaceAndMissingOpenVsxListingResolveTheSamePackage() {
        val source = "https://marketplace.visualstudio.com/items?itemName=Publisher.my-theme&ref=ignored"
        val target = "https://marketplace.visualstudio.com/_apis/public/gallery/publishers/Publisher/vsextensions/my-theme"
        val direct = mutableListOf<String>()
        ThemeRegistry.download(source) { url, limit ->
            direct += url.toString()
            assertEquals(ThemeImport.maxPackage, limit)
            byteArrayOf(1)
        }
        assertEquals(listOf("$target/latest/vspackage"), direct)
        val fallback = mutableListOf<String>()
        ThemeRegistry.download("https://open-vsx.org/extension/Publisher/my-theme/1.0") { url, _ ->
            fallback += url.toString()
            if (fallback.size == 1) null else byteArrayOf(1)
        }
        assertEquals(listOf("https://open-vsx.org/api/Publisher/my-theme/1.0", "$target/1.0/vspackage"), fallback)
        assertFalse(ThemeRegistry.accepts("https://marketplace.visualstudio.com/items?itemName=bad"))
        assertTrue(ThemeRegistry.trusted("https://publisher.gallerycdn.vsassets.io/file".toHttpUrl(), true))
        assertFalse(ThemeRegistry.trusted("https://publisher.vsassets.io.example/file".toHttpUrl(), true))
        assertFalse(ThemeRegistry.trusted("http://publisher.vsassets.io/file".toHttpUrl(), true))
    }

    @Test fun networkErrorsAndMissingPackageFilesNeverSwitchRegistries() {
        val input = "https://open-vsx.org/extension/p/theme"
        var calls = 0
        assertThrows(java.io.IOException::class.java) {
            ThemeRegistry.download(input) { _, _ -> calls++; throw java.io.IOException() }
        }
        assertEquals(1, calls)
        calls = 0
        assertThrows(ThemeFileError::class.java) {
            ThemeRegistry.download(input) { _, _ ->
                if (++calls == 1) """{"files":{"download":"https://open-vsx.org/file.vsix"}}""".toByteArray() else null
            }
        }
        assertEquals(2, calls)
    }

    @Test fun rejectsUntrustedLinksAndUnusablePackages() {
        for (url in listOf("https://open-vsx.org.example/extension/a/b", "https://example.com/extension/a/b",
            "http://open-vsx.org/extension/a/b", "https://open-vsx.org/api/a/b")) {
            assertThrows(ThemeFileError::class.java) { ThemeRegistry.download(url) { _, _ -> throw AssertionError() } }
        }
        var requests = 0
        assertThrows(IllegalArgumentException::class.java) {
            ThemeRegistry.download("https://open-vsx.org/extension/p/t") { _, _ ->
                requests++
                """{"files":{"download":"https://example.com/evil.vsix"}}""".toByteArray()
            }
        }
        assertEquals(1, requests)
        assertThrows(ThemeFileError::class.java) {
            ThemeImport.parse(archive("package.json" to """{"contributes":{"iconThemes":[{"path":"./icons.json"}]}}"""), "Unnamed")
        }
        assertThrows(ThemeFileError::class.java) { ThemeImport.bytes(ByteArray(1025).inputStream(), 1024) }
    }
}
