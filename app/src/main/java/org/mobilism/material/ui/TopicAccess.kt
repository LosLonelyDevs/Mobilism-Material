package org.mobilism.material.ui

import android.app.Application
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import org.mobilism.material.R
import org.mobilism.material.data.ApiFailure
import org.mobilism.material.data.FailureKind
import org.mobilism.material.data.ForumTopicLogin
import org.mobilism.material.data.TopicContent

internal class TopicAccess : ViewModel() {
    private class Pending(val login: ForumTopicLogin, val answer: CompletableDeferred<TopicContent?> = CompletableDeferred())
    private var pending by mutableStateOf<Pending?>(null)

    suspend fun open(app: Application, load: suspend () -> TopicContent): TopicContent = try {
        load()
    } catch (login: ForumTopicLogin) {
        val request = Pending(login)
        pending = request
        try {
            request.answer.await() ?: throw ApiFailure(FailureKind.Credentials, app.getString(R.string.topic_forum_login))
        } finally {
            if (pending === request) pending = null
        }
    }

    @Composable
    fun Prompt() {
        val request = pending ?: return
        val url = request.login.url
        val cancel = { request.answer.complete(null); Unit }
        if (remember { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }) {
            ForumAccessVerification(url, onRead = { html ->
                request.login.read(html)?.let { request.answer.complete(it) } ?: false
            }, onDismiss = cancel, topicLogin = true, keepSession = LocalThanksSession.current?.let { it::connect })
        } else {
            val context = LocalContext.current
            AlertDialog(onDismissRequest = cancel, text = { Text(stringResource(R.string.topic_forum_login)) },
                confirmButton = {
                    TextButton(onClick = { openForumBrowser(context, url); cancel() }) {
                        Text(stringResource(R.string.release_open_browser))
                    }
                }, dismissButton = { TextButton(onClick = cancel) { Text(stringResource(R.string.forum_comment_cancel)) } })
        }
    }
}
