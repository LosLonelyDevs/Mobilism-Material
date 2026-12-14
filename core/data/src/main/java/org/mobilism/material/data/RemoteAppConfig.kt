package org.mobilism.material.data

import java.time.Instant
import org.json.JSONObject

data class ApiRequestLimits(
    val searchSpacingMs: Long = 3_000,
    val searchCacheTtlMs: Long = 5 * 60_000,
    val searchFailureCooldownMs: Long = 60_000,
    val categorySearchRequestLimit: Int = 6,
    val categorySearchConcurrency: Int = 4,
    val readRetryDelayMs: Long = 500,
    val readSpacingMs: Long = 250,
    val readConcurrency: Int = 3,
    val readFailureCooldownMs: Long = 60_000,
    val readFailureMaxCooldownMs: Long = 15 * 60_000,
    val discussionCategoriesCacheTtlMs: Long = 5 * 60_000,
    val discussionFirstPageCacheTtlMs: Long = 60_000,
    val messagePollIntervalMs: Long = 60_000,
    val messageFailureMaxCooldownMs: Long = 15 * 60_000,
    val memberLookupSpacingMs: Long = 1_000,
    val memberCacheTtlMs: Long = 60 * 60_000,
    val memberMissingCacheTtlMs: Long = 60 * 60_000,
    val memberFailureCooldownMs: Long = 60_000,
    val memberFailureMaxCooldownMs: Long = 15 * 60_000,
    val debridRefreshIntervalMs: Long = 15 * 60_000,
    val followBatchSize: Int = 5,
    val followAppIntervalMs: Long = 6 * 3_600_000,
    val followAttemptIntervalMs: Long = 15 * 60_000,
    val followCacheIntervalMinutes: Int = 60,
    val followCacheBatchSize: Int = 200,
    val followCacheManualCooldownMs: Long = 5 * 60_000,
    val followPullToRefreshEnabled: Boolean = false,
    val releaseLatestCacheTtlMs: Long = 5 * 60_000,
    val releaseTopCacheTtlMs: Long = 15 * 60_000,
    val premiumHostCacheTtlMs: Long = 0,
    val customTopLifetime: Boolean = false,
    val customLatestLifetime: Boolean = false,
    val cacheResets: Map<String, Int> = emptyMap(),
    val noticePollIntervalMinutes: Int = 360,
) {
    val noticePollIntervalMs: Long get() = noticePollIntervalMinutes * 60_000L

    companion object {
        val Defaults = ApiRequestLimits()

        fun parse(json: JSONObject?): ApiRequestLimits {
            fun value(key: String, fallback: Long, range: LongRange): Long {
                val raw = json?.opt(key)
                return (raw as? Number)?.toLong()?.takeIf { raw.toDouble() == it.toDouble() && it in range } ?: fallback
            }
            return ApiRequestLimits(
                value("searchSpacingMs", Defaults.searchSpacingMs, 1_000L..60_000L),
                value("searchCacheTtlMs", Defaults.searchCacheTtlMs, 0L..3_600_000L),
                value("searchFailureCooldownMs", Defaults.searchFailureCooldownMs, 60_000L..3_600_000L),
                value("categorySearchRequestLimit", Defaults.categorySearchRequestLimit.toLong(), 1L..30L).toInt(),
                value("categorySearchConcurrency", Defaults.categorySearchConcurrency.toLong(), 1L..4L).toInt(),
                value("readRetryDelayMs", Defaults.readRetryDelayMs, 0L..5_000L),
                value("readSpacingMs", Defaults.readSpacingMs, 100L..60_000L),
                value("readConcurrency", Defaults.readConcurrency.toLong(), 1L..3L).toInt(),
                value("readFailureCooldownMs", Defaults.readFailureCooldownMs, 60_000L..3_600_000L),
                value("readFailureMaxCooldownMs", Defaults.readFailureMaxCooldownMs, 60_000L..3_600_000L),
                value("discussionCategoriesCacheTtlMs", Defaults.discussionCategoriesCacheTtlMs, 0L..3_600_000L),
                value("discussionFirstPageCacheTtlMs", Defaults.discussionFirstPageCacheTtlMs, 0L..3_600_000L),
                value("messagePollIntervalMs", Defaults.messagePollIntervalMs, 60_000L..3_600_000L),
                value("messageFailureMaxCooldownMs", Defaults.messageFailureMaxCooldownMs, 60_000L..3_600_000L),
                value("memberLookupSpacingMs", Defaults.memberLookupSpacingMs, 1_000L..60_000L),
                value("memberCacheTtlMs", Defaults.memberCacheTtlMs, 60_000L..86_400_000L),
                value("memberMissingCacheTtlMs", Defaults.memberMissingCacheTtlMs, 60_000L..86_400_000L),
                value("memberFailureCooldownMs", Defaults.memberFailureCooldownMs, 60_000L..3_600_000L),
                value("memberFailureMaxCooldownMs", Defaults.memberFailureMaxCooldownMs, 60_000L..3_600_000L),
                value("debridRefreshIntervalMs", Defaults.debridRefreshIntervalMs, 60_000L..3_600_000L),
                value("followBatchSize", Defaults.followBatchSize.toLong(), 1L..20L).toInt(),
                value("followAppIntervalMs", Defaults.followAppIntervalMs, 3_600_000L..604_800_000L),
                value("followAttemptIntervalMs", Defaults.followAttemptIntervalMs, 900_000L..86_400_000L),
                value("followCacheIntervalMinutes", Defaults.followCacheIntervalMinutes.toLong(), 15L..1_440L).toInt(),
                value("followCacheBatchSize", Defaults.followCacheBatchSize.toLong(), 0L..512L).toInt(),
                value("followCacheManualCooldownMs", Defaults.followCacheManualCooldownMs, 60_000L..3_600_000L),
                json?.opt("followPullToRefreshEnabled") as? Boolean ?: Defaults.followPullToRefreshEnabled,
                value("releaseLatestCacheTtlMs", Defaults.releaseLatestCacheTtlMs, 0L..86_400_000L),
                value("releaseTopCacheTtlMs", Defaults.releaseTopCacheTtlMs, 0L..86_400_000L),
                value("premiumHostCacheTtlMs", Defaults.premiumHostCacheTtlMs, 0L..604_800_000L),
                value("releaseTopCacheTtlMs", -1, 0L..86_400_000L) >= 0,
                value("releaseLatestCacheTtlMs", -1, 0L..86_400_000L) >= 0,
                noticePollIntervalMinutes = value("noticePollIntervalMinutes", Defaults.noticePollIntervalMinutes.toLong(), 15L..1_440L).toInt(),
            )
        }
    }
}

data class AppNotice(
    val id: String,
    val title: String,
    val message: String,
    val mode: String,
    val frequency: String,
    val enabled: Boolean,
    val startsAt: Long?,
    val endsAt: Long?,
    val minVersionCode: Int,
    val maxVersionCode: Int?,
    val requiredVersionCode: Int?,
    val linkText: String?,
    val linkUrl: String?,
    val audience: NoticeAudience = NoticeAudience.Everyone,
    val deviceNotification: Boolean = false,
) {
    val required: Boolean get() = mode == "required"
    fun applies(versionCode: Int, now: Long): Boolean = enabled &&
        (startsAt == null || now >= startsAt) && (endsAt == null || now < endsAt) &&
        versionCode >= minVersionCode && (maxVersionCode == null || versionCode <= maxVersionCode) &&
        (!required || versionCode < (requiredVersionCode ?: 0))

    // Copy changes should appear again without unrelated configuration edits resurfacing a notice.
    val dismissalKey: String get() = java.security.MessageDigest.getInstance("SHA-256")
        .digest(toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        internal fun parse(json: JSONObject): AppNotice? = runCatching {
            fun text(key: String, max: Int): String = json.getString(key).also {
                require(it.isNotBlank() && it.length <= max && it.none { c -> c == '\u0000' })
            }
            fun integer(key: String, optional: Boolean = false): Int? {
                if (optional && json.isNull(key)) return null
                val raw = json.get(key) as Number
                return raw.toInt().also { require(raw.toDouble() == it.toDouble() && it > 0) }
            }
            fun date(key: String): Long? = if (json.isNull(key)) null else Instant.parse(json.getString(key)).toEpochMilli()
            val start = date("startsAt")
            val end = date("endsAt")
            require(start == null || end == null || start < end)
            val mode = text("mode", 10).also { require(it in setOf("notice", "update", "required")) }
            val frequency = text("frequency", 10).also { require(it in setOf("once", "launch", "always")) }
            val min = integer("minVersionCode")!!
            val max = integer("maxVersionCode", true)
            require(max == null || max >= min)
            val required = integer("requiredVersionCode", true)
            require(mode != "required" || required != null)
            val url = if (json.isNull("linkUrl")) null else text("linkUrl", 2048).also {
                val uri = java.net.URI(it)
                require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null)
            }
            val label = if (url == null) null else text("linkText", 80)
            AppNotice(text("id", 80), text("title", 120), text("message", 2000), mode, frequency,
                json.get("enabled") as Boolean, start, end, min, max, required, label, url,
                NoticeAudience.parse(json.getJSONObject("audience")),
                if (json.has("deviceNotification")) json.get("deviceNotification") as Boolean else false)
        }.getOrNull()
    }
}

data class ImageCacheControls(val cacheEnabled: Boolean = true, val retriesEnabled: Boolean = true, val retryGeneration: Int = 0)

data class RemoteAppConfig(val limits: ApiRequestLimits = ApiRequestLimits.Defaults, val notices: List<AppNotice> = emptyList(),
    val userAgentRules: List<UserAgentRule> = emptyList(), val images: ImageCacheControls = ImageCacheControls(),
    val gateValues: FeatureGateValues? = null, val gateVersion: Int? = null) {
    companion object {
        fun parse(text: String, withGates: Boolean = false): RemoteAppConfig {
            require(text.toByteArray(Charsets.UTF_8).size <= maxResponseBytes(withGates))
            val json = JSONObject(text)
            require(json.opt("schema") == 2)
            val notices = json.optJSONArray("notices")
            val rules = json.optJSONArray("userAgentRules")?.takeIf { it.length() <= 10 }
            require(notices == null || notices.length() <= 10)
            val resets = json.optJSONObject("cacheResets")
            val generations = (FeedOrder.entries.map { it.name } + DebridProvider.entries.map { it.name }).mapNotNull { key ->
                (resets?.opt(key) as? Int)?.takeIf { it in 1 until Int.MAX_VALUE }?.let { key to it }
            }.toMap()
            return RemoteAppConfig(ApiRequestLimits.parse(json.optJSONObject("limits")).copy(cacheResets = generations),
                (0 until (notices?.length() ?: 0)).mapNotNull { notices?.optJSONObject(it)?.let(AppNotice::parse) }
                    .distinctBy { it.id },
                (0 until (rules?.length() ?: 0)).mapNotNull { rules?.optJSONObject(it)?.let(UserAgentRule::parse) }
                    .distinctBy { it.id },
                ImageCacheControls(json.opt("imageCacheEnabled") as? Boolean ?: true,
                    json.opt("imageRetriesEnabled") as? Boolean ?: true,
                    (json.opt("imageRetryGeneration") as? Int)?.takeIf { it in 1 until Int.MAX_VALUE } ?: 0),
                if (withGates) FeatureGateValues.parse(json.optJSONObject("gateValues"), json.optJSONObject("gateSampling")) else null)
        }

        internal fun maxResponseBytes(withGates: Boolean) = 65_536 + if (withGates) 17_408 else 0
    }
}
