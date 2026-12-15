package org.mobilism.material.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import org.mobilism.material.designsystem.AppSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import org.mobilism.material.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CollapsibleSection(
    id: String, title: String, icon: ImageVector, accent: Color,
    initiallyExpanded: Boolean = true, headingLevel: HeadingLevel = HeadingLevel.Section,
    headingStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleLarge,
    headingColor: Color = Color.Unspecified,
    expanded: Boolean? = null, onExpandedChange: ((Boolean) -> Unit)? = null,
    compactHeaderBottom: Boolean = false,
    collapsedSubtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var localExpanded by rememberSaveable(id, initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    val isExpanded = expanded ?: localExpanded
    val expansionDescription = stringResource(if (isExpanded) R.string.state_expanded else R.string.state_collapsed)
    val compact = isExpanded && compactHeaderBottom
    val rotation by animateFloatAsState(if (isExpanded) 180f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(), label = "section chevron")
    AppSurface(
        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        color = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, accent, 0.08f),
    ) {
        Column {
            Column(
                Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 64.dp)
                    .semantics { stateDescription = expansionDescription }
                    .clickable(role = Role.Button, onClick = {
                        if (onExpandedChange != null) onExpandedChange(!isExpanded) else localExpanded = !isExpanded
                    }).padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = if (compact) 8.dp else 20.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(icon, null, Modifier.size(24.dp), tint = accent)
                    AppHeading(title, headingLevel, Modifier.weight(1f), style = headingStyle, color = headingColor)
                    Icon(Icons.Outlined.ExpandMore, null, Modifier.rotate(rotation), tint = accent)
                }
                if (!isExpanded && !collapsedSubtitle.isNullOrBlank()) {
                    Text(collapsedSubtitle, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 5,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            ) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            }
        }
    }
}
