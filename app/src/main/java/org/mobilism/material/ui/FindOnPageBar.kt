package org.mobilism.material.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import org.mobilism.material.R
import org.mobilism.material.designsystem.AppIconButton
import org.mobilism.material.designsystem.AppSearchField

@Composable
internal fun FindOnPageBar(query: String, onQuery: (String) -> Unit, position: Int, count: Int, searching: Boolean,
    onStep: (Int) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val close = { keyboard?.hide(); onClose() }
    BackHandler(onBack = close)
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    Column(Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppSearchField(query, onQuery, stringResource(R.string.find_on_page),
                searchIcon = Icons.Outlined.Search, onSearch = { onStep(1) },
                modifier = Modifier.weight(1f).focusRequester(focus))
            AppIconButton(Icons.Outlined.Close, stringResource(R.string.action_close), close)
        }
        if (searching && query.isNotBlank()) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (query.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
            val status = if (count == 0) stringResource(R.string.find_no_matches)
                else stringResource(R.string.find_position, position, count)
            Text(if (count == 0) status else stringResource(R.string.find_count, position, count),
                modifier = Modifier.weight(1f).padding(start = 16.dp).clearAndSetSemantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = status
                }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            AppIconButton(Icons.Outlined.ExpandLess, stringResource(R.string.find_previous), { onStep(-1) },
                enabled = count > 1)
            AppIconButton(Icons.Outlined.ExpandMore, stringResource(R.string.find_next), { onStep(1) },
                enabled = count > 1)
        }
    }
}
