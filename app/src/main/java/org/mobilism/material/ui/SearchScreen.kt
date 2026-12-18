package org.mobilism.material.ui

import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.mobilism.material.data.SearchScope
import org.mobilism.material.data.FeedFilters
import org.mobilism.material.designsystem.AppIconButton
import org.mobilism.material.designsystem.ExpressiveButton
import org.mobilism.material.designsystem.LoadingState

@Composable
private fun SearchScope.displayLabel() = section?.categorySectionLabel() ?: stringResource(R.string.search_all_releases)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    state: SearchState, onQuery: (String) -> Unit, onSubmit: () -> Unit,
    onScope: (SearchScope) -> Unit, onMore: () -> Unit, onRelease: (Long) -> Unit, onBack: () -> Unit,
    categories: CategoryState, onLoadCategories: () -> Unit, onFilters: (FeedFilters) -> Unit,
    customCategories: org.mobilism.material.data.CustomCategoryStore? = null,
    onManageCategories: () -> Unit = {},
    recentQueries: List<String> = emptyList(),
    onRecentQuery: (String) -> Unit = {},
    onRemoveRecent: (String) -> Unit = {},
    onClearRecent: () -> Unit = {},
    infiniteScroll: Boolean = false,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val list = rememberSaveable(state.submitted, state.scope, state.filters, saver = LazyListState.Saver) {
        LazyListState()
    }
    val automatic = infiniteScroll && !state.awaitingMore && state.items.isNotEmpty() &&
        state.submitted.isNotBlank() && state.query.trim() == state.submitted
    val waiting = rememberPageRequest(list, state.page, state.items.size,
        automatic && !state.busy && state.canLoadMore && state.error == null, onMore)
    var filters by remember { mutableStateOf(false) }
    var showReleaseFilters by remember { mutableStateOf(false) }
    val openFilters = { keyboard?.hide(); onLoadCategories(); showReleaseFilters = true }
    val submit = { keyboard?.hide(); onSubmit() }
    if (showReleaseFilters) CategoryFilterSheet(categories, state.filters, onLoadCategories, onFilters,
        onDismiss = { showReleaseFilters = false }, showCategories = state.scope.section != null, showSearchSort = true,
        customCategories = customCategories, onManageCategories = { showReleaseFilters = false; onManageCategories() })
    if (filters) {
        var selection by remember { mutableStateOf(state.scope) }
        FilterSheet(
            onDismiss = { filters = false }, onReset = { selection = SearchScope.All },
            onApply = { onScope(selection) }, applyEnabled = true,
        ) {
            item { FilterSectionHeader(stringResource(R.string.search_scope), stringResource(R.string.search_scope_hint)) }
            items(org.mobilism.material.data.Alphabetical.sorted(SearchScope.entries) { it.label }) { scope ->
                Surface(shape = MaterialTheme.shapes.large,
                    color = if (selection == scope) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.selectable(selection == scope, role = Role.RadioButton) { selection = scope }
                        .padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RadioButton(selection == scope, onClick = null)
                        Text(scope.displayLabel(), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { AppHeading(stringResource(R.string.feed_search), HeadingLevel.Page) },
            navigationIcon = { AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onBack) })
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                OutlinedTextField(
                    value = state.query, onValueChange = onQuery,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    label = { Text(stringResource(R.string.feed_search)) }, singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.Transparent),
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = { if (state.query.isNotEmpty()) AppIconButton(Icons.Outlined.Close, stringResource(R.string.language_search_clear), { onQuery("") }) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ExpressiveButton({ keyboard?.hide(); filters = true }, modifier = Modifier.weight(1f), compact = true,
                        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors()) {
                        Icon(Icons.Outlined.FilterList, null, Modifier.padding(end = 8.dp))
                        Text(state.scope.displayLabel())
                    }
                    ExpressiveButton(submit, compact = true, enabled = state.query.isNotBlank()) { Text(stringResource(R.string.search_title)) }
                    AppIconButton(Icons.Outlined.FilterList, stringResource(R.string.search_release_filters), openFilters)
                }
                val sorted = state.filters.searchSort != org.mobilism.material.data.SearchSort.Activity
                ActiveFilterSummary(state.filters, openFilters, { onFilters(FeedFilters()) }, categories.items, showSearchSort = sorted)
                LazyColumn(state = list, modifier = Modifier.weight(1f).testTag("search-results"),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp,
                        top = if (state.filters.isActive || sorted) 8.dp else 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.items, key = { it.id }) { release ->
                        ReleaseCard(release, MaterialTheme.colorScheme.primary) { onRelease(release.id) }
                    }
                    if (automatic && (waiting || state.busy)) item { NextPageIndicator(loading = true) }
                    else if (state.busy) item { LoadingState(state.sortingMatches?.let { pluralStringResource(R.plurals.search_checking_dates, it, it) }
                        ?: stringResource(R.string.search_searching), Modifier.fillMaxWidth()) }
                    state.error?.let { error -> item { ErrorPanel(error, onRetry = onMore) } }
                    if (!state.busy && !waiting && state.error == null && state.submitted.isNotBlank() && state.page > 0 && state.canLoadMore) item {
                        if (state.awaitingMore) Text(stringResource(R.string.search_no_recent_matches),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!automatic || !list.canScrollBackward)
                            ExpressiveButton(onMore, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.feed_more)) }
                        else NextPageIndicator(loading = false)
                    }
                    val showRecent = state.query.isBlank() && state.submitted.isBlank() && state.items.isEmpty() &&
                        !state.busy && state.error == null && recentQueries.isNotEmpty()
                    if (showRecent) {
                        item { Text(stringResource(R.string.search_recent_searches), style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary) }
                        items(recentQueries.take(10), key = { "recent:$it" }) { query ->
                            Row(Modifier.fillMaxWidth().animateItem().clip(MaterialTheme.shapes.large)
                                .clickable { keyboard?.hide(); onRecentQuery(query) }.padding(start = 16.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(query, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                AppIconButton(Icons.Outlined.Close, stringResource(R.string.search_remove_recent, query), { onRemoveRecent(query) })
                            }
                        }
                        item { TextButton(onClick = onClearRecent) { Text(stringResource(R.string.search_clear_all)) } }
                    }
                    if (!showRecent && !state.busy && state.error == null && state.items.isEmpty() && !state.awaitingMore) item {
                        Text(if (state.submitted.isEmpty()) stringResource(R.string.search_find_apps_games_and_books) else stringResource(R.string.search_no_results, state.submitted),
                            Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
