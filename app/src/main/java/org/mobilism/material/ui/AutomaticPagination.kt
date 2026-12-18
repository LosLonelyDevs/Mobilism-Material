package org.mobilism.material.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.mobilism.material.R
import org.mobilism.material.designsystem.ExpressiveButton

@Composable
internal fun rememberPageRequest(list: LazyListState, page: Int, count: Int, enabled: Boolean,
    onMore: () -> Unit): Boolean {
    val request by rememberUpdatedState(onMore)
    var waiting by remember(list, page, count, enabled) { mutableStateOf(false) }
    LaunchedEffect(list, page, count, enabled) {
        if (!enabled || page == 0 || count == 0) return@LaunchedEffect
        val readyAt = SystemClock.elapsedRealtime() + 3_000L
        fun nearEnd() = (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= count - 3
        while (true) {
            // A fling or accessibility scroll can finish between snapshots.
            var previous = list.layoutInfo.visibleItemsInfo.firstOrNull()
            snapshotFlow { list.layoutInfo }.first { layout ->
                val first = layout.visibleItemsInfo.firstOrNull() ?: return@first false
                val before = previous
                previous = first
                before != null && (first.index > before.index ||
                    (first.index == before.index && first.offset < before.offset)) &&
                    layout.visibleItemsInfo.last().index >= count - 3
            }
            waiting = true
            delay((readyAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            waiting = false
            if (nearEnd()) {
                request()
                break
            }
        }
    }
    return waiting
}

@Composable
internal fun NextPageIndicator(loading: Boolean) {
    // Reserve the button's space so a fast scroll doesn't leave it below the viewport.
    if (!loading) {
        Spacer(Modifier.height(54.dp))
        return
    }
    ExpressiveButton({}, Modifier.fillMaxWidth(), enabled = false) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(stringResource(R.string.home_loading), Modifier.padding(start = 8.dp))
    }
}
