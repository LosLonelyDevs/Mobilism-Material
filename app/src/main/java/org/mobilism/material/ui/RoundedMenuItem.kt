package org.mobilism.material.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.mobilism.material.data.DebridState
import org.mobilism.material.designsystem.AppIconButton

internal fun DebridState.supportLabel(url: String): String? = supporting(url)
    .map { it.provider.label }.takeIf { it.isNotEmpty() }?.joinToString(" · ")

@Composable
internal fun RoundedDropdownMenu(
    expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit,
) {
    // Android popups create a new view with the device's text size and haptics.
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    DropdownMenu(expanded, onDismissRequest, modifier, shape = MaterialTheme.shapes.extraLarge) {
        CompositionLocalProvider(LocalDensity provides density, LocalHapticFeedback provides haptics, content = content)
    }
}

@Composable
internal fun RoundedMenuRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun Modifier.menuSurface(accent: Color, plain: Boolean = false): Modifier {
    val colors = MaterialTheme.colorScheme
    return clip(MaterialTheme.shapes.large)
        .background(if (plain) colors.surface else lerp(colors.surfaceContainerHighest, accent, 0.12f))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RowScope.RoundedMenuIcon(label: String, icon: ImageVector, accent: Color, onClick: () -> Unit) {
    // TooltipBox applies its modifier to an inner anchor, outside the row's measurement.
    Box(Modifier.weight(1f)) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = { PlainTooltip { Text(label) } },
            state = rememberTooltipState(),
        ) {
            CompositionLocalProvider(LocalContentColor provides accent) {
                AppIconButton(icon, label, onClick, Modifier.fillMaxWidth().menuSurface(accent))
            }
        }
    }
}

@Composable
internal fun RoundedMenuItem(
    label: String, onClick: () -> Unit, accent: Color,
    modifier: Modifier = Modifier, icon: ImageVector? = null, supportLabel: String? = null,
    singleLine: Boolean = false, compact: Boolean = false,
    labelColor: Color = Color.Unspecified,
) {
    val colors = MaterialTheme.colorScheme
    val stacked = compact && LocalDensity.current.fontScale > 1.2f
    DropdownMenuItem(
        modifier = modifier.fillMaxWidth()
            .then(if (compact) Modifier.fillMaxHeight() else Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            .menuSurface(accent, plain = supportLabel != null).heightIn(min = 56.dp),
        contentPadding = if (compact) PaddingValues(horizontal = 10.dp) else MenuDefaults.DropdownMenuItemContentPadding,
        text = {
            Column(
                modifier = if (stacked) Modifier.fillMaxWidth().padding(vertical = 8.dp) else Modifier,
                horizontalAlignment = if (stacked) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (stacked && icon != null) Icon(icon, null, tint = accent)
                Text(label, style = MaterialTheme.typography.titleSmall,
                    color = if (supportLabel != null) accent else labelColor,
                    maxLines = if (singleLine) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                supportLabel?.let { Text(it, style = if (singleLine) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                    color = colors.tertiary,
                    maxLines = if (singleLine) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis) }
            }
        },
        leadingIcon = icon?.takeUnless { stacked }?.let { { Icon(it, null, tint = accent) } },
        onClick = onClick,
    )
}
