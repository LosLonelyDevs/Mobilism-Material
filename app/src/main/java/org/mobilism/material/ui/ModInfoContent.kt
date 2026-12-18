package org.mobilism.material.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import org.mobilism.material.R

@Composable
internal fun ModInfoContent(html: String, baseUrl: String, onRelease: (Long) -> Unit, descriptionTitle: String? = null,
    section: ReleaseSection) {
    val modSection = section == ReleaseSection.Mod
    val formatting = LocalForumFormatting.current
    val parts = remember(html, baseUrl, formatting) {
        ModInfoFields.parse(html, baseUrl, formatting.markdown, formatting.imageLabel)
    }
    if (parts.isEmpty()) {
        ReleaseBody(html, baseUrl, onRelease, cleanUp = true, descriptionTitle = descriptionTitle, section = section)
        return
    }
    for ((index, part) in parts.withIndex()) {
        if (part !is ModInfoPart.Body && parts.getOrNull(index - 1) is ModInfoPart.Body) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        when (part) {
            is ModInfoPart.Body -> ReleaseBody(part.html, baseUrl, onRelease, cleanUp = true, allowMarkdown = false,
                descriptionTitle = descriptionTitle.takeIf { index == 0 }, section = section.takeUnless { modSection && index > 0 })
            is ModInfoPart.Densities -> ModInfoDropdown(stringResource(R.string.release_screen_densities),
                pluralStringResource(R.plurals.release_density_count, part.values.size, part.values.size),
                stringResource(R.string.release_dpi_values, part.values.joinToString(" · ")))
            is ModInfoPart.Architectures -> ModInfoDropdown(stringResource(R.string.release_architectures),
                pluralStringResource(R.plurals.release_architecture_count, part.values.size, part.values.size),
                part.values.joinToString(", "))
            is ModInfoPart.Languages -> if (part.expandable || modSection) {
                ModInfoDropdown(stringResource(R.string.release_languages),
                    pluralStringResource(R.plurals.release_locale_count, part.values.size, part.values.size),
                    part.values.joinToString(", "))
            } else ModInfoValue(stringResource(R.string.release_languages), part.values.joinToString(", "))
        }
    }
}

@Composable
private fun ModInfoValue(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ModInfoDropdown(label: String, summary: String, value: String) {
    var expanded by rememberSaveable(label, value) { mutableStateOf(false) }
    val state = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    val titleStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
    val summaryStyle = MaterialTheme.typography.bodyMedium
    val measurer = rememberTextMeasurer()
    Column {
        Surface(onClick = { expanded = !expanded }, color = Color.Transparent, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().semantics { stateDescription = state }) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                val required = measurer.measure(label, titleStyle, softWrap = false).size.width +
                    measurer.measure(summary, summaryStyle, softWrap = false).size.width +
                    with(androidx.compose.ui.platform.LocalDensity.current) {
                        16.dp.roundToPx() + 8.dp.roundToPx() + 20.dp.roundToPx()
                    }
                val showSummary = required <= constraints.maxWidth
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), style = titleStyle)
                    if (showSummary) {
                        Text(summary, Modifier.padding(start = 16.dp), style = summaryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null,
                        Modifier.size(20.dp), tint = MaterialTheme.colorScheme.secondary)
                }
            }
        }
        AnimatedVisibility(expanded) {
            Text(value, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), style = summaryStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
