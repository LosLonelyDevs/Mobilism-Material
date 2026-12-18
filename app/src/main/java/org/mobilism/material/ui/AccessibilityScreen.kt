package org.mobilism.material.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.mobilism.material.R
import org.mobilism.material.designsystem.AppIconButton
import org.mobilism.material.designsystem.AppTextButton
import org.mobilism.material.settings.AppearanceState
import org.mobilism.material.settings.AppearanceStore
import org.mobilism.material.settings.HapticLevel
import org.mobilism.material.settings.SnowSettings
import org.mobilism.material.settings.textSizeRange

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccessibilityScreen(state: AppearanceState, store: AppearanceStore, onBack: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val holidaySnowAvailable = LocalHolidaySnowAvailable.current
    val textSize = stringResource(R.string.accessibility_text_size)
    var preview by remember { mutableStateOf<HapticLevel?>(null) }
    LaunchedEffect(state.hapticLevel, preview) {
        if (preview == state.hapticLevel) {
            if (preview != HapticLevel.Off) haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
            preview = null
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { AppHeading(stringResource(R.string.settings_accessibility), HeadingLevel.Page) },
            navigationIcon = { AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onBack) })
    }) { padding ->
        SettingsList(Modifier.padding(padding)) {
            item("text-size-heading") { SettingsSectionLabel(textSize) }
            item("text-size") {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(Modifier.padding(vertical = 12.dp)) {
                        SettingsSlider(textSize, state.textSizePercent, textSizeRange, store::setTextSizePercent,
                            stringResource(R.string.snow_percent, state.textSizePercent))
                        AppTextButton(stringResource(R.string.settings_system_default), { store.setTextSizePercent(100) },
                            modifier = Modifier.align(Alignment.End).padding(horizontal = 8.dp),
                            enabled = state.textSizePercent != 100)
                    }
                }
            }
            item("haptics-heading") { SettingsSectionLabel(stringResource(R.string.accessibility_haptics)) }
            item("haptics") {
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HapticLevel.entries.forEach { level ->
                        val selected = level == state.hapticLevel
                        val label = stringResource(when (level) {
                            HapticLevel.Off -> R.string.haptics_off
                            HapticLevel.Light -> R.string.haptics_light
                            HapticLevel.Standard -> R.string.haptics_standard
                            HapticLevel.Strong -> R.string.haptics_strong
                        })
                        Surface(shape = MaterialTheme.shapes.large, color = if (selected)
                            MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
                            SettingsRow(label, null, null, Modifier.selectable(selected, role = Role.RadioButton) {
                                store.setHapticLevel(level)
                                preview = level
                            }, leading = { RadioButton(selected, onClick = null) }, trailing = {})
                        }
                    }
                }
            }
            item("motion-heading") { SettingsSectionLabel(stringResource(R.string.appearance_motion)) }
            item("reduce-motion") {
                AppearanceToggle(stringResource(R.string.appearance_reduce_motion), stringResource(R.string.appearance_reduce_motion_summary),
                    state.reduceMotion, store::reduceMotion)
            }
            if (holidaySnowAvailable) {
                item("snow") {
                    AppearanceToggle(stringResource(R.string.appearance_holiday_snow), null, state.holidaySnow, store::setHolidaySnow)
                }
                if (state.holidaySnow) {
                    item("snow-opacity") {
                        SettingsPercentSlider(stringResource(R.string.snow_opacity), state.snow.opacity,
                            SnowSettings.opacityRange, store::setSnowOpacity)
                    }
                    item("snow-volume") {
                        SettingsPercentSlider(stringResource(R.string.snow_volume), state.snow.volume,
                            SnowSettings.volumeRange, store::setSnowVolume, state.snow.volumePercent)
                    }
                }
                item("lights") {
                    AppearanceToggle(stringResource(R.string.holiday_lights), null, state.snow.lights, store::setHolidayLights)
                }
            }
        }
    }
}
