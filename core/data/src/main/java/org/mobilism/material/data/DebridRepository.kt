package org.mobilism.material.data

import android.content.Context
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

enum class DebridProvider(val label: String, val usesApiKey: Boolean = false) {
    RealDebrid("Real-Debrid", true), MegaDebrid("MegaDebrid"), Mobilism("Mobilism Premium"), TorBox("TorBox", true),
    DebridLink("Debrid-Link", true),
}

data class SupportedHost(val domain: String, val name: String)

data class DebridAccount(
    val provider: DebridProvider,
    val configured: Boolean = false,
    val hosts: List<SupportedHost> = emptyList(),
    val busy: Boolean = false,
    val error: String? = null,
    val validated: Boolean = false,
    val hostsVerified: Boolean = false,
    val forumOwner: String? = null,
) {
    val postingHosts: List<SupportedHost> by lazy {
        hosts.mapNotNull { host -> MobilismHosts.postingDomains[host.domain]?.let { SupportedHost(host.domain, it) } }
    }
    val hostNames: List<String>
        get() = Alphabetical.sorted(postingHosts.map { it.name }.distinct()) { it }
}

data class DebridState(val accounts: List<DebridAccount> = DebridProvider.entries.map { DebridAccount(it) },
    val enabled: Boolean = true) {
    fun supporting(url: String): List<DebridAccount> = accounts.filter { account ->
        enabled && account.configured && account.validated && account.hostsVerified &&
            account.hosts.any { HostMatcher.matches(url, it.domain) }
    }

    fun hostName(url: String): String {
        val host = accounts.asSequence().filter { it.configured }.flatMap { it.hosts.asSequence() }
            .firstOrNull { HostMatcher.matches(url, it.domain) }
        return host?.name ?: HostMatcher.displayName(url)
    }
}

object HostMatcher {
    fun key(value: String): String? = domain(value)?.let { host ->
        when (displayName(host)) {
            "Rapidgator" -> "rapidgator.net"
            "Uploadrar" -> "uploadrar.com"
            "UpFiles" -> "upfiles.com"
            "Filedot" -> "filedot.to"
            "ZincDrive" -> "zincdrive.com"
            else -> host
        }
    }

    fun domain(value: String): String? =
        (if (value.contains("://")) value else "https://$value").toHttpUrlOrNull()
            ?.host?.lowercase()?.trimEnd('.')?.removePrefix("www.")

    fun matches(url: String, supported: String): Boolean {
        val host = domain(url) ?: return false
        val expected = domain(supported) ?: return false
        return host == expected || host.endsWith(".$expected")
    }

    fun displayName(url: String): String {
        val host = domain(url) ?: return ""
        return when {
            matches(url, "rapidgator.net") || matches(url, "rg.to") -> "Rapidgator"
            matches(url, "mega.nz") -> "MEGA"
            matches(url, "mediafire.com") -> "MediaFire"
            matches(url, "github.com") -> "GitHub"
            matches(url, "1fichier.com") -> "1fichier"
            matches(url, "upfilesgo.com") || matches(url, "upfiles.com") -> "UpFiles"
            matches(url, "uploadrar.com") || matches(url, "uploadrar.net") -> "Uploadrar"
            matches(url, "filedot.to") || matches(url, "filedot.pw") || matches(url, "filedot.sc") -> "Filedot"
            matches(url, "zincdrive.com") || matches(url, "zdrive.to") -> "ZincDrive"
            matches(url, "devuploads.com") -> "DevUploads"
            matches(url, "send.now") -> "Send.now"
            matches(url, "sendit.cloud") -> "Sendit.cloud"
            matches(url, "katfile.com") || matches(url, "katfile.cloud") -> "KatFile"
            matches(url, "send.cm") -> "Send"
            matches(url, "uploady.io") -> "Uploady"
            else -> host
        }
    }
}

class DebridRepository(context: Context, client: OkHttpClient = AppHttp.client,
    private val isEnabled: () -> Boolean = { true },
    private val diagnostics: DiagnosticLogger = DiagnosticLogger.None,
    private val requestLimits: () -> ApiRequestLimits = { ApiRequestLimits.Defaults },
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val isProviderEnabled: (DebridProvider) -> Boolean = { true }) {
    private val resources = context.resources
    private val keys = DebridKeyStore(context)
    private val downloadAccess = PremiumDownloadAccess(context)
    private val forumSession = SessionStore(context)
    private val cache = context.getSharedPreferences("material-debrid-hosts", Context.MODE_PRIVATE)
    private val torBoxJobs = context.getSharedPreferences("material-torbox-jobs", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val loading = Mutex()
    @Volatile private var lastLoad: Long? = null
    private fun providerEnabled(provider: DebridProvider) = isEnabled() && isProviderEnabled(provider)
    private val mutableState = MutableStateFlow(DebridState(
        accounts = DebridProvider.entries.filter(::providerEnabled).map { DebridAccount(it) }, enabled = isEnabled()))
    val state = mutableState.asStateFlow()
    private val client = AppHttp.builder(client).connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false)
        .addNetworkInterceptor(MobilismResponseInterceptor { AppUserAgent.response(context, it) })
        .addInterceptor { chain ->
            if (!isEnabled()) throw java.io.IOException("Premium services disabled")
            chain.proceed(chain.request())
        }.addInterceptor(DiagnosticInterceptor(diagnostics)).build()
    private var api = DebridApi(this.client, diagnostics, resources::getString)
    private var mobilismCatalogStartedAt: Long? = null

    private fun forgetMobilismCatalog() {
        // The provider client holds a fallback catalog. Its OkHttp connection pool and saved credentials outlive it.
        api = DebridApi(client, diagnostics, resources::getString)
        mobilismCatalogStartedAt = null
    }
    private fun megaSessions(owner: String) = MegaDebridSessions(api,
        read = { keys.read(DebridProvider.MegaDebrid) },
        save = { value -> requireEnabled(); keys.write(DebridProvider.MegaDebrid, value, owner) },
        legacyPremiumUntil = { cache.getLong("mega-premium-until", 0) }, diagnostics = diagnostics)

    fun deactivate() {
        downloadAccess.revoke()
        lastLoad = null
        client.dispatcher.cancelAll()
        mutableState.value = DebridState(enabled = false)
    }

    private fun requireEnabled() {
        if (!isEnabled()) throw DebridException(resources.getString(R.string.debrid_disabled))
    }

    private fun requireProviderEnabled(provider: DebridProvider) {
        requireEnabled()
        if (!isProviderEnabled(provider))
            throw DebridException(resources.getString(R.string.debrid_provider_disabled, provider.label))
    }

    suspend fun syncProviderAvailability() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val available = DebridProvider.entries.filter(::providerEnabled)
            val current = state.value.accounts
            if (available.any { provider -> current.none { it.provider == provider } }) lastLoad = null
            current.filter { it.provider !in available }.forEach { downloadAccess.revoke(it.provider) }
            if (current.map { it.provider } != available || state.value.enabled != isEnabled()) {
                mutableState.value = state.value.copy(accounts = available.map { provider ->
                    current.firstOrNull { it.provider == provider } ?: DebridAccount(provider)
                }, enabled = isEnabled())
            }
        }
    }

    suspend fun fileHosts(): List<SupportedHost> = withContext(Dispatchers.IO) {
        Alphabetical.sorted(MobilismHosts.domains.map { domain ->
            SupportedHost(checkNotNull(HostMatcher.key(domain)), HostMatcher.displayName(domain))
        }.distinctBy { it.domain }) { it.name }
    }

    suspend fun load() = withContext(Dispatchers.IO) {
        if (!isEnabled()) {
            deactivate()
            return@withContext
        }
        syncProviderAvailability()
        if (!loading.tryLock()) return@withContext
        try {
            val owner = forumSession.read()?.username ?: return@withContext
            mutex.withLock { applyCatalogPolicy() }
            val previous = lastLoad
            if (previous != null && now() - previous in 0 until requestLimits().debridRefreshIntervalMs) return@withContext
            lastLoad = now()
            mutex.withLock {
                mutableState.value = DebridState(DebridProvider.entries.filter(::providerEnabled).map { provider ->
                    try {
                        val configured = owner.equals(keys.owner(provider), true) && !keys.read(provider).isNullOrBlank()
                        DebridAccount(provider, configured, if (configured) cachedHosts(provider) else emptyList(), forumOwner = owner)
                    } catch (_: Exception) {
                        DebridAccount(provider, error = resources.getString(R.string.debrid_saved_key_unreadable))
                    }
                }, enabled = isEnabled())
            }
            for (account in state.value.accounts.filter { it.configured && providerEnabled(it.provider) }) {
                refresh(account.provider)
            }
        } catch (cancelled: CancellationException) {
            lastLoad = null
            throw cancelled
        } finally { loading.unlock() }
    }

    suspend fun saveKey(provider: DebridProvider, value: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            requireProviderEnabled(provider)
            if (!provider.usesApiKey) {
                throw DebridException(resources.getString(R.string.debrid_connect_account, provider.label), true)
            }
            update(provider) { it.copy(busy = true, error = null) }
            try {
                val owner = currentForumUser()
                api.validate(provider, value.trim())
                requireProviderEnabled(provider)
                requireForumUser(owner)
                downloadAccess.revoke(provider)
                if (provider == DebridProvider.TorBox &&
                    (keys.read(provider) != value.trim() || !owner.equals(keys.owner(provider), true))) {
                    torBoxJobs.edit().clear().commit()
                }
                keys.write(provider, value.trim(), owner)
                update(provider) { it.copy(configured = true, validated = true, hostsVerified = false, forumOwner = owner, error = null) }
            } finally {
                update(provider) { it.copy(busy = false) }
            }
        }
        refreshHosts(provider, validate = false)
    }

    suspend fun connectMegaDebrid(username: String, password: String) = withContext(Dispatchers.IO) {
        val provider = DebridProvider.MegaDebrid
        mutex.withLock {
            requireEnabled()
            update(provider) { it.copy(busy = true, error = null) }
            try {
                val owner = currentForumUser()
                megaSessions(owner).connect(username, password)
                downloadAccess.revoke(provider)
                requireForumUser(owner)
                update(provider) { it.copy(configured = true, validated = true, hostsVerified = false, forumOwner = owner, error = null) }
            } finally {
                update(provider) { it.copy(busy = false) }
            }
        }
        refreshHosts(provider, validate = false)
    }

    suspend fun removeKey(provider: DebridProvider) = withContext(Dispatchers.IO) {
        mutex.withLock {
            keys.remove(provider)
            if (provider == DebridProvider.Mobilism) forgetMobilismCatalog()
            downloadAccess.revoke(provider)
            if (provider == DebridProvider.TorBox) torBoxJobs.edit().clear().commit()
            if (provider == DebridProvider.MegaDebrid) cache.edit().remove("mega-premium-until").apply()
            cache.edit().remove(provider.name).remove(provider.name + "-updated")
                .remove(provider.name + "-format").apply()
            update(provider) { DebridAccount(provider) }
        }
    }

    suspend fun connectMobilism(username: String, password: String) = withContext(Dispatchers.IO) {
        val provider = DebridProvider.Mobilism
        mutex.withLock {
            requireEnabled()
            update(provider) { it.copy(busy = true, error = null) }
            try {
                val owner = currentForumUser()
                val credentials = api.connectMobilism(username, password)
                requireEnabled()
                requireForumUser(owner)
                downloadAccess.revoke(provider)
                keys.write(provider, credentials, owner)
                update(provider) { it.copy(configured = true, validated = true, forumOwner = owner,
                    hostsVerified = false, error = null) }
            } finally {
                update(provider) { it.copy(busy = false) }
            }
        }
        refreshHosts(provider, validate = false)
    }

    suspend fun refresh(provider: DebridProvider) = refreshHosts(provider, validate = true)

    private suspend fun currentForumUser(): String = forumSession.read()?.username?.takeIf { it.isNotBlank() }
        ?: throw DebridException(resources.getString(R.string.premium_matching_forum_login))

    private suspend fun requireForumUser(username: String) {
        if (username.isBlank() || !username.equals(forumSession.read()?.username, ignoreCase = true))
            throw DebridException(resources.getString(R.string.premium_matching_forum_login))
    }

    private suspend fun refreshHosts(provider: DebridProvider, validate: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!providerEnabled(provider)) return@withLock
            applyCatalogPolicy()
            if (state.value.accounts.none { it.provider == provider && it.configured }) return@withLock
            update(provider) { it.copy(busy = true, hostsVerified = false, error = null) }
            try {
                val owner = keys.owner(provider).orEmpty()
                requireForumUser(owner)
                if (validate) {
                    update(provider) { it.copy(validated = false) }
                    withAccount(provider, owner) { key -> api.validate(provider, key) }
                    requireProviderEnabled(provider)
                    update(provider) { it.copy(validated = true, forumOwner = owner) }
                }
                val catalogDomains = if (provider == DebridProvider.RealDebrid) {
                    val domains = JSONArray(get("https://api.real-debrid.com/rest/1.0/hosts/domains"))
                    (0 until domains.length()).map { domains.getString(it) }
                } else emptyList()
                if (provider == DebridProvider.Mobilism && mobilismCatalogStartedAt == null)
                    mobilismCatalogStartedAt = System.currentTimeMillis()
                val providerHosts = withAccount(provider, owner) { key -> api.availableHosts(provider, key, catalogDomains) }
                requireProviderEnabled(provider)
                requireForumUser(owner)
                val hosts = Alphabetical.sorted(when (provider) {
                    DebridProvider.Mobilism, DebridProvider.TorBox, DebridProvider.DebridLink -> providerHosts
                    else -> MobilismHosts.shortlist(MobilismHosts.debridDomains, providerHosts)
                }) { it.name }
                // A blocked public catalog can reuse the first result, so a refresh alone cannot renew its age.
                val catalogAt = if (provider == DebridProvider.Mobilism) checkNotNull(mobilismCatalogStartedAt)
                    else System.currentTimeMillis()
                cache.edit().putString(provider.name, JSONArray().apply {
                    hosts.forEach { put(JSONObject().put("domain", it.domain).put("name", it.name)) }
                }.toString()).putLong(provider.name + "-updated", catalogAt)
                    .putInt(provider.name + "-format", CACHE_FORMAT).apply()
                downloadAccess.verified(provider, owner, hosts)
                update(provider) { it.copy(hosts = hosts, hostsVerified = true, busy = false, error = null) }
            } catch (cancelled: CancellationException) {
                update(provider) { it.copy(busy = false) }
                throw cancelled
            } catch (failure: DebridException) {
                downloadAccess.revoke(provider)
                update(provider) { it.copy(busy = false,
                    validated = it.validated && !failure.invalidatesAccount, error = failure.message) }
            } catch (failure: Exception) {
                downloadAccess.revoke(provider)
                diagnostics.record(DiagnosticEvent(
                    when (provider) {
                        DebridProvider.RealDebrid -> DiagnosticSource.RealDebrid
                        DebridProvider.MegaDebrid -> DiagnosticSource.MegaDebrid
                        DebridProvider.Mobilism -> DiagnosticSource.MobilismPremium
                        DebridProvider.TorBox -> DiagnosticSource.TorBox
                        DebridProvider.DebridLink -> DiagnosticSource.DebridLink
                    },
                    DiagnosticOperation.Hosts, DiagnosticPhase.Failed, failure = DiagnosticFailure.Unexpected))
                update(provider) { it.copy(busy = false, error =
                    if (it.hosts.isEmpty()) resources.getString(R.string.debrid_hosts_unavailable)
                    else resources.getString(R.string.debrid_hosts_inactive)
                ) }
            }
        }
    }

    suspend fun permitsDownload(owner: String, host: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            applyCatalogPolicy()
            isEnabled() && downloadAccess.permits(owner, host, ::providerEnabled)
        }
    }

    suspend fun resolve(url: String): String = withContext(Dispatchers.IO) {
        requireEnabled()
        val owner = currentForumUser()
        val candidates = mutex.withLock {
            applyCatalogPolicy()
            state.value.forForumUser(AuthState.SignedIn(owner)).supporting(url).map { it.provider }.filter(::providerEnabled)
        }
        if (candidates.isEmpty()) throw DebridException(resources.getString(R.string.debrid_no_host_account))
        val failures = mutableListOf<Pair<DebridProvider, DebridException>>()
        for (provider in candidates) {
            requireEnabled()
            if (!providerEnabled(provider)) continue
            if (provider == DebridProvider.TorBox) {
                try {
                    return@withContext resolveTorBox(url, owner)
                } catch (failure: DebridException) {
                    requireEnabled()
                    failures += provider to failure
                }
                continue
            }
            mutex.withLock {
                requireForumUser(owner)
                applyCatalogPolicy()
                if (!owner.equals(keys.owner(provider), true) ||
                    !providerEnabled(provider) ||
                    state.value.forForumUser(AuthState.SignedIn(owner)).supporting(url).none { it.provider == provider }) return@withLock
                try {
                    val resolved = withAccount(provider, owner) { key -> api.resolve(provider, key, url) }
                    requireProviderEnabled(provider)
                    requireForumUser(owner)
                    return@withContext resolved
                } catch (failure: DebridException) {
                    requireEnabled()
                    if (failure.invalidatesAccount) {
                        downloadAccess.revoke(provider)
                        update(provider) { it.copy(validated = false, error = failure.message) }
                    }
                    failures += provider to failure
                }
            }
        }
        throw DebridException(failures.joinToString("\n\n") { (provider, failure) -> "${provider.label}: ${failure.message}" }
            .ifEmpty { resources.getString(R.string.debrid_account_changed) },
            fileUnavailable = failures.isNotEmpty() && failures.all { it.second.fileUnavailable })
    }

    private suspend fun resolveTorBox(url: String, owner: String): String {
        val provider = DebridProvider.TorBox
        val key = mutex.withLock {
            requireForumUser(owner)
            keys.read(provider).takeIf { owner.equals(keys.owner(provider), true) }
        } ?: throw DebridException(resources.getString(R.string.debrid_account_changed))
        val jobKey = MessageDigest.getInstance("SHA-256").digest("${owner.lowercase(java.util.Locale.ROOT)}\u0000$key\u0000$url".toByteArray())
            .joinToString("") { "%02x".format(it) }
        // Lock only during each API step. Other downloads and account removal can run between polls.
        suspend fun <T> step(action: () -> T): T = mutex.withLock {
            currentCoroutineContext().ensureActive()
            requireEnabled()
            requireForumUser(owner)
            applyCatalogPolicy()
            if (!owner.equals(keys.owner(provider), true) || keys.read(provider) != key ||
                state.value.forForumUser(AuthState.SignedIn(owner)).supporting(url).none { it.provider == provider }) {
                throw DebridException(resources.getString(R.string.debrid_no_host_account))
            }
            try {
                action().also {
                    requireEnabled()
                    requireForumUser(owner)
                }
            } catch (failure: DebridException) {
                requireEnabled()
                if (failure.invalidatesAccount) {
                    downloadAccess.revoke(provider)
                    update(provider) { it.copy(validated = false, error = failure.message) }
                }
                throw failure
            }
        }
        val job = step {
            val existing = torBoxJobs.getLong(jobKey, -1L)
            if (existing >= 0) existing else api.torBox.create(key, url).also {
                check(torBoxJobs.edit().putLong(jobKey, it).commit())
            }
        }
        repeat(25) { attempt ->
            val direct = step {
                when (val status = api.torBox.status(key, job)) {
                    TorBoxStatus.Waiting -> null
                    TorBoxStatus.Missing, TorBoxStatus.Failed -> {
                        // A newly created job can take a polling interval to appear.
                        if (status == TorBoxStatus.Missing && attempt < 2) return@step null
                        if (torBoxJobs.getLong(jobKey, -1L) == job) torBoxJobs.edit().remove(jobKey).commit()
                        throw DebridException(resources.getString(R.string.torbox_failed))
                    }
                    is TorBoxStatus.Ready -> api.torBox.download(key, job, status.fileId, url).also {
                        if (torBoxJobs.getLong(jobKey, -1L) == job) torBoxJobs.edit().remove(jobKey).commit()
                    }
                }
            }
            if (direct != null) return direct
            if (attempt < 24) delay(5_000)
        }
        throw DebridException(resources.getString(R.string.torbox_pending))
    }

    private fun <T> withAccount(provider: DebridProvider, owner: String, block: (String) -> T): T =
        if (provider == DebridProvider.MegaDebrid) megaSessions(owner).use(block)
        else block(keys.read(provider).orEmpty())

    private fun get(url: String): String = client.newCall(Request.Builder().url(url)
        .build()).execute().use { response ->
        if (!response.isSuccessful) throw DebridException(resources.getString(R.string.debrid_host_list_http, response.code))
        val source = checkNotNull(response.body).source()
        source.request(MAX_CATALOG_BYTES + 1)
        check(source.buffer.size <= MAX_CATALOG_BYTES)
        source.readUtf8()
    }

    // Called under mutex so an older refresh cannot restore a catalog after a reset.
    private fun applyCatalogPolicy() {
        val limits = requestLimits()
        val time = System.currentTimeMillis()
        for (provider in DebridProvider.entries) {
            val key = provider.name
            val generation = limits.cacheResets[key] ?: 0
            val reset = generation > cache.getInt("$key-generation", 0)
            val expired = limits.premiumHostCacheTtlMs > 0 && cache.contains(key) &&
                time - cache.getLong("$key-updated", 0) !in 0 until limits.premiumHostCacheTtlMs
            if (!reset && !expired) continue
            val editor = cache.edit().remove(key).remove("$key-updated").remove("$key-format")
            if (reset) editor.putInt("$key-generation", generation)
            editor.apply()
            if (provider == DebridProvider.Mobilism) forgetMobilismCatalog()
            downloadAccess.revoke(provider)
            update(provider) { it.copy(hosts = emptyList(), hostsVerified = false) }
        }
    }

    private fun cachedHosts(provider: DebridProvider): List<SupportedHost> = runCatching {
        if (cache.getInt(provider.name + "-format", 0) != CACHE_FORMAT) return@runCatching emptyList()
        val array = JSONArray(cache.getString(provider.name, "[]"))
        (0 until array.length()).map { array.getJSONObject(it) }
            .map { SupportedHost(it.getString("domain"), it.getString("name")) }
    }.getOrDefault(emptyList())

    private fun update(provider: DebridProvider, transform: (DebridAccount) -> DebridAccount) {
        if (!isEnabled()) {
            mutableState.value = DebridState(enabled = false)
            return
        }
        mutableState.update { it.copy(enabled = true, accounts = it.accounts.map { account ->
            if (account.provider == provider) transform(account) else account
        }) }
    }

    private companion object {
        const val MAX_CATALOG_BYTES = 2L * 1024 * 1024
        const val CACHE_FORMAT = 3
    }
}
