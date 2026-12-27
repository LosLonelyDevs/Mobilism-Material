package org.mobilism.material.remote

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.mobilism.material.data.ConfigFetchException
import kotlinx.coroutines.withContext
import org.mobilism.material.BuildConfig
import org.mobilism.material.data.ApiRequestLimits
import org.mobilism.material.data.AuthState
import org.mobilism.material.data.AppNotice
import org.mobilism.material.data.RemoteAppConfig
import org.mobilism.material.data.RemoteConfigClient
import org.mobilism.material.data.GateRequest
import org.mobilism.material.data.NoticeAudience
import org.mobilism.material.data.NoticeContext
import org.mobilism.material.data.DiagnosticLogger
import org.mobilism.material.data.DiagnosticEvent
import org.mobilism.material.data.DiagnosticSource
import org.mobilism.material.data.DiagnosticOperation
import org.mobilism.material.data.DiagnosticPhase

internal data class NoticePollPlan(
    val minutes: Int = ApiRequestLimits.Defaults.noticePollIntervalMinutes,
    val lastAttempt: Long = -1,
    val succeeded: Boolean = false,
)

internal class RemoteControlStore(
    private val fetch: suspend (GateRequest?) -> RemoteAppConfig,
    private val installedCode: Int = BuildConfig.VERSION_CODE,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val wallTime: () -> Long = System::currentTimeMillis,
    private val readDismissed: () -> Set<String> = { emptySet() },
    private val saveDismissed: (Set<String>) -> Unit = {},
    private val installedVersion: String = BuildConfig.VERSION_NAME,
    private val androidApi: Int = 0,
    private val syncNotifications: (String?, List<AppNotice>) -> Unit = { _, _ -> },
    private val diagnostics: DiagnosticLogger = DiagnosticLogger.None,
    private val gates: FeatureGateCache = FeatureGateCache(),
    initialPoll: NoticePollPlan = NoticePollPlan(),
    private val savePoll: (NoticePollPlan) -> Unit = {},
    private val reschedule: (Int) -> Unit = {},
    private val hasNetwork: () -> Boolean = { true },
) {
    @Volatile private var config = RemoteAppConfig()
    @Volatile private var fetchedAt: Long? = null
    private var attemptedAt: Long? = null
    @Volatile private var poll = initialPoll
    val pollIntervalMinutes: Int get() = poll.minutes
    private val lock = Mutex()
    private val polling = Mutex()
    private val audienceLock = Any()
    private var username: String? = null
    private var identityKnown = false
    private var requestedNotice: Pair<String, String>? = null
    private val dismissed = readDismissed().toMutableSet()
    private val sessionDismissed = mutableSetOf<String>()
    private val foregroundDismissed = mutableSetOf<String>()
    private val mutable = MutableStateFlow<AppNotice?>(null)
    val notice = mutable.asStateFlow()
    val featureGates = gates.values
    private val mutableLimits = MutableStateFlow(ApiRequestLimits.Defaults)
    val limitsState = mutableLimits.asStateFlow()
    val userAgentPolicy = org.mobilism.material.data.UserAgentPolicy(installedVersion) { currentConfig().userAgentRules }

    // No disk cache of remote values: a cold start or failed refresh uses shipped defaults.
    val limits: ApiRequestLimits get() = currentConfig().limits
    val imageControls get() = currentConfig().images
    internal val maxConfigAgeMs: Long get() = config.limits.noticePollIntervalMs + 15 * 60_000L
    val hasConfiguration: Boolean get() = fetchedAt?.let { now() - it in 0 until maxConfigAgeMs } == true
    private fun currentConfig(): RemoteAppConfig {
        val age = fetchedAt?.let { now() - it }
        return if (age != null && age in 0 until maxConfigAgeMs) config else RemoteAppConfig()
    }

    // Read under the same lock as the update so a delayed worker cannot replay an old login.
    fun syncAccount(auth: StateFlow<AuthState>) = synchronized(audienceLock) {
        val current = auth.value
        accountChanged((current as? AuthState.SignedIn)?.username, known = current != AuthState.Restoring)
    }

    fun accountChanged(username: String?, known: Boolean = true) = synchronized(audienceLock) {
        this.username = username
        identityKnown = known
        gates.accountChanged(username, known)
        tick()
    }

    fun foreground() = synchronized(audienceLock) {
        foregroundDismissed.clear()
        tick()
    }

    fun openNotice(account: String, id: String) = synchronized(audienceLock) {
        requestedNotice = account to id
        tick()
    }

    private fun dismissalKey(notice: AppNotice): String =
        "${username?.takeIf { identityKnown }?.let(NoticeAudience::usernameHash) ?: "guest"}:${notice.dismissalKey}"

    fun tick() = synchronized(audienceLock) {
        mutableLimits.value = limits
        // Clear response-triggered overrides on config failure, even between API requests.
        userAgentPolicy.prefix()
        val context = NoticeContext(username, installedVersion, installedCode, androidApi, identityKnown)
        val matching = currentConfig().notices.filter { it.applies(installedCode, wallTime()) && it.audience.matches(context) }
        syncNotifications(if (identityKnown) username?.let(NoticeAudience::usernameHash) ?: "guest" else null,
            matching.takeIf { identityKnown }.orEmpty())
        val requested = requestedNotice?.let { (account, id) ->
            if (!identityKnown || !hasConfiguration) null
            else if (account != (username?.let(NoticeAudience::usernameHash) ?: "guest")) {
                requestedNotice = null
                null
            } else matching.firstOrNull { it.id == id }.also { if (it == null) requestedNotice = null }
        }
        mutable.value = matching.firstOrNull { it.required } ?: requested ?: matching
            .sortedByDescending { it.required }.firstOrNull { notice ->
                notice.required || when (notice.frequency) {
                    "once" -> dismissalKey(notice) !in dismissed
                    "launch" -> dismissalKey(notice) !in sessionDismissed
                    else -> dismissalKey(notice) !in foregroundDismissed
                }
            }
    }

    fun dismiss(notice: AppNotice) = synchronized(audienceLock) {
        if (notice.required) return@synchronized
        diagnostics.record(DiagnosticEvent(DiagnosticSource.App, DiagnosticOperation.NoticeDisplay,
            DiagnosticPhase.Dismissed, noticeKey = notice.dismissalKey))
        if (requestedNotice?.second == notice.id) requestedNotice = null
        when (notice.frequency) {
            "once" -> {
                dismissed.add(dismissalKey(notice))
                while (dismissed.size > 100) dismissed.remove(dismissed.first())
                saveDismissed(dismissed.toSet())
            }
            "launch" -> sessionDismissed.add(dismissalKey(notice))
            else -> foregroundDismissed.add(dismissalKey(notice))
        }
        tick()
    }

    fun rendered(notice: AppNotice) {
        diagnostics.record(DiagnosticEvent(DiagnosticSource.App, DiagnosticOperation.NoticeDisplay,
            DiagnosticPhase.Rendered, noticeKey = notice.dismissalKey))
    }

    suspend fun syncGates(version: Int) = lock.withLock {
        gates.observeVersion(version)
        if (gates.needsDailyCheck()) {
            // Cold restoration waits for the worker or UI. A switch after polling can run immediately.
            if (version > 0 || attemptedAt != null) pollConfig(force = false, background = true)
            return@withLock
        }
        val request = gates.beginSync() ?: return@withLock
        try {
            val result = fetch(request)
            val values = result.gateValues ?: return@withLock
            val received = result.gateVersion ?: return@withLock
            gates.accept(request, values, received)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            gates.deferSync(request, (failure as? ConfigFetchException)?.retryAfterMs ?: 0)
        }
    }

    suspend fun refresh(force: Boolean = false, background: Boolean = false) {
        tick()
        // A gate-only fetch must not cause a scheduled poll to be dropped.
        if (!polling.tryLock()) return
        try {
            lock.withLock { pollConfig(force, background) }
        } finally { polling.unlock() }
    }

    private suspend fun pollConfig(force: Boolean, background: Boolean) {
        val wall = wallTime()
        // Foreground and Following need fresh limits after process death. A notice-only
        // worker can skip the fetch when the last process already checked.
        val age = attemptedAt?.let { now() - it } ?: poll.lastAttempt.takeIf {
            it >= 0 && (background || force || !poll.succeeded)
        }?.let { wall - it }
        if (gates.needsDailyCheck()) {
            // The notice cooldown is shared, but each account has its own daily deadline.
            if (!hasNetwork()) return
        } else if (age != null && age in 0 until (if (force) 15_000L else poll.minutes * 60_000L)) return
        attemptedAt = now()
        poll = poll.copy(lastAttempt = wall, succeeded = false)
        savePoll(poll)
        val request = gates.beginIfDue()
        try {
            // Finish the single bounded request if the activity stops mid-fetch.
            // Otherwise a cold client could lack controls for an entire polling interval.
            config = withContext(NonCancellable) { fetch(request) }
            if (request != null) config.gateValues?.let { gates.accept(request, it, config.gateVersion) }
                ?: gates.deferSync(request)
            fetchedAt = now()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (request != null) gates.deferSync(request, (failure as? ConfigFetchException)?.retryAfterMs ?: 0)
            config = RemoteAppConfig()
            fetchedAt = null
        }
        val minutes = config.limits.noticePollIntervalMinutes
        val changed = minutes != poll.minutes
        poll = poll.copy(minutes = minutes, succeeded = fetchedAt != null)
        savePoll(poll)
        if (changed) reschedule(minutes)
        tick()
    }

    companion object {
        fun create(context: Context, diagnostics: DiagnosticLogger = DiagnosticLogger.None,
            recordGateCheck: (org.mobilism.material.data.FeatureGate, Boolean) -> Unit = { _, _ -> }): RemoteControlStore {
            val prefs = context.getSharedPreferences("remote-notices", Context.MODE_PRIVATE)
            val notifications = RemoteNoticeNotifications(context, diagnostics)
            val gatePrefs = context.getSharedPreferences("feature-gates", Context.MODE_PRIVATE)
            val updatedAt = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
            return RemoteControlStore(RemoteConfigClient(BuildConfig.DAILY_USAGE_ENDPOINT)::fetch,
                now = android.os.SystemClock::elapsedRealtime,
                hasNetwork = { context.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork != null },
                initialPoll = NoticePollPlan(
                    prefs.getInt("poll-minutes", ApiRequestLimits.Defaults.noticePollIntervalMinutes)
                        .takeIf { it in 15..1440 } ?: ApiRequestLimits.Defaults.noticePollIntervalMinutes,
                    prefs.getLong("poll-at", -1), prefs.getBoolean("poll-succeeded", false)),
                savePoll = { plan -> prefs.edit().putInt("poll-minutes", plan.minutes)
                    .putLong("poll-at", plan.lastAttempt).putBoolean("poll-succeeded", plan.succeeded).apply() },
                reschedule = { minutes -> RemoteNoticeSchedule.update(context, minutes) },
                gates = FeatureGateCache({ gatePrefs.getString(it, null) }, { key, value -> gatePrefs.edit().putString(key, value).apply() },
                    clientVersion = "${BuildConfig.VERSION_NAME}/${BuildConfig.VERSION_CODE}/${android.os.Build.VERSION.SDK_INT}/$updatedAt",
                    recordCheck = recordGateCheck),
                readDismissed = { prefs.getStringSet("dismissed", emptySet()).orEmpty().toSet() },
                saveDismissed = { prefs.edit().putStringSet("dismissed", it).apply() }, androidApi = android.os.Build.VERSION.SDK_INT,
                syncNotifications = notifications::sync, diagnostics = diagnostics)
        }
    }
}
