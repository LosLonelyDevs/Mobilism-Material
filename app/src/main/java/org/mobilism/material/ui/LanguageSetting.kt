package org.mobilism.material.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import org.mobilism.material.BuildConfig
import org.mobilism.material.R
import java.util.Locale

private fun selectedLanguage() = AppCompatDelegate.getApplicationLocales()[0]?.toLanguageTag().orEmpty()

@Composable
internal fun LanguageSetting() {
    var expanded by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf(selectedLanguage()) }
    // Switching between the system language and the same explicit language can keep this activity alive.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { current = selectedLanguage() }
    val languages = remember {
        BuildConfig.APP_LANGUAGES.split(',').associateWith { tag ->
            val locale = Locale.forLanguageTag(tag)
            locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
        }
    }
    val system = stringResource(R.string.settings_system_default)
    Box {
        SettingsRow(
            stringResource(R.string.settings_language), languages[current] ?: system,
            Icons.Outlined.Language, Modifier.clickable(role = Role.Button) { expanded = true },
            trailing = { Icon(Icons.Outlined.ExpandMore, null) },
        )
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, shape = MaterialTheme.shapes.extraLarge) {
            (mapOf("" to system) + languages).forEach { (tag, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    modifier = Modifier.semantics { selected = current == tag },
                    trailingIcon = { if (current == tag) Icon(Icons.Outlined.Check, null) },
                    onClick = {
                        expanded = false
                        if (current != tag) {
                            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
                            current = tag
                        }
                    },
                )
            }
        }
    }
}
