package org.mobilism.material.ui

import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.mobilism.material.data.DiscussionTopic
import org.mobilism.material.data.DownloadHelp
import org.mobilism.material.designsystem.AppIconButton
import org.mobilism.material.designsystem.LoadingState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadHelpScreen(load: suspend () -> DiscussionTopic, onBack: () -> Unit, onRelease: (Long) -> Unit) {
    val context = LocalContext.current
    var topic by remember { mutableStateOf<DiscussionTopic?>(null) }
    var error by remember { mutableStateOf<ScreenError?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var gallery by remember { mutableStateOf<Int?>(null) }
    var verify by remember { mutableStateOf(false) }
    var canVerify by remember { mutableStateOf(false) }
    val blocks = remember(topic) { topic?.let { DownloadHelpContent.parse(it.contentHtml, it.browserUrl) }.orEmpty() }
    LaunchedEffect(attempt) {
        error = null
        try { topic = load() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            error = failure.forScreen()
            verify = error?.verificationSite == org.mobilism.material.data.VerificationSite.Forum
            canVerify = verify || (failure as? org.mobilism.material.data.ApiFailure)?.httpStatus == 403
        }
    }
    if (verify) ForumAccessVerification(DownloadHelp.URL, onRead = { html ->
        runCatching { DownloadHelp.parse(html) }.getOrNull()?.let { topic = it; error = null; true } ?: false
    }, onDismiss = { verify = false })
    gallery?.let { index -> topic?.let { ReleaseImageViewer(it.images, index, onDismiss = { gallery = null }) } }
    Scaffold(topBar = {
        TopAppBar(title = { AppHeading(stringResource(R.string.download_help_title), HeadingLevel.Page) },
            navigationIcon = { AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onBack) },
            actions = { AppIconButton(Icons.Outlined.OpenInBrowser, stringResource(R.string.release_open_browser), { openForumBrowser(context, DownloadHelp.URL) }) })
    }) { insets ->
        LazyColumn(Modifier.padding(insets), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            error?.let { item { ErrorPanel(it, onRetry = { attempt++ },
                onVerify = if (canVerify) ({ verify = true }) else null) } }
            if (topic == null && error == null) item { LoadingState(stringResource(R.string.download_help_loading)) }
            topic?.let { article ->
                item { androidx.compose.material3.Text(article.title,
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant) }
                itemsIndexed(blocks) { index, block ->
                    DownloadHelpBlock(block, index.toString(), article.browserUrl, onRelease,
                        onImage = { url -> gallery = article.images.indexOf(url).takeIf { it >= 0 } })
                }
            }
        }
    }
}
