package org.mobilism.material.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow

@Composable
internal fun SettingsSubtitle(text: String, modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines: Int = 2) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall,
        color = color,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}
