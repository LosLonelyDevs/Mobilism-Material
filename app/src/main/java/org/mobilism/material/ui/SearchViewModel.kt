package org.mobilism.material.ui


import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.mobilism.material.data.MobilismRepository
import org.mobilism.material.data.Release
import org.mobilism.material.data.SearchScope
import org.mobilism.material.data.SearchSort
import org.mobilism.material.data.ContentSection
import org.mobilism.material.data.FeedFilters

data class SearchState(
    val query: String = "", val submitted: String = "", val scope: SearchScope = SearchScope.All,
    val items: List<Release> = emptyList(), val page: Int = 0, val busy: Boolean = false,
    val canLoadMore: Boolean = true, val error: ScreenError? = null,
    val filters: FeedFilters = FeedFilters(), val awaitingMore: Boolean = false,
    val sortingMatches: Int? = null,
)

class SearchViewModel(
    private val repository: MobilismRepository,
    initialScope: SearchScope,
    initialQuery: String = "",
    initialFilters: Map<ContentSection, FeedFilters> = emptyMap(),
    private val onFiltersChanged: (ContentSection, FeedFilters) -> Unit = { _, _ -> },
    hideAdultContent: kotlinx.coroutines.flow.StateFlow<Boolean>? = null,
    private val customCategories: org.mobilism.material.data.CustomCategoryStore? = null,
    private val customCategoriesEnabled: kotlinx.coroutines.flow.StateFlow<Boolean>? = null,
    private val history: org.mobilism.material.settings.RecentSearches = org.mobilism.material.settings.RecentSearches(),
) : ViewModel() {
    val recentQueries = history.queries
    fun removeRecent(query: String) = history.remove(query)
    fun clearRecent() = history.clear()
    fun searchRecent(query: String) { editQuery(query); submit() }
    private val savedFilters = SearchScope.entries.associateWith { initialFilters[it.section] ?: FeedFilters() }.toMutableMap()
    private val mutableState = MutableStateFlow(SearchState(scope = initialScope, query = initialQuery,
        filters = effectiveFilters(initialScope)))
    val state = mutableState.asStateFlow()
    private val mutableCategories = MutableStateFlow(CategoryState(section = initialScope.section ?: ContentSection.Apps))
    val categories = mutableCategories.asStateFlow()
    private var categoryJob: Job? = null
    private var job: Job? = null
    private var pager: SortedSearchPager? = null

    init {
        if (customCategories != null && customCategoriesEnabled != null) {
            var previous = customCategories.state.value
            viewModelScope.launch {
                kotlinx.coroutines.flow.combine(customCategories.state, customCategoriesEnabled) { local, enabled ->
                    local to enabled
                }.collect { (local, _) ->
                    val snapshot = mutableState.value
                    savedFilters.replaceAll { scope, filters -> filters.copy(customCategoryIds =
                        scope.section?.let { local.retain(it, filters.customCategoryIds) } ?: emptySet()) }
                    val next = effectiveFilters(snapshot.scope)
                    if (next != snapshot.filters || (previous.items != local.items && next.customCategoryIds.isNotEmpty())) {
                        job?.cancel()
                        mutableState.value = SearchState(query = snapshot.query, submitted = snapshot.submitted,
                            scope = snapshot.scope, filters = next)
                        if (snapshot.submitted.isNotBlank()) loadMore()
                    }
                    previous = local
                }
            }
        }
        if (initialQuery.isNotBlank()) submit()
        hideAdultContent?.let { visibility ->
            var previous = visibility.value
            viewModelScope.launch {
                visibility.collect { hidden ->
                    if (hidden == previous) return@collect
                    previous = hidden
                    categoryJob?.cancel()
                    mutableCategories.value = CategoryState(section = mutableState.value.scope.section ?: ContentSection.Apps)
                    if (mutableState.value.submitted.isNotEmpty()) submit()
                }
            }
        }
    }

    fun editQuery(value: String) {
        if (value.isBlank()) {
            job?.cancel()
            pager = null
            mutableState.update { SearchState(query = value, scope = it.scope, filters = effectiveFilters(it.scope)) }
        } else mutableState.update { it.copy(query = value) }
    }

    private fun effectiveFilters(scope: SearchScope): FeedFilters = savedFilters.getValue(scope).let {
        if (customCategoriesEnabled?.value == true) it else it.copy(customCategoryIds = emptySet())
    }

    fun selectScope(scope: SearchScope) {
        if (scope == mutableState.value.scope) return
        val snapshot = mutableState.value
        job?.cancel()
        categoryJob?.cancel()
        mutableCategories.value = CategoryState(section = scope.section ?: ContentSection.Apps)
        mutableState.value = SearchState(query = snapshot.query, scope = scope, filters = effectiveFilters(scope))
        if (snapshot.submitted.isNotEmpty()) submit()
    }

    fun submit() {
        val snapshot = mutableState.value
        val query = snapshot.query.trim()
        if (job?.isActive == true && query == snapshot.submitted) return
        job?.cancel()
        val filters = if (snapshot.submitted.isNotBlank() && query != snapshot.submitted)
            effectiveFilters(snapshot.scope) else snapshot.filters
        mutableState.value = SearchState(query = snapshot.query, submitted = query, scope = snapshot.scope, filters = filters)
        if (query.isNotEmpty()) { history.record(query); loadMore() }
    }

    fun loadCategories() {
        val section = mutableState.value.scope.section ?: return
        if (categoryJob?.isActive == true || mutableCategories.value.items.isNotEmpty()) return
        categoryJob = viewModelScope.launch {
            mutableCategories.value = CategoryState(section = section, busy = true)
            try { mutableCategories.value = CategoryState(section, repository.categories(section)) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutableCategories.value = CategoryState(section, error = error.forScreen()) }
        }
    }

    fun applyFilters(filters: FeedFilters) {
        if (!filters.validDates || filters == mutableState.value.filters) return
        val snapshot = mutableState.value
        val defaults = filters.copy(searchSort = SearchSort.Activity)
        savedFilters[snapshot.scope] = if (customCategoriesEnabled?.value == true) defaults
            else defaults.copy(customCategoryIds = savedFilters.getValue(snapshot.scope).customCategoryIds)
        snapshot.scope.section?.let { onFiltersChanged(it, defaults) }
        job?.cancel()
        mutableState.value = SearchState(query = snapshot.query, submitted = snapshot.submitted, scope = snapshot.scope, filters = filters)
        if (snapshot.submitted.isNotBlank()) loadMore()
    }

    fun loadMore() {
        val snapshot = mutableState.value
        if (job?.isActive == true || snapshot.submitted.isBlank() || !snapshot.canLoadMore) return
        if (snapshot.page == 0) pager = SortedSearchPager(snapshot.filters.searchSort) { page ->
            repository.search(snapshot.submitted, snapshot.scope, page, snapshot.filters)
        }
        val currentPager = checkNotNull(pager)
        job = viewModelScope.launch {
            mutableState.update { it.copy(busy = true, error = null) }
            try {
                val page = currentPager.next { count -> mutableState.update { it.copy(sortingMatches = count) } }
                val items = (snapshot.items + page.items).distinctBy { it.id }
                mutableState.update { it.copy(items = items, page = page.lastPage ?: (snapshot.page + 1), busy = false, sortingMatches = null,
                    awaitingMore = page.items.isEmpty() && page.canLoadMore,
                    canLoadMore = page.canLoadMore && (page.items.isEmpty() || items.size > snapshot.items.size)) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutableState.update { it.copy(busy = false, sortingMatches = null, error = error.forScreen()) } }
        }
    }
}
