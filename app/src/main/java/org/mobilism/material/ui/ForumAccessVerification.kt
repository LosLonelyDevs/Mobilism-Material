package org.mobilism.material.ui

import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import android.net.Uri
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONTokener
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.mobilism.material.data.AppHttp

internal val LocalForumVerificationBrowser = staticCompositionLocalOf<(Context) -> WebView> { org.mobilism.material.data.AppHttp::webView }

@Composable
internal fun ForumAccessVerification(url: String, onRead: (String) -> Boolean, onDismiss: () -> Unit,
    topicLogin: Boolean = false, thanksLogin: Boolean = false,
    keepSession: ((androidx.webkit.Profile) -> Unit)? = null,
    load: (WebView, String) -> Unit = { view, target -> view.loadUrl(target) }) {
    val read by rememberUpdatedState(onRead)
    val dismiss by rememberUpdatedState(onDismiss)
    val target = remember(url) { Uri.parse(url) }
    val profile = remember(url) { if (topicLogin) "topic-" + java.util.UUID.randomUUID() else null }
    val createBrowser: (Context) -> WebView = if (profile == null) LocalForumVerificationBrowser.current else { context ->
        AppHttp.webView(context) { view ->
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) throw UnsupportedOperationException()
            val store = ProfileStore.getInstance()
            // Loaded profiles can stay in use until the WebView process exits.
            store.allProfileNames.filter { it.startsWith("topic-") }.forEach { name ->
                try { store.deleteProfile(name) } catch (_: IllegalStateException) { /* Still loaded. */ }
            }
            WebViewCompat.setProfile(view, profile)
        }
    }
    var browser by remember { mutableStateOf<WebView?>(null) }
    var complete by remember { mutableStateOf(false) }
    fun forum(uri: Uri): Boolean = uri.scheme == "https" && uri.host == "forum.mobilism.org" &&
        uri.userInfo == null && uri.port in listOf(-1, 443)
    fun accepts(uri: Uri): Boolean = forum(uri) && uri.path == target.path &&
        listOf("u", "t").all { target.getQueryParameter(it)?.let { expected -> uri.getQueryParameter(it) == expected } ?: true }
    fun readPage(view: WebView) {
        if (complete || view.url?.let { accepts(Uri.parse(it)) } != true) return
        val guard = if (topicLogin) "if(!document.querySelector('.postbody .content') || document.querySelector('input[type=password]'))return null;" else ""
        view.evaluateJavascript("(function(){${guard}var html=document.documentElement.outerHTML;return html.length<=2097152?html:null})()") { raw ->
            if (browser !== view || complete) return@evaluateJavascript
            val html = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
            if (html != null && read(html)) {
                complete = true
                if (profile != null && keepSession != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    keepSession(WebViewCompat.getProfile(view))
                }
                if (!topicLogin) CookieManager.getInstance().flush()
                dismiss()
            }
        }
    }
    LaunchedEffect(browser) {
        val view = browser ?: return@LaunchedEffect
        while (isActive && !complete) { delay(1000); readPage(view) }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
                Text(stringResource(when {
                    thanksLogin -> R.string.thanks_login
                    topicLogin -> R.string.topic_forum_login
                    else -> R.string.verification_verify_forum_access
                }), Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary)
                Text(stringResource(when {
                    thanksLogin -> R.string.thanks_login_return
                    topicLogin -> R.string.topic_forum_return
                    else -> R.string.verification_auto_close
                }), Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodyMedium)
                Row {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.forum_comment_cancel)) }
                    TextButton(onClick = { browser?.reload() }) { Text(stringResource(R.string.verification_reload)) }
                }
                VerificationBrowserPane(modifier = Modifier.weight(1f).fillMaxWidth(), factory = { context, onPageVisible -> createBrowser(context).apply {
                    org.mobilism.material.data.AppHttp.applyBrowserIdentity(this)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    webViewClient = object : VerificationPageClient(onPageVisible, ::readPage) {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            request.isForMainFrame && !accepts(request.url) &&
                                !(topicLogin && forum(request.url) && request.url.path == "/ucp.php" &&
                                    request.url.getQueryParameter("mode") == "login")
                    }
                    browser = this
                    val start = if (thanksLogin) Uri.parse("https://forum.mobilism.org/ucp.php?mode=login")
                        .buildUpon().appendQueryParameter("redirect", "viewtopic.php?t=" + target.getQueryParameter("t"))
                        .build().toString() else url
                    load(this, start)
                } }, onRelease = { view ->
                    browser = null
                    view.stopLoading()
                    if (profile != null && (!complete || keepSession == null) &&
                        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                        val session = WebViewCompat.getProfile(view)
                        session.cookieManager.removeAllCookies(null)
                        session.webStorage.deleteAllData()
                    }
                    view.destroy()
                })
            }
        }
    }
}
