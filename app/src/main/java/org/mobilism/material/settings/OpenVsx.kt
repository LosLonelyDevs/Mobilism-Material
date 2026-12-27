package org.mobilism.material.settings

import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONObject
import org.mobilism.material.R
import org.mobilism.material.data.AppHttp

internal object OpenVsx {
    const val themesPage = "https://open-vsx.org/search?q=theme"
    private val client by lazy {
        AppHttp.builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(20, TimeUnit.SECONDS).build()
    }

    private fun trusted(url: HttpUrl) = url.isHttps && url.port == 443 &&
        url.username.isEmpty() && url.password.isEmpty() &&
        url.host in setOf("open-vsx.org", "openvsx.eclipsecontent.org")

    internal fun metadataUrl(input: String): HttpUrl {
        val url = input.trim().toHttpUrlOrNull()
        val parts = url?.pathSegments.orEmpty().dropLastWhile { it.isEmpty() }
        if (url == null || !trusted(url) || url.host != "open-vsx.org" ||
            parts.size !in 3..4 || parts[0] != "extension" ||
            parts.drop(1).any { !it.matches(Regex("[A-Za-z0-9_-][A-Za-z0-9_.+-]{0,127}")) })
            throw ThemeFileError(R.string.theme_url_invalid)
        val version = parts.getOrNull(3) ?: "latest"
        return "https://open-vsx.org/api/${parts[1]}/${parts[2]}/$version".toHttpUrl()
    }

    fun download(input: String, get: (HttpUrl, Int) -> ByteArray = ::fetch): ByteArray {
        val metadata = get(metadataUrl(input), ThemeImport.maxJson)
        val files = JSONObject(metadata.decodeToString()).getJSONObject("files")
        val packageUrl = files.getString("download").toHttpUrl()
        require(trusted(packageUrl))
        return get(packageUrl, ThemeImport.maxPackage)
    }

    private fun fetch(start: HttpUrl, limit: Int): ByteArray {
        var url = start
        repeat(4) {
            require(trusted(url))
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.isRedirect) {
                    url = checkNotNull(url.resolve(checkNotNull(response.header("Location"))))
                } else {
                    check(response.isSuccessful)
                    val body = checkNotNull(response.body)
                    if (body.contentLength() > limit) throw ThemeFileError(R.string.theme_too_large)
                    return ThemeImport.bytes(body.byteStream(), limit)
                }
            }
        }
        throw ThemeFileError(R.string.theme_download_failed)
    }
}
