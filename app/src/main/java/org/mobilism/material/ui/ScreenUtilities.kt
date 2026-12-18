package org.mobilism.material.ui

import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.mobilism.material.designsystem.AppTextButton
import kotlinx.coroutines.launch

@Composable
fun ErrorPanel(error: ScreenError, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null,
    onVerify: (() -> Unit)? = null) {
    val context = LocalContext.current
    val recovery = LocalConnectionRecovery.current
    val scope = rememberCoroutineScope()
    if (onVerify == null && recovery != null && error.verificationSite != null) {
        val completed by recovery.completed.collectAsState()
        val generation = completed[error.verificationSite] ?: 0
        var handled by remember(error) { mutableLongStateOf(generation) }
        LaunchedEffect(generation, error) {
            if (generation > handled) { handled = generation; onRetry?.invoke() }
        }
    }
    var verify by remember(error) { mutableStateOf(false) }
    if (verify) error.verificationSite?.let { site ->
        ConnectionVerification(site, onDismiss = { verify = false }, onContinue = {
            verify = false
            onRetry?.invoke()
        })
    }
    Surface(
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(error.message.ifBlank { stringResource(R.string.error_unexpected) }, style = MaterialTheme.typography.bodyMedium)
            if (onVerify != null) AppTextButton(stringResource(R.string.verification_verify_forum_access), onVerify)
            else if (error.verificationSite != null) AppTextButton(stringResource(R.string.verification_verify_connection), {
                if (recovery == null) verify = true
                else scope.launch { recovery.verifyManually(error.verificationSite) }
            })
            onRetry?.let { AppTextButton(stringResource(R.string.forum_comment_retry), it) }
            if (error.showNetworkSettings) AppTextButton(stringResource(R.string.action_open_app_permissions), {
                launch(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            })
        }
    }
}

fun openWeb(context: Context, url: String): Boolean {
    val uri = Uri.parse(url)
    if (uri.scheme !in listOf("https", "http") || uri.host.isNullOrBlank()) return false
    return launch(context, Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
}

internal val LocalLinkedTopicHandler = staticCompositionLocalOf<((org.mobilism.material.ReleaseLinks.Topic) -> Unit)?> { null }
internal val LocalForumLinkHandler = staticCompositionLocalOf<((String) -> Unit)?> { null }
internal val LocalAnnouncementLinkHandler = staticCompositionLocalOf<((Long, Long) -> Boolean)?> { null }
internal val LocalDownloadHelpHandler = staticCompositionLocalOf<(() -> Unit)?> { null }

internal fun forumBrowserIntent(url: String): Intent? {
    val uri = url.toUri()
    if (uri.scheme !in listOf("https", "http") || uri.host.isNullOrBlank()) return null
    // Resolve a browser by scheme, then deliver the original URL. Domain handlers cannot capture it.
    return Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).apply {
        selector = Intent(Intent.ACTION_VIEW, "${uri.scheme}:".toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
    }
}

internal fun openForumBrowser(context: Context, url: String): Boolean = forumBrowserIntent(url)?.let { launch(context, it) } ?: false

private fun launch(context: Context, intent: Intent): Boolean {
    return try { context.startActivity(intent); true }
    catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(context, context.getString(R.string.action_no_link_handler), Toast.LENGTH_SHORT).show()
        false
    }
}
