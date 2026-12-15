package org.mobilism.material.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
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
    var query by remember { mutableStateOf("") }
    val locales = LocalConfiguration.current.locales
    var current by remember(locales) { mutableStateOf(selectedLanguage()) }
    // Switching between the system language and the same explicit language can keep this activity alive.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { current = selectedLanguage() }
    val languages = remember {
        BuildConfig.APP_LANGUAGES.split(',').associateWith { tag ->
            val locale = Locale.forLanguageTag(tag)
            locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
        }
    }
    val system = stringResource(R.string.settings_system_default)
    val locale = locales[0]
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val menuWidth = maxWidth
        SettingsRow(
            stringResource(R.string.settings_language), languages[current] ?: system,
            Icons.Outlined.Language, Modifier.clickable(role = Role.Button) {
                query = ""
                expanded = true
            },
            trailing = { Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) },
        )
        DropdownMenuPopup(expanded, onDismissRequest = { expanded = false },
            modifier = Modifier.width(menuWidth).testTag("language-menu")) {
            DropdownMenuGroup(MenuDefaults.groupShapes(), modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(8.dp)) {
                OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                    placeholder = { Text(stringResource(R.string.language_search)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else {
                        { IconButton({ query = "" }) { Icon(Icons.Outlined.Close, stringResource(R.string.language_search_clear)) } }
                    })
                val filter = query.trim()
                val matches = (mapOf("" to system) + languages).filter { (tag, name) ->
                    name.contains(filter, true) || tag.equals(filter, true) || (tag.isNotEmpty() &&
                        Locale.forLanguageTag(tag).let {
                            it.getDisplayName(locale).contains(filter, true) ||
                                it.getDisplayName(Locale.ENGLISH).contains(filter, true)
                        })
                }
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    if (matches.isEmpty()) {
                        Text(stringResource(R.string.language_no_matches), Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    matches.entries.forEachIndexed { index, (tag, name) ->
                        SelectableDropdownMenuItem(
                            selected = current == tag,
                            shapes = MenuDefaults.itemShape(index, matches.size),
                            modifier = Modifier.fillMaxWidth(),
                            text = { Text(name, style = MaterialTheme.typography.titleMedium) },
                            trailingContent = { if (current == tag) Icon(Icons.Outlined.Check, null) },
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
    }
}
