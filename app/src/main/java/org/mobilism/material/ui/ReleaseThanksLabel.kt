package org.mobilism.material.ui

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.webkit.Profile
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CancellationException
import org.mobilism.material.R
import org.mobilism.material.data.AuthState
import org.mobilism.material.data.DefaultMobilismRepository
import org.mobilism.material.data.ReleaseThanks

internal val LocalThanksSession = staticCompositionLocalOf<ThanksSession?> { null }

internal class ThanksSession(private val repository: DefaultMobilismRepository) {
    private data class Entry(val count: Long?, val time: Long)
    private val entries = linkedMapOf<Long, Entry>()
    var profile by mutableStateOf<Profile?>(null)
        private set

    fun connect(next: Profile) {
        clear()
        profile = next
    }

    fun clear() {
        if (profile != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            profile?.cookieManager?.removeAllCookies(null)
            profile?.webStorage?.deleteAllData()
        }
        profile = null
        entries.clear()
    }

    fun cache(id: Long, count: Long?) {
        entries[id] = Entry(count, SystemClock.elapsedRealtime())
        if (entries.size > 128) entries.remove(entries.keys.first())
    }

    suspend fun load(id: Long): Long? {
        val session = profile ?: return null
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return null
        entries[id]?.let { if (SystemClock.elapsedRealtime() - it.time < 300_000) return it.count }
        val total = try {
            repository.thanks(id, session.cookieManager)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (profile !== session) return null
        cache(id, total)
        return total
    }
}

@Composable
internal fun rememberThanksSession(auth: AuthState, repository: DefaultMobilismRepository): ThanksSession {
    val session = remember(auth, repository) { ThanksSession(repository) }
    DisposableEffect(session) { onDispose { session.clear() } }
    return session
}

@Composable
internal fun ReleaseThanksLabel(id: Long, liked: Boolean?) {
    val session = LocalThanksSession.current ?: return
    if (!remember { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }) return
    var show by remember(session, id) { mutableStateOf(false) }
    var total by remember(session, id) { mutableStateOf<Long?>(null) }
    var previous by remember(session, id) { mutableStateOf(liked) }
    LaunchedEffect(session, id, session.profile) { total = session.load(id) }
    LaunchedEffect(liked) {
        if (liked != null && liked != previous) {
            total?.let { old ->
                total = if (liked) old + 1 else (old - 1).coerceAtLeast(0)
                session.cache(id, total)
            }
        }
        previous = liked
    }
    if (show) {
        var result by remember { mutableStateOf<Long?>(null) }
        ForumAccessVerification("https://forum.mobilism.org/viewtopic.php?t=$id", onRead = { page ->
            result = ReleaseThanks.count(page, id)
            result != null
        }, onDismiss = { show = false }, topicLogin = true, thanksLogin = true, keepSession = {
            session.connect(it)
            session.cache(id, result)
            total = result
        })
    }
    val count = total
    if (count != null) {
        Text(stringResource(R.string.thanks_total, count), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        Text(stringResource(R.string.thanks_show), Modifier.clickable(role = Role.Button) { show = true },
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
}
