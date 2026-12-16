package org.mobilism.material.data

import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class ConfigFetchException(val retryAfterMs: Long) : IOException("Remote configuration unavailable")

class RemoteConfigClient(usageEndpoint: String,
    private val client: OkHttpClient = AppHttp.builder().callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false).retryOnConnectionFailure(false).build(),
    private val androidApi: Int = android.os.Build.VERSION.SDK_INT) {
    private val endpoint = endpoint(usageEndpoint)

    suspend fun fetch(gates: GateRequest? = null): RemoteAppConfig = withContext(Dispatchers.IO) {
        val url = endpoint ?: throw IOException("Remote configuration is not configured")
        val request = Request.Builder().url(url).header("Accept", "application/json")
        if (gates != null) {
            val body = JSONObject().put("usernameHash", gates.usernameHash ?: JSONObject.NULL)
                .put("androidApi", androidApi)
            request.header("X-Gate-Sampling", "1")
                .header("X-Supported-Gates", FeatureGate.values().joinToString(",") { it.wireKey })
                .post(body.toString().toRequestBody("application/json".toMediaType()))
        }
        client.newCall(request.build()).execute().use { response ->
            if (!response.isSuccessful) throw ConfigFetchException(
                retryAfterMillis(response.header("Retry-After"), System.currentTimeMillis()))
            val source = response.body?.source() ?: throw IOException("Empty configuration")
            val limit = RemoteAppConfig.maxResponseBytes(gates != null).toLong()
            source.request(limit + 1)
            if (source.buffer.size > limit) throw IOException("Configuration too large")
            RemoteAppConfig.parse(source.readUtf8(), withGates = gates != null)
                .copy(gateVersion = response.gateVersion())
        }
    }

    companion object {
        fun endpoint(usageEndpoint: String): String? = serviceEndpoint(usageEndpoint, "/api/app-config")
    }
}

internal fun serviceEndpoint(usageEndpoint: String, path: String): String? = runCatching {
    val uri = URI(usageEndpoint)
    require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.query == null && uri.fragment == null)
    uri.resolve(path).toString()
}.getOrNull()
