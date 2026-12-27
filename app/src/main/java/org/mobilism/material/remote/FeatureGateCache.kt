package org.mobilism.material.remote

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.mobilism.material.data.FeatureGateValues
import org.mobilism.material.data.FeatureGate
import org.mobilism.material.data.GateRequest
import org.mobilism.material.data.NoticeAudience

internal class FeatureGateCache(
    private val read: (String) -> String? = { null },
    private val write: (String, String) -> Unit = { _, _ -> },
    private val now: () -> Long = System::currentTimeMillis,
    private val clientVersion: String = "",
    private val recordCheck: (FeatureGate, Boolean) -> Unit = { _, _ -> },
) {
    private val mutable = MutableStateFlow(FeatureGateValues.Defaults)
    val values = mutable.asStateFlow()
    private var identity: GateRequest? = null
    private var record = JSONObject()
    private var newest = read("sync-version")?.toIntOrNull() ?: 0

    private val GateRequest.cacheKey get() = usernameHash ?: "guest"

    @Synchronized fun accountChanged(username: String?, known: Boolean) {
        val next = if (known) GateRequest(username?.let(NoticeAudience::usernameHash)) else null
        if (identity == next) return
        identity = next
        record = next?.let { load(it) } ?: JSONObject()
        mutable.value = FeatureGateValues.parse(record.optJSONObject("values"), record.optJSONObject("sampling"))?.withRecorder(recordCheck)
            ?: FeatureGateValues.Defaults
    }

    private fun due(time: Long): Boolean =
        time >= record.optLong("retryAt") &&
            (!record.has("attempt") || time - record.optLong("attempt") !in 0 until DAY_MS)

    @Synchronized fun needsDailyCheck(): Boolean =
        identity != null && (clientVersion.isNotEmpty() || record.has("attempt")) && due(now())

    @Synchronized fun beginIfDue(): GateRequest? {
        val subject = identity ?: return null
        val time = now()
        if (!due(time)) return null
        record.put("attempt", time)
        write(subject.cacheKey, record.toString())
        return subject
    }

    @Synchronized fun observeVersion(version: Int) {
        if (version > newest) {
            newest = version
            write("sync-version", version.toString())
        }
    }

    // A manual sync never moves the daily attempt timestamp.
    @Synchronized fun beginSync(): GateRequest? {
        val subject = identity ?: return null
        if (newest <= record.optInt("version")) return null
        val time = now()
        if (time < record.optLong("retryAt")) return null
        deferSync(subject)
        return subject
    }

    @Synchronized fun deferSync(subject: GateRequest, retryAfterMs: Long = 0) {
        val saved = if (subject == identity) record else load(subject)
        val time = now()
        val delay = retryAfterMs.coerceAtLeast(300_000L).coerceAtMost(Long.MAX_VALUE - time)
        saved.put("retryAt", maxOf(saved.optLong("retryAt"), time + delay))
        write(subject.cacheKey, saved.toString())
    }

    @Synchronized fun accept(subject: GateRequest, values: FeatureGateValues, version: Int? = null) {
        val saved = if (subject == identity) record else load(subject)
        if (version != null && version < maxOf(newest, saved.optInt("version"))) return
        if (version != null) saved.put("version", version)
        if (version != null && version >= newest) saved.remove("retryAt")
        saved.put("values", values.toJson())
        saved.put("sampling", values.samplingJson())
        write(subject.cacheKey, saved.toString())
        if (subject == identity) mutable.value = values.withRecorder(recordCheck)
    }

    private fun load(subject: GateRequest): JSONObject {
        val saved = read(subject.cacheKey)?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (saved != null && saved.optString("clientVersion") == clientVersion) return saved
        val fresh = JSONObject().put("clientVersion", clientVersion)
        saved?.optLong("retryAt")?.takeIf { it > now() }?.let { fresh.put("retryAt", it) }
        return fresh
    }

    private companion object { const val DAY_MS = 24 * 60 * 60_000L }
}
