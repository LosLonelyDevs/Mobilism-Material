package org.mobilism.material.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.mobilism.material.R

@Composable
internal fun SettingsList(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(),
    topPadding: Dp = 16.dp, content: LazyListScope.() -> Unit) {
    // Keep the existing top gap outside the scrollable area while the strand is present.
    val fixedTop = if (hasHolidayLights()) topPadding else 0.dp
    LazyColumn(modifier.padding(top = fixedTop), state = state,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = topPadding - fixedTop, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
}

@Composable
internal fun SettingsSectionLabel(title: String, modifier: Modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)) {
    Text(title, modifier.semantics { heading() },
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsExpandableSection(title: String, initiallyExpanded: Boolean = true, content: @Composable () -> Unit) {
    var expanded by rememberSaveable(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    val stateLabel = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    val motion = MaterialTheme.motionScheme
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, motion.fastSpatialSpec())
    Column {
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button) { expanded = !expanded }
            .semantics {
                heading()
                stateDescription = stateLabel
            }
            .heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            SettingsSectionLabel(title, Modifier.weight(1f))
            Icon(Icons.Outlined.ExpandMore, null, Modifier.rotate(rotation), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(expanded, enter = expandVertically(motion.defaultSpatialSpec()),
            exit = shrinkVertically(motion.defaultSpatialSpec())) { content() }
    }
}

@Composable
internal fun SettingsTitle(title: String, modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleSmall) {
    Text(title, modifier.semantics { heading() }, style = style, color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun SettingsNavigationRow(title: String, description: String?, icon: ImageVector, onClick: () -> Unit) {
    SettingsRow(title, description, icon, Modifier.clickable(role = Role.Button, onClick = onClick))
}

@Composable
internal fun SettingsToggleRow(title: String, description: String?, icon: ImageVector?,
    checked: Boolean, modifier: Modifier = Modifier, subtitleLines: Int = 2, onCheckedChange: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    SettingsRow(title, description, icon, modifier.toggleable(checked, role = Role.Switch) { next ->
        haptics.performHapticFeedback(if (next) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        onCheckedChange(next)
    },
        subtitleLines = subtitleLines) {
        Switch(checked, onCheckedChange = null, thumbContent = if (checked) {
            { Icon(Icons.Outlined.Check, null, Modifier.size(SwitchDefaults.IconSize)) }
        } else null)
    }
}

@Composable
internal fun AppearanceToggle(title: String, description: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit,
    subtitleLines: Int = 1) {
    SettingsToggleRow(title, description, null, checked, Modifier.semantics { contentDescription = title },
        subtitleLines, onCheckedChange)
}

@Composable
internal fun SettingsPercentSlider(label: String, value: Int, range: IntProgression, onChange: (Int) -> Unit,
    displayPercent: Int = value) {
    val percent = stringResource(R.string.snow_percent, displayPercent)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(percent, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        SettingsSlider(label, value, range, onChange, percent)
    }
}

@Composable
internal fun SettingsSlider(label: String, value: Int, range: IntProgression, onChange: (Int) -> Unit,
    valueDescription: String) {
    Slider(value = value.toFloat(), onValueChange = {
        onChange(range.first + ((it - range.first) / range.step).roundToInt() * range.step)
    },
        modifier = Modifier.padding(horizontal = 16.dp).semantics {
            contentDescription = label
            stateDescription = valueDescription
        },
        valueRange = range.first.toFloat()..range.last.toFloat(), steps = range.count() - 2)
}

@Composable
internal fun SettingsRow(title: String, description: String?, icon: ImageVector?, modifier: Modifier,
    leading: @Composable () -> Unit = {
        if (icon != null) Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
    },
    subtitleLines: Int = 2, trailing: @Composable () -> Unit = { Icon(Icons.Outlined.ChevronRight, null) }) {
    Row(Modifier.clip(MaterialTheme.shapes.large).then(modifier).fillMaxWidth().heightIn(min = 72.dp)
        .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        leading()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SettingsTitle(title)
            description?.let { SettingsSubtitle(it, maxLines = subtitleLines) }
        }
        trailing()
    }
}
