package org.mobilism.material.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import org.mobilism.material.R
import org.mobilism.material.designsystem.AppIconButton
import org.mobilism.material.designsystem.ExpressiveButton

@Composable
internal fun DownloadsShortcut(onOpen: () -> Unit, onDismissTour: (() -> Unit)?) {
    val label = stringResource(R.string.settings_downloads)
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val anchor = if (onDismissTour == null) Modifier else Modifier.onGloballyPositioned { bounds = it.boundsInWindow() }
    AppIconButton(Icons.Outlined.Download, label, onOpen, Modifier.testTag("open-downloads").then(anchor))
    if (onDismissTour == null || bounds.isEmpty) return

    Dialog(onDismissRequest = onDismissTour, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        val top = with(LocalDensity.current) { bounds.bottom.toDp() }
        Box(Modifier.fillMaxSize()) {
            Surface(
                modifier = Modifier.absoluteOffset {
                    IntOffset((bounds.center.x - 24.dp.toPx()).roundToInt(), (bounds.center.y - 24.dp.toPx()).roundToInt())
                },
                shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                AppIconButton(Icons.Outlined.Download, label, { onDismissTour(); onOpen() },
                    Modifier.testTag("tour-downloads"))
            }
            Surface(
                modifier = Modifier.align(Alignment.TopEnd).padding(top = top + 12.dp, start = 16.dp, end = 16.dp)
                    .navigationBarsPadding().widthIn(max = 360.dp).fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.downloads_tour_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.downloads_tour_body), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ExpressiveButton(onDismissTour, Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.changelog_got_it))
                    }
                }
            }
        }
    }
}
