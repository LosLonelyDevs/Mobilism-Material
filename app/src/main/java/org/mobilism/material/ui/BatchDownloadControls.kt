package org.mobilism.material.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.mobilism.material.R
import org.mobilism.material.data.Release
import org.mobilism.material.downloads.FollowedUpdateDownloads
import org.mobilism.material.downloads.ReleaseDownloads
import org.mobilism.material.settings.DownloadPreferences

@Composable
internal fun BatchDownloadControls(updates: List<Release>, owner: String, preferences: DownloadPreferences, onRelease: (Long) -> Unit) {
    val context = LocalContext.current.applicationContext
    val work by remember(context, owner) {
        WorkManager.getInstance(context).getWorkInfosByTagFlow(FollowedUpdateDownloads.accountTag(owner))
            .map(FollowedUpdateDownloads::byRelease)
    }.collectAsStateWithLifecycle(initialValue = emptyMap())
    val scope = rememberCoroutineScope()
    val askNotifications = rememberDownloadNotificationRequest()
    var submitting by remember { mutableStateOf(false) }
    var queueError by remember { mutableStateOf(false) }
    var showFailures by remember { mutableStateOf(false) }
    val failed = updates.filter { work[it.id]?.state == WorkInfo.State.FAILED }
    val pending = updates.count { work[it.id]?.state?.isFinished == false }
    val saved = updates.count { work[it.id]?.state == WorkInfo.State.SUCCEEDED }
    val folder = preferences.downloadFolder?.takeIf { preferences.internalDownloads }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(enabled = !submitting && folder != null && updates.any { FollowedUpdateDownloads.eligible(work[it.id]) },
                onClick = {
                    if (folder != null && !submitting) {
                        submitting = true
                        queueError = false
                        askNotifications()
                        scope.launch {
                            try { ReleaseDownloads.enqueueUpdates(context, updates, owner, folder, preferences.extractZips) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { queueError = true }
                            finally { submitting = false }
                        }
                    }
                }) {
                Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.batch_download_all))
            }
            if (pending > 0) Text(pluralStringResource(R.plurals.batch_pending, pending, pending), style = MaterialTheme.typography.labelMedium)
            if (saved > 0) Text(pluralStringResource(R.plurals.batch_saved, saved, saved), style = MaterialTheme.typography.labelMedium)
            if (failed.isNotEmpty()) TextButton(onClick = { showFailures = true }) {
                Text(pluralStringResource(R.plurals.batch_failed, failed.size, failed.size))
            }
        }
        if (folder == null) SettingsSubtitle(stringResource(R.string.batch_choose_folder))
        if (queueError) Text(stringResource(R.string.batch_queue_error), color = MaterialTheme.colorScheme.error)
    }
    if (showFailures && failed.isNotEmpty()) AlertDialog(onDismissRequest = { showFailures = false },
        title = { Text(stringResource(R.string.batch_failed_updates)) },
        text = {
            LazyColumn {
                items(failed, key = { it.id }) { release ->
                    TextButton(onClick = { showFailures = false; onRelease(release.id) }) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(release.appTitle.name)
                            Text(work[release.id]?.outputData?.getString("status") ?: stringResource(R.string.download_failed),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { showFailures = false }) { Text(stringResource(android.R.string.ok)) } })
}
