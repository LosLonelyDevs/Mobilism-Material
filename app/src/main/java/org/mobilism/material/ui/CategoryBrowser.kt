package org.mobilism.material.ui

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.mobilism.material.R
import org.mobilism.material.data.Alphabetical
import org.mobilism.material.data.CustomCategoryStore
import org.mobilism.material.data.FeedFilters
import org.mobilism.material.designsystem.LoadingState
import org.mobilism.material.designsystem.LocalAppTheme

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
    val groups = remember(choices, query) {
        categoryBrowserRows(choices, query).flatMap { row ->
            if (row.group != null) listOf(row) else row.choices.map { CategoryBrowserRow(null, listOf(it)) }
        }
    }
    val theme = LocalAppTheme.current
    val palette = remember(theme) { categoryPalette(theme) }
    val colors = remember(choices, state.items, palette) { categoryColors(choices, state.items, palette) }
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
                if (active == null) groups
                else choices.filter { it.forum?.group == active && it.name.contains(search.trim(), true) }
                    .map { CategoryBrowserRow(null, listOf(it)) }
            }
            key(active) {
                CategoryPosters(tiles, colors, state, search, if (active == null) grid else rememberLazyGridState(),
                    viewport, retry, onGroup = { childQuery = ""; parent = it }, onCategory = selectChoice)
            }
            return@Column
        }
        LazyColumn(viewport.background(MaterialTheme.colorScheme.surfaceContainer), state = list) {
            if (state.busy) item { LoadingState(stringResource(R.string.filter_loading_categories), Modifier.fillMaxWidth()) }
            state.error?.let { error -> item { ErrorPanel(error, onRetry = retry) } }
            if (groups.isEmpty() && !state.busy && state.error == null) item {
                Text(stringResource(if (query.isBlank()) R.string.home_empty_categories else R.string.filter_no_categories))
            }
            items(groups, key = { it.key }) { row ->
                var expanded by rememberSaveable(query) { mutableStateOf(query.isNotBlank()) }
                if (row.group != null) {
                    CategoryLine(row.group, colors.getValue(row.key), count = row.choices.size,
                        expanded = expanded) { expanded = !expanded }
                }
                if (row.group == null || expanded) {
                    row.choices.forEach { choice ->
                        CategoryLine(choice.name, colors.getValue(choice.key), choice, nested = row.group != null) {
                            selectChoice(choice)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CategoryGlyph(choice: CategoryChoice?, tone: CategoryColors, modifier: Modifier) {
    if (choice == null) Icon(Icons.Outlined.Folder, null, modifier, tint = tone.icon)
    else Icon(painterResource(categoryIcon(choice.forum?.id, choice.custom?.icon).drawable), null,
        modifier, tint = tone.icon)
}

@Composable
private fun CategoryLine(name: String, tone: CategoryColors, choice: CategoryChoice? = null,
    nested: Boolean = false, count: Int = 0, expanded: Boolean = false, onClick: () -> Unit) {
    val inset = if (nested) 36.dp else 12.dp
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick)
        .padding(start = inset, end = 16.dp, top = 9.dp, bottom = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).background(tone.badge, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
            CategoryGlyph(choice, tone, Modifier.size(23.dp))
        }
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface)
        if (choice == null) Text(count.toString(), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        val arrow = when {
            choice != null -> Icons.AutoMirrored.Outlined.KeyboardArrowRight
            expanded -> Icons.Outlined.ExpandLess
            else -> Icons.Outlined.ExpandMore
        }
        Icon(arrow, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(Modifier.padding(start = inset + 50.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}
