package org.mobilism.material.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.mobilism.material.R
import org.mobilism.material.designsystem.AppIconButton
import org.mobilism.material.designsystem.ThemeCatalog
import org.mobilism.material.settings.AppearanceState
import org.mobilism.material.settings.AppearanceStore
import org.mobilism.material.settings.ThemeFileError
import org.mobilism.material.settings.themeNameTaken

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CustomThemeScreen(state: AppearanceState, store: AppearanceStore, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var json by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    val draft = remember(json) { json?.let(ThemeCatalog::parse) }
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

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runAction(R.string.theme_invalid) {
            json = null
            val theme = store.readTheme(uri)
            json = ThemeCatalog.toJson(theme)
            name = theme.name
        }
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
                OutlinedButton(onClick = { picker.launch(arrayOf("application/json", "text/json", "text/plain")) },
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
                    Surface(shape = MaterialTheme.shapes.large, color = draft.colors.surface) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(name.trim(), color = draft.colors.onSurface, style = MaterialTheme.typography.titleMedium)
                            ThemeSwatches(draft)
                        }
                    }
                    OutlinedTextField(name, { if (it.length <= 60 && it.none(Char::isISOControl)) name = it },
                        label = { Text(stringResource(R.string.theme_name)) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !busy, isError = duplicate,
                        supportingText = if (duplicate) ({ Text(stringResource(R.string.theme_duplicate)) }) else null)
                    Button(onClick = {
                        runAction(R.string.theme_save_error) {
                            store.addTheme(draft, name)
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
