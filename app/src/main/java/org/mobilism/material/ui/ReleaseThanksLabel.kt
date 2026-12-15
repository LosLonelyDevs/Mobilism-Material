package org.mobilism.material.ui

import android.os.SystemClock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import org.mobilism.material.R
import org.mobilism.material.data.AuthState
import org.mobilism.material.data.DefaultMobilismRepository

internal val LocalThanksSession = staticCompositionLocalOf<ThanksSession?> { null }

internal class ThanksSession(val connected: StateFlow<Boolean>, private val read: suspend (Long) -> Long?) {
    private data class Entry(val count: Long?, val time: Long)
    private val entries = linkedMapOf<Long, Entry>()

    fun cache(id: Long, count: Long?) {
        entries[id] = Entry(count, SystemClock.elapsedRealtime())
        if (entries.size > 128) entries.remove(entries.keys.first())
    }

    suspend fun load(id: Long): Long? {
        entries[id]?.let { if (SystemClock.elapsedRealtime() - it.time < 300_000) return it.count }
        val total = try {
            read(id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        cache(id, total)
        return total
    }
}

@Composable
internal fun rememberThanksSession(auth: AuthState, repository: DefaultMobilismRepository): ThanksSession? =
    remember(auth, repository) {
        if (auth is AuthState.SignedIn) repository.forumConnected?.let { ThanksSession(it, repository::thanks) }
        else null
    }

@Composable
internal fun ReleaseThanksLabel(id: Long, liked: Boolean?) {
    val session = LocalThanksSession.current ?: return
    val connected by session.connected.collectAsStateWithLifecycle()
    if (!connected) return
    var total by remember(session, id) { mutableStateOf<Long?>(null) }
    var previous by remember(session, id) { mutableStateOf(liked) }
    LaunchedEffect(session, id) { total = session.load(id) }
    LaunchedEffect(liked) {
        if (liked != null && liked != previous) {
            total?.let { old ->
                total = if (liked) old + 1 else (old - 1).coerceAtLeast(0)
                session.cache(id, total)
            }
        }
        previous = liked
    }
    total?.let { count ->
        Text(stringResource(R.string.thanks_total, count), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
