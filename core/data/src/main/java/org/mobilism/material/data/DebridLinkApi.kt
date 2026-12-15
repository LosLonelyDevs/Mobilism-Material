package org.mobilism.material.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject

internal class DebridLinkApi(private val message: (Int) -> String, private val request: (Request) -> JSONObject) {
    private val base = "https://debrid-link.com/api/v2/"

    private fun invalid(): Nothing = throw DebridException(message(R.string.debrid_invalid_response))
    private fun authenticated(key: String) = Request.Builder().header("Authorization", "Bearer $key")

    fun validate(key: String) {
        val account = request(authenticated(key).url(base + "account/infos").build()).optJSONObject("value") ?: invalid()
        val type = account.optInt("accountType", -1)
        val left = account.optLong("premiumLeft", -1)
        if (type !in 0..2 || left < 0) invalid()
        if (type == 0 || (type == 1 && left == 0L))
            throw DebridException(message(R.string.debrid_link_subscription_required), true)
    }

    fun hosts(): List<SupportedHost> {
        val hosts = request(Request.Builder().url(base + "downloader/hosts?types=host").build())
            .optJSONArray("value") ?: invalid()
        return buildList {
            for (index in 0 until hosts.length()) {
                val host = hosts.optJSONObject(index) ?: continue
                if (host.optInt("status") < 1) continue
                val domains = host.optJSONArray("domains") ?: continue
                for (entry in 0 until domains.length()) {
                    val domain = HostMatcher.domain(domains.optString(entry)) ?: continue
                    add(SupportedHost(domain, HostMatcher.displayName(domain)))
                }
            }
        }.distinctBy { it.domain }
    }

    fun resolve(key: String, original: String): String {
        val source = original.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
            ?: throw DebridException(message(R.string.debrid_invalid_link))
        val json = JSONObject().put("url", source.toString()).toString()
        val body = json.toRequestBody("application/json".toMediaType())
        // The service may count each submission against the account's link quota.
        val oneShot = object : RequestBody() {
            override fun contentType() = body.contentType()
            override fun contentLength() = body.contentLength()
            override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
            override fun isOneShot() = true
        }
        val result = request(authenticated(key).url(base + "downloader/add").post(oneShot).build())
        val link = when (val value = result.opt("value")) {
            is JSONObject -> value
            is JSONArray -> when (value.length()) {
                1 -> value.optJSONObject(0) ?: invalid()
                else -> throw DebridException(message(R.string.debrid_link_multiple_files))
            }
            else -> invalid()
        }
        if (link.optBoolean("isProcessing")) throw DebridException(message(R.string.debrid_link_processing))
        if (link.optBoolean("expired")) invalid()
        val returned = link.optString("downloadUrl").toHttpUrlOrNull() ?: invalid()
        // Accounts with HTTPS disabled can receive an HTTP link from Debrid-Link's own download CDN.
        val direct = if (!returned.isHttps && returned.host.endsWith(".debrid.link") &&
            returned.encodedPath.startsWith("/dl/")) returned.newBuilder().scheme("https").build() else returned
        if (!direct.isHttps || direct.username.isNotEmpty() || direct.password.isNotEmpty() ||
            direct == source || direct.toString().contains(key)) invalid()
        return direct.toString()
    }

    fun failure(code: String, status: Int): DebridException = when (code) {
        "badToken" -> DebridException(message(R.string.debrid_invalid_token), true)
        "notFreeHost" -> DebridException(message(R.string.debrid_link_subscription_required), true)
        "unverifiedEmail" -> DebridException(message(R.string.debrid_access_denied))
        "floodDetected" -> DebridException(message(R.string.debrid_rate_limit))
        "maxLink", "maxLinkHost", "maxData", "maxDataHost" ->
            DebridException(message(R.string.debrid_account_limit))
        "hostNotValid" -> DebridException(message(R.string.debrid_link_unsupported_host))
        "maintenanceHost", "fileNotAvailable" -> DebridException(message(R.string.debrid_link_host_unavailable))
        "fileNotFound", "infringingFile" ->
            DebridException(message(R.string.debrid_link_file_unavailable), fileUnavailable = true)
        "badFilePassword" -> DebridException(message(R.string.debrid_file_password))
        "badFileUrl", "badArguments" -> DebridException(message(R.string.debrid_invalid_link))
        "notDebrid" -> DebridException(message(R.string.debrid_link_unresolved))
        "internalError", "freeServerOverload" -> DebridException(message(R.string.debrid_service_unavailable))
        else -> when (status) {
            401 -> DebridException(message(R.string.debrid_invalid_token), true)
            403 -> DebridException(message(R.string.debrid_access_denied))
            429 -> DebridException(message(R.string.debrid_rate_limit))
            in 500..599 -> DebridException(message(R.string.debrid_service_unavailable))
            else -> DebridException(message(R.string.debrid_request_failed))
        }
    }
}
