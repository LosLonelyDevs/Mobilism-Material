package org.mobilism.material.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.mobilism.material.R
import org.mobilism.material.designsystem.LoadingState
import org.mobilism.material.designsystem.StoreCard
import org.mobilism.material.designsystem.StoreShape

@Composable
internal fun CategoryPosters(rows: List<CategoryBrowserRow>, state: CategoryState, query: String,
    grid: LazyGridState, modifier: Modifier, retry: () -> Unit, onGroup: (String) -> Unit,
    onCategory: (CategoryChoice) -> Unit) {
    LazyVerticalGrid(GridCells.Fixed(2), modifier, state = grid, contentPadding = PaddingValues(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.busy) item(span = { GridItemSpan(maxLineSpan) }) {
            LoadingState(stringResource(R.string.filter_loading_categories), Modifier.fillMaxWidth())
        }
        state.error?.let { error -> item(span = { GridItemSpan(maxLineSpan) }) { ErrorPanel(error, onRetry = retry) } }
        if (rows.isEmpty() && !state.busy && state.error == null) item(span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(if (query.isBlank()) R.string.home_empty_categories else R.string.filter_no_categories))
        }
        items(rows, key = { it.key }) { row ->
            val choice = row.choices.first()
            val group = row.group
            val seed = row.key.hashCode()
            val scheme = MaterialTheme.colorScheme
            val (container, ink) = when (Math.floorMod(seed, 3)) {
                0 -> scheme.primaryContainer to scheme.onPrimaryContainer
                1 -> scheme.tertiaryContainer to scheme.onTertiaryContainer
                else -> scheme.secondaryContainer to scheme.onSecondaryContainer
            }
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            StoreCard({ if (group != null) onGroup(group) else onCategory(choice) },
                Modifier.fillMaxWidth().aspectRatio(0.76f), container, ink, interaction) {
                Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                    lerp(container, ink, 0.08f), container))).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        val size = minOf(maxWidth, maxHeight)
                        StoreShape(seed, size, ink.copy(alpha = 0.10f), pressed = pressed) {
                            if (group != null) Icon(Icons.Outlined.Folder, null, Modifier.size(size * 0.54f))
                            else Icon(painterResource(categoryIcon(choice.forum?.id, choice.custom?.icon).drawable),
                                null, Modifier.size(size * 0.54f))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(group ?: choice.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (group != null) Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}
