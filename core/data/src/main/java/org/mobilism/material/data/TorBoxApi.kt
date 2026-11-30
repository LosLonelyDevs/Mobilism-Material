package org.mobilism.material.data

import java.time.Instant
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject

internal sealed interface TorBoxStatus {
    data object Waiting : TorBoxStatus
    data object Missing : TorBoxStatus
    data object Failed : TorBoxStatus
    // TorBox returns a ZIP for links containing several files.
    data class Ready(val fileId: Long?) : TorBoxStatus
}

internal class TorBoxApi(private val message: (Int) -> String, private val request: (Request) -> JSONObject) {
    private fun endpoint(path: String) = "https://api.torbox.app/v1/api/$path".toHttpUrl()
    private fun authenticated(key: String) = Request.Builder().header("Authorization", "Bearer $key")
    private fun invalid(): Nothing = throw DebridException(message(R.string.debrid_invalid_response))

    fun validate(key: String) {
        val account = request(authenticated(key).url(endpoint("user/me").newBuilder().addQueryParameter("settings", "false").build()).build()).optJSONObject("data") ?: invalid()
        val plan = account.optInt("plan", -1)
        if (plan < 0) invalid()
        if (plan == 0) throw DebridException(message(R.string.torbox_paid), true)
        if (!account.isNull("premium_expires_at")) {
            val expiry = runCatching { Instant.parse(account.getString("premium_expires_at")) }.getOrNull() ?: invalid()
            if (!expiry.isAfter(Instant.now())) throw DebridException(message(R.string.torbox_expired), true)
        }
    }

    fun hosts(): List<SupportedHost> {
        val hosts = request(Request.Builder().url(endpoint("webdl/hosters")).build()).optJSONArray("data") ?: invalid()
        return buildList {
            for (index in 0 until hosts.length()) {
                val host = hosts.optJSONObject(index) ?: continue
                if (!host.optBoolean("status")) continue
                val domains = host.optJSONArray("domains") ?: continue
                for (entry in 0 until domains.length()) {
                    val domain = HostMatcher.domain(domains.optString(entry)) ?: continue
                    add(SupportedHost(domain, host.optString("name").ifBlank { HostMatcher.displayName(domain) }))
                }
            }
        }.distinctBy { it.domain }
    }

    fun create(key: String, original: String): Long {
        val source = original.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
            ?: throw DebridException(message(R.string.debrid_invalid_link))
        val form = FormBody.Builder().add("link", source.toString()).build()
        // A retry after submission could create a second transfer on the paid account.
        val body = object : RequestBody() {
            override fun contentType() = form.contentType()
            override fun contentLength() = form.contentLength()
            override fun writeTo(sink: BufferedSink) = form.writeTo(sink)
            override fun isOneShot() = true
        }
        val result = request(authenticated(key).url(endpoint("webdl/createwebdownload")).post(body).build())
        return result.optJSONObject("data")?.optLong("webdownload_id", -1)?.takeIf { it >= 0 } ?: invalid()
    }

    fun status(key: String, id: Long): TorBoxStatus {
        val url = endpoint("webdl/mylist").newBuilder().addQueryParameter("id", id.toString()).build()
        val result = request(authenticated(key).url(url).build())
        if (result.optString("error") == "ITEM_NOT_FOUND") return TorBoxStatus.Missing
        val job = when (val data = result.opt("data")) {
            is JSONArray -> (0 until data.length()).mapNotNull(data::optJSONObject).find { it.optLong("id", -1) == id }
            is JSONObject -> data.takeIf { it.optLong("id", -1) == id }
            else -> invalid()
        } ?: return TorBoxStatus.Missing
        if ((!job.isNull("error") && job.optString("error").isNotBlank() && job.opt("error") != false) ||
            job.optString("download_state").lowercase() in setOf("error", "failed", "dead", "expired", "missing", "failed_processing")) return TorBoxStatus.Failed
        if (!job.optBoolean("download_finished") || !job.optBoolean("download_present")) return TorBoxStatus.Waiting
        val files = job.optJSONArray("files") ?: invalid()
        return when (files.length()) {
            0 -> invalid()
            1 -> TorBoxStatus.Ready(files.optJSONObject(0)?.optLong("id", -1)?.takeIf { it >= 0 } ?: invalid())
            else -> TorBoxStatus.Ready(null)
        }
    }

    fun download(key: String, id: Long, fileId: Long?, original: String): String {
        // Only TorBox receives the query token. The browser gets the short-lived CDN URL.
        val url = endpoint("webdl/requestdl").newBuilder().addQueryParameter("token", key)
            .addQueryParameter("web_id", id.toString()).addQueryParameter("redirect", "false")
        if (fileId == null) url.addQueryParameter("zip_link", "true") else url.addQueryParameter("file_id", fileId.toString())
        val direct = request(Request.Builder().url(url.build()).build()).optString("data").toHttpUrlOrNull() ?: invalid()
        if (!direct.isHttps || direct.host == "api.torbox.app" || direct.username.isNotEmpty() ||
            direct.password.isNotEmpty() || direct == original.toHttpUrlOrNull() || direct.toString().contains(key) ||
            direct.query?.contains(key) == true || direct.pathSegments.any { it.contains(key) } ||
            direct.fragment?.contains(key) == true) invalid()
        return direct.toString()
    }
}
