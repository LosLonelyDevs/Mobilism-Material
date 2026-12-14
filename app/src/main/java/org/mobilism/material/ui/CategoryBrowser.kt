package org.mobilism.material.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.mobilism.material.R
import org.mobilism.material.data.CustomCategoryStore
import org.mobilism.material.data.FeedFilters
import org.mobilism.material.designsystem.LoadingState

@Composable
internal fun CategoryBrowser(state: CategoryState, store: CustomCategoryStore?, retry: () -> Unit,
    select: (FeedFilters) -> Unit) {
    var query by rememberSaveable(state.section) { mutableStateOf("") }
    val custom = store?.state?.collectAsStateWithLifecycle()?.value
    val device = stringResource(R.string.category_device)
    val categories = localizedCategories(state.items)
    val groups = remember(categories, state.section, custom, query, device) {
        val search = query.trim()
        categoryChoices(categories, custom?.categories(state.section).orEmpty())
            .filter { it.name.contains(search, true) || it.group(device).orEmpty().contains(search, true) }
            .groupBy { it.group(device)?.takeIf(String::isNotBlank) }
            .entries.sortedBy { it.key?.lowercase() }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(16.dp),
            label = { Text(stringResource(R.string.filter_search_categories)) },
            shape = MaterialTheme.shapes.extraLarge, singleLine = true)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.busy) item { LoadingState(stringResource(R.string.filter_loading_categories), Modifier.fillMaxWidth()) }
            state.error?.let { error -> item { ErrorPanel(error, onRetry = retry) } }
            if (groups.isEmpty() && !state.busy && state.error == null) item {
                Text(stringResource(if (query.isBlank()) R.string.home_empty_categories else R.string.filter_no_categories))
            }
            items(groups, key = { "group-${it.key.orEmpty()}" }) { (group, choices) ->
                var expanded by rememberSaveable(query) { mutableStateOf(query.isNotBlank()) }
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column {
                        if (group != null) Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }
                            .heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(group, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                        }
                        if (group == null || expanded) choices.forEach { choice ->
                            Text(choice.name, Modifier.fillMaxWidth().clickable {
                                select(FeedFilters(categoryIds = setOfNotNull(choice.forum?.id),
                                    customCategoryIds = setOfNotNull(choice.custom?.id)))
                            }.heightIn(min = 48.dp).padding(start = if (group == null) 16.dp else 32.dp,
                                top = 12.dp, bottom = 12.dp, end = 16.dp))
                        }
                    }
                }
            }
        }
    }
}
