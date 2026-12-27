package org.mobilism.material.settings

import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONObject
import org.mobilism.material.R
import org.mobilism.material.data.AppHttp

internal object ThemeRegistry {
    const val themesPage = "https://open-vsx.org/search?q=theme"
    const val marketplacePage = "https://marketplace.visualstudio.com/search?target=VSCode&category=Themes"
    private const val marketplace = "marketplace.visualstudio.com"
    private val component = Regex("[A-Za-z0-9_-][A-Za-z0-9_.+-]{0,127}")
    private val client by lazy {
        AppHttp.builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(20, TimeUnit.SECONDS).build()
    }

    private fun secure(url: HttpUrl) = url.isHttps && url.port == 443 &&
        url.username.isEmpty() && url.password.isEmpty()

    internal fun trusted(url: HttpUrl, microsoft: Boolean) = secure(url) && if (microsoft)
        url.host == marketplace || url.host.endsWith(".vsassets.io")
    else url.host in setOf("open-vsx.org", "openvsx.eclipsecontent.org")

    private data class Extension(val publisher: String, val name: String, val version: String, val microsoft: Boolean) {
        val metadata get() = "https://open-vsx.org/api/$publisher/$name/$version".toHttpUrl()
        val vsix get() = ("https://$marketplace/_apis/public/gallery/publishers/$publisher/" +
            "vsextensions/$name/$version/vspackage").toHttpUrl()
    }

    private fun extension(input: String): Extension? {
        val url = input.trim().toHttpUrlOrNull()?.takeIf(::secure) ?: return null
        val parts = url.pathSegments.dropLastWhile { it.isEmpty() }
        return when (url.host) {
            marketplace -> {
                if (parts != listOf("items")) return null
                val id = url.queryParameterValues("itemName").singleOrNull() ?: return null
                val pair = id.split('.', limit = 2)
                if (pair.size != 2 || !pair.all(component::matches)) return null
                Extension(pair[0], pair[1], "latest", true)
            }
            "open-vsx.org" -> {
                if (parts.size !in 3..4 || parts[0] != "extension" || !parts.drop(1).all(component::matches)) return null
                Extension(parts[1], parts[2], parts.getOrNull(3) ?: "latest", false)
            }
            else -> null
        }
    }

    fun accepts(input: String) = extension(input) != null

    // Only a missing listing may switch registries. Keep the requested version and never forward query parameters.
    fun download(input: String, get: (HttpUrl, Int) -> ByteArray? = ::fetch): ByteArray {
        val extension = extension(input) ?: throw ThemeFileError(R.string.theme_url_invalid)
        val metadata = if (extension.microsoft) null else get(extension.metadata, ThemeImport.maxJson)
        val packageUrl = if (metadata == null) extension.vsix else {
            val files = JSONObject(metadata.decodeToString()).getJSONObject("files")
            files.getString("download").toHttpUrl().also { require(trusted(it, microsoft = false)) }
        }
        return get(packageUrl, ThemeImport.maxPackage) ?: throw ThemeFileError(R.string.theme_download_failed)
    }

    private fun fetch(start: HttpUrl, limit: Int): ByteArray? {
        val microsoft = start.host == marketplace
        var url = start
        repeat(4) {
            require(trusted(url, microsoft))
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.code == 404) return null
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
