package org.mobilism.material

import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.designsystem.TokyoNight
import org.mobilism.material.settings.AppearanceStore
import org.mobilism.material.settings.DeveloperPreferencesStore
import org.mobilism.material.ui.AppearanceScreen

class CustomThemesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun isolatedContext() = object : ContextWrapper(compose.activity) {
        override fun getFilesDir() = File(cacheDir, "theme-test")
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences("theme-test-$name", mode)
    }

    @Test fun creationRequiresOptInAndAppearsLast() {
        val context = isolatedContext()
        context.getSharedPreferences("material-developer", 0).edit().clear().commit()
        val developer = DeveloperPreferencesStore(context)
        val store = AppearanceStore(context)
        developer.unlock()
        assertFalse(developer.state.value.customThemes)
        var opened = false
        compose.setContent {
            val prefs by developer.state.collectAsState()
            val appearance by store.state.collectAsState()
            MobilismTheme(reduceMotion = true) {
                AppearanceScreen(appearance, store, onTabs = {},
                    onAddTheme = if (prefs.customThemes) ({ opened = true }) else null, onBack = {})
            }
        }
        compose.onNodeWithContentDescription("Choose theme").performClick()
        val options = compose.onNodeWithTag("theme-options")
        options.performScrollToNode(hasText("Dark"))
        compose.onNodeWithText("Add custom theme").assertDoesNotExist()
        compose.runOnIdle { developer.setCustomThemes(true) }
        assertTrue(DeveloperPreferencesStore(context).state.value.customThemes)
        options.performScrollToNode(hasText("Add custom theme"))
        compose.onNodeWithText("Add custom theme").performClick()
        compose.runOnIdle { assertTrue(opened) }
        developer.disable()
        assertFalse(DeveloperPreferencesStore(context).state.value.customThemes)
    }

    @Test fun renamedTemplatePersistsAndDuplicateCannotReplaceIt() = runBlocking {
        val context = isolatedContext()
        context.filesDir.deleteRecursively()
        context.filesDir.mkdirs()
        val store = AppearanceStore(context)
        val uri = Uri.fromFile(File(context.filesDir, "example.json"))
        try {
            store.exportTemplate(uri)
            val draft = store.readThemes(uri).single()
            assertEquals(TokyoNight.name, draft.name)
            assertEquals(TokyoNight.colors.primary, draft.colors.primary)
            assertTrue(runCatching { store.addTheme(draft, draft.name) }.isFailure)
            store.addTheme(draft, "Night Sky")
            assertTrue(runCatching { store.addTheme(draft, " NIGHT sky ") }.isFailure)
            store.addTheme(draft, "Aurora")
            val restored = AppearanceStore(context)
            restored.load()
            assertEquals("Aurora", restored.state.value.theme.name)
            assertEquals(setOf("Night Sky", "Aurora"), restored.state.value.customThemes.map { it.name }.toSet())
        } finally {
            context.filesDir.deleteRecursively()
            context.getSharedPreferences("material-appearance", 0).edit().clear().commit()
        }
    }
}
