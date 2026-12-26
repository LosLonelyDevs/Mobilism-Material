package org.mobilism.material.settings

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.mobilism.material.designsystem.ThemeCatalog
import org.mobilism.material.designsystem.TokyoNight

class CustomThemeTest {
    private val template = TokyoNight.copy(id = "custom-tokyo")

    @Test fun tokyoNightTemplateRoundTripsAllRoles() {
        val json = ThemeCatalog.toJson(template)
        val theme = ThemeCatalog.parse(json)
        assertEquals("Tokyo Night", theme.name)
        assertTrue(theme.isDark)
        assertEquals(TokyoNight.colors.primary, theme.colors.primary)
        assertEquals(TokyoNight.originalPoster, theme.originalPoster)
        assertEquals(57, JSONObject(json).getJSONObject("colors").length())
        assertEquals(json, ThemeCatalog.toJson(theme))
    }

    @Test fun reservesBuiltInDynamicAndImportedNamesAcrossModes() {
        val custom = listOf(template.copy(name = "New Dawn", isDark = false))
        assertTrue(themeNameTaken("  TOKYO   night ", custom))
        assertTrue(themeNameTaken("Material You", custom))
        assertTrue(themeNameTaken("New\u00a0DAWN", custom))
        assertTrue(themeNameTaken("Catppuccin Frappe\u0301", custom))
        assertFalse(themeNameTaken("New Dawn Blue", custom))
    }

    @Test fun invalidDocumentsCannotReplaceBuiltInsOrSupplyIncompleteColors() {
        fun rejects(change: (JSONObject) -> Unit) {
            val doc = JSONObject(ThemeCatalog.toJson(template))
            change(doc)
            assertThrows(Exception::class.java) { ThemeCatalog.parse(doc.toString()) }
        }
        rejects { it.put("id", TokyoNight.id) }
        rejects { it.put("id", "../invalid") }
        rejects { it.put("name", "  ") }
        rejects { it.put("name", JSONObject.NULL) }
        rejects { it.put("schemaVersion", 2) }
        rejects { it.getJSONObject("colors").remove("onSurface") }
        rejects { it.getJSONObject("colors").put("primary", "#FFFFFF00") }
    }
}
