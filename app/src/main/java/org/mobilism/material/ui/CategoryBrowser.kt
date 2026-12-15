package org.mobilism.material.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.ui.platform.LocalContext
import org.mobilism.material.designsystem.AppIconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.mobilism.material.R
import org.mobilism.material.data.Alphabetical
import org.mobilism.material.data.CustomCategoryStore
import org.mobilism.material.data.FeedFilters
import org.mobilism.material.designsystem.LoadingState

internal data class CategoryBrowserRow(val group: String?, val choices: List<CategoryChoice>) {
    val key: String get() = group?.let { "group-$it" } ?: choices.first().key
}

internal fun categoryBrowserRows(choices: List<CategoryChoice>, query: String): List<CategoryBrowserRow> {
    val search = query.trim()
    val groups = choices.filter {
        it.name.contains(search, true) || it.forum?.group?.contains(search, true) == true
    }.groupBy { it.forum?.group?.takeIf(String::isNotBlank) }
    val rows = groups.flatMap { (group, items) ->
        if (group == null && groups.size > 1) items.map { CategoryBrowserRow(null, listOf(it)) }
        else listOf(CategoryBrowserRow(group, items))
    }
    return Alphabetical.sorted(rows) { it.group ?: it.choices.first().name }
}

@Composable
internal fun CategoryBrowser(state: CategoryState, store: CustomCategoryStore?, retry: () -> Unit,
    select: (FeedFilters) -> Unit) {
    var query by rememberSaveable(state.section) { mutableStateOf("") }
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("category-browser", android.content.Context.MODE_PRIVATE) }
    var posters by remember(preferences) { mutableStateOf(preferences.getBoolean("posters", false)) }
    var parent by rememberSaveable(state.section) { mutableStateOf<String?>(null) }
    var childQuery by rememberSaveable(state.section) { mutableStateOf("") }
    val custom = store?.state?.collectAsStateWithLifecycle()?.value
    val categories = localizedCategories(state.items)
    val choices = remember(categories, state.section, custom) {
        categoryChoices(categories, custom?.categories(state.section).orEmpty())
    }
    val active = parent?.takeIf { name -> posters && choices.any { it.forum?.group == name } }
    val groups = remember(choices, query) { categoryBrowserRows(choices, query) }
    val list = rememberLazyListState()
    val grid = rememberLazyGridState()
    val search = if (active == null) query else childQuery
    val selectChoice: (CategoryChoice) -> Unit = { choice ->
        select(FeedFilters(categoryIds = setOfNotNull(choice.forum?.id), customCategoryIds = setOfNotNull(choice.custom?.id)))
    }
    BackHandler(active != null) { parent = null }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(search, { if (active == null) query = it else childQuery = it }, Modifier.weight(1f),
                label = { Text(stringResource(R.string.filter_search_categories)) },
                shape = MaterialTheme.shapes.extraLarge, singleLine = true)
            AppIconButton(if (posters) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                stringResource(if (posters) R.string.category_view_list else R.string.category_view_posters), {
                    parent = null
                    posters = !posters
                    preferences.edit().putBoolean("posters", posters).apply()
                })
        }
        val listShape = MaterialTheme.shapes.large.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))
        val viewport = Modifier.fillMaxSize().padding(horizontal = 16.dp).clip(listShape)
        if (posters) {
            if (active != null) Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), { parent = null })
                Text(active, style = MaterialTheme.typography.titleLarge)
            }
            val tiles = remember(groups, choices, active, search) {
                if (active == null) groups.flatMap { row ->
                    if (row.group != null) listOf(row) else row.choices.map { CategoryBrowserRow(null, listOf(it)) }
                } else choices.filter { it.forum?.group == active && it.name.contains(search.trim(), true) }
                    .map { CategoryBrowserRow(null, listOf(it)) }
            }
            key(active) {
                CategoryPosters(tiles, state, search, if (active == null) grid else rememberLazyGridState(),
                    viewport, retry, onGroup = { childQuery = ""; parent = it }, onCategory = selectChoice)
            }
            return@Column
        }
        LazyColumn(viewport, state = list,
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.busy) item { LoadingState(stringResource(R.string.filter_loading_categories), Modifier.fillMaxWidth()) }
            state.error?.let { error -> item { ErrorPanel(error, onRetry = retry) } }
            if (groups.isEmpty() && !state.busy && state.error == null) item {
                Text(stringResource(if (query.isBlank()) R.string.home_empty_categories else R.string.filter_no_categories))
            }
            items(groups, key = { it.key }) { (group, choices) ->
                var expanded by rememberSaveable(query) { mutableStateOf(query.isNotBlank()) }
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column {
                        if (group != null) Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }
                            .heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(group, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                        }
                        if (group == null || expanded) choices.forEach { choice ->
                            Text(choice.name, Modifier.fillMaxWidth().clickable { selectChoice(choice) }
                                .heightIn(min = 48.dp).padding(start = if (group == null) 16.dp else 32.dp,
                                top = 12.dp, bottom = 12.dp, end = 16.dp))
                        }
                    }
                }
            }
        }
    }
}
