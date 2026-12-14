package org.mobilism.material.ui

import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.mobilism.material.data.SearchSort
import org.mobilism.material.data.Alphabetical

@Composable
internal fun SearchSortOptions(selected: SearchSort, onSelect: (SearchSort) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppHeading(stringResource(R.string.search_sort_search_results), HeadingLevel.Section, style = MaterialTheme.typography.titleLarge)
        Alphabetical.sorted(SearchSort.entries) { it.label }.forEach { sort ->
            Surface(shape = MaterialTheme.shapes.large, color = if (sort == selected)
                MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().selectable(sort == selected, role = Role.RadioButton,
                    onClick = { onSelect(sort) }).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RadioButton(selected = sort == selected, onClick = null)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(when (sort) {
                            SearchSort.Newest -> R.string.filter_sort_newest
                            SearchSort.Oldest -> R.string.filter_sort_oldest
                            SearchSort.Activity -> R.string.filter_sort_activity
                        }), style = MaterialTheme.typography.titleMedium)
                        Text(when (sort) {
                            SearchSort.Newest -> stringResource(R.string.search_post_date_newest_first)
                            SearchSort.Oldest -> stringResource(R.string.search_post_date_oldest_first)
                            SearchSort.Activity -> stringResource(R.string.search_most_recent_reply_or_post)
                        }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Text(stringResource(R.string.search_post_date_limit),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
