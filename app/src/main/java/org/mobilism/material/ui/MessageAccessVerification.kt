package org.mobilism.material.ui

import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import android.net.Uri
import android.os.Message
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.mobilism.material.data.VerificationSite

@Composable
internal fun MessageAccessVerification(onDismiss: () -> Unit, onContinue: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
                Text(stringResource(R.string.verification_verify_message_access), Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.verification_return_messages),
                    Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium)
                Row {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.forum_comment_cancel)) }
                    TextButton(onClick = { CookieManager.getInstance().flush(); onContinue() },
                        modifier = Modifier.testTag("continue-message-verification")) { Text(stringResource(R.string.verification_continue)) }
                }
                VerificationBrowserPane(modifier = Modifier.weight(1f).fillMaxWidth(), factory = { context, onPageVisible -> org.mobilism.material.data.AppHttp.webView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : VerificationPageClient(onPageVisible) {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            request.isForMainFrame && (request.method != "GET" || !acceptsMessageVerificationUrl(request.url))
                        override fun onFormResubmission(view: WebView, dontResend: Message, resend: Message) { dontResend.sendToTarget() }
                    }
                    // The app API has its own clearance. No account token or message text enters this browser.
                    loadUrl(VerificationSite.App.url)
                } }, onRelease = { view -> view.stopLoading(); view.destroy() })
            }
        }
    }
}

internal fun acceptsMessageVerificationUrl(uri: Uri): Boolean =
    acceptsConnectionVerificationUrl(uri, VerificationSite.App)
