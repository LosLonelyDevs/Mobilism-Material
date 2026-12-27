package org.mobilism.material.ui

import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.mobilism.material.R
import org.mobilism.material.designsystem.AppIconButton
import org.mobilism.material.designsystem.ThemeCatalog
import org.mobilism.material.designsystem.ThemeDefinition
import org.mobilism.material.settings.ThemeRegistry
import org.mobilism.material.settings.ImportedThemes
import org.mobilism.material.settings.AppearanceState
import org.mobilism.material.settings.AppearanceStore
import org.mobilism.material.settings.ThemeFileError
import org.mobilism.material.settings.themeNameTaken

private val paletteSaver = listSaver<List<ThemeDefinition>, String>(
    save = { themes -> themes.map(ThemeCatalog::toJson) },
    restore = { saved -> saved.map(ThemeCatalog::parse) },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CustomThemeScreen(state: AppearanceState, store: AppearanceStore, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var url by rememberSaveable { mutableStateOf("") }
    var variants by rememberSaveable(stateSaver = paletteSaver) { mutableStateOf(emptyList<ThemeDefinition>()) }
    var logo by rememberSaveable { mutableStateOf<ByteArray?>(null) }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var name by rememberSaveable { mutableStateOf("") }
    val draft = variants.getOrNull(selected)
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }

    fun runAction(error: Int, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ThemeFileError) {
                message = failure.messageRes
            } catch (_: Exception) {
                message = error
            } finally {
                busy = false
            }
        }
    }

    fun load(error: Int, read: suspend () -> ImportedThemes) {
        runAction(error) {
            variants = emptyList()
            selected = 0
            val pack = read()
            logo = pack.logo
            variants = pack.themes
            name = pack.themes.first().name
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) load(R.string.theme_invalid) { store.readThemes(uri) }
    }
    val download = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runAction(R.string.theme_export_error) {
            store.exportTemplate(uri)
            message = R.string.theme_template_saved
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { AppHeading(stringResource(R.string.theme_add), HeadingLevel.Page) },
            navigationIcon = { AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onBack) })
    }) { insets ->
        SettingsList(Modifier.padding(insets).imePadding()) {
            item {
                Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((label, page) in listOf(R.string.theme_browse to ThemeRegistry.themesPage,
                            R.string.theme_marketplace to ThemeRegistry.marketplacePage)) {
                            FilledTonalButton(onClick = {
                                if (!openWeb(context, page)) message = R.string.updates_no_browser
                            }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text(stringResource(label))
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp))
                            }
                        }
                    }
                    OutlinedTextField(url, {
                        if (it.length <= 2048) {
                            url = it
                            variants = emptyList()
                            message = null
                        }
                    }, label = { Text(stringResource(R.string.theme_url)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
                    Button(onClick = {
                        focus.clearFocus()
                        if (url.isBlank()) {
                            val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                            val link = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
                            if (link.length <= 2048 && ThemeRegistry.accepts(link)) {
                                url = link
                                variants = emptyList()
                                message = null
                            } else message = R.string.theme_url_invalid
                        } else load(R.string.theme_download_failed) { store.downloadThemes(url) }
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text(stringResource(if (url.isBlank()) R.string.theme_paste else R.string.theme_load))
                    }
                }
            }
            item {
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) },
                    enabled = !busy, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    Icon(Icons.Outlined.FileUpload, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.theme_upload))
                }
            }
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (draft != null) item {
                val duplicate = themeNameTaken(name, state.customThemes)
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (variants.size > 1) {
                        var expanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(expanded, { expanded = it }) {
                            OutlinedTextField(draft.name, {}, readOnly = true,
                                label = { Text(stringResource(R.string.theme_variant)) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable))
                            ExposedDropdownMenu(expanded, { expanded = false }) {
                                variants.forEachIndexed { index, theme ->
                                    DropdownMenuItem(text = { Text(theme.name) }, onClick = {
                                        selected = index
                                        name = theme.name
                                        expanded = false
                                    })
                                }
                            }
                        }
                    }
                    Surface(shape = MaterialTheme.shapes.large, color = draft.colors.surface) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                logo?.let { ThemeLogo(it) }
                                Text(name.trim(), color = draft.colors.onSurface, style = MaterialTheme.typography.titleMedium)
                            }
                            ThemeSwatches(draft)
                        }
                    }
                    OutlinedTextField(name, { if (it.length <= 60 && it.none(Char::isISOControl)) name = it },
                        label = { Text(stringResource(R.string.theme_name)) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, isError = duplicate,
                        supportingText = if (duplicate) ({ Text(stringResource(R.string.theme_duplicate)) }) else null)
                    Button(onClick = {
                        runAction(R.string.theme_save_error) {
                            store.addTheme(draft, name, logo)
                            onBack()
                        }
                    }, enabled = !busy && !duplicate && name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.theme_apply))
                    }
                }
            }
            item {
                SettingsNavigationRow(stringResource(R.string.theme_download), stringResource(R.string.theme_template_hint),
                    Icons.Outlined.FileDownload) { if (!busy) download.launch("tokyo-night.json") }
            }
            message?.let { text ->
                item {
                    Text(stringResource(text), Modifier.padding(horizontal = 16.dp),
                        color = if (text == R.string.theme_template_saved) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
