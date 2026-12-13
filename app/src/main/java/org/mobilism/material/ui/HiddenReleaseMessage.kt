package org.mobilism.material.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.mobilism.material.R
import org.mobilism.material.data.ContentSection
import org.mobilism.material.data.HiddenRelease

@Composable
internal fun HiddenReleaseMessage(item: HiddenRelease, modifier: Modifier, onUndo: () -> Unit, onFinished: () -> Unit) {
    val progress = remember { Animatable(0f) }
    var undone by remember { mutableStateOf(false) }
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(undone) {
        if (!undone) {
            progress.animateTo(1f, tween(750))
            delay(accessibility?.calculateRecommendedTimeoutMillis(5000L, containsText = true, containsControls = true) ?: 5000L)
        }
        progress.animateTo(0f, tween(750))
        onFinished()
    }
    Snackbar(
        modifier = modifier.navigationBarsPadding().padding(16.dp).graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * size.height
        }.semantics { liveRegion = LiveRegionMode.Polite },
        action = {
            TextButton(enabled = !undone, onClick = { undone = true; onUndo() }) {
                Text(stringResource(R.string.action_undo))
            }
        },
    ) {
        Text(stringResource(if (item.section == ContentSection.Apps) R.string.hidden_app_message
            else R.string.hidden_release_message))
    }
}
