package org.mobilism.material.data

import android.webkit.CookieManager
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.json.JSONArray

/** One instance per API sign-in. A request keeps its original account even during sign-out. */
internal class ForumSession(private val userId: Long?) : Interceptor {
    private val root = "https://forum.mobilism.org/".toHttpUrl()
    private val cookies = mutableListOf<Cookie>()
    private val authName = Regex("""[a-zA-Z0-9_]+_(u|sid|k)""")
    val connected = MutableStateFlow(false)
    var persist: ((JSONArray) -> Unit)? = null
    val requestScope = java.util.UUID.randomUUID().toString()

    fun client(base: OkHttpClient): OkHttpClient = base.newBuilder().apply {
        val index = interceptors().indexOfFirst { it is BrowserCookiesInterceptor }
        interceptors()[index] = this@ForumSession
        cookieJar(okhttp3.CookieJar.NO_COOKIES)
        cache(null)
    }.build()

    private fun member(list: List<Cookie>): Boolean = list.any { cookie ->
        val id = cookie.value.toLongOrNull()
        cookie.name.endsWith("_u") && id != null && id > 1 && (userId == null || userId == id) &&
            list.any { it.name == cookie.name.dropLast(1) + "sid" && it.value.isNotEmpty() }
    }

    @Synchronized fun restore(saved: JSONArray?) {
        if (saved == null) return
        val valid = (0 until saved.length()).mapNotNull { Cookie.parse(root, saved.optString(it)) }
            .filter { it.expiresAt > System.currentTimeMillis() && authName.matches(it.name) }
        if (member(valid)) {
            cookies.addAll(valid)
            connected.value = true
        }
    }

    @Synchronized fun snapshot(): JSONArray = JSONArray().apply {
        if (connected.value) cookies.filter { authName.matches(it.name) }.forEach { put(it.toString()) }
    }

    // A browser sign-in can choose a different account. Only adopt a matching forum ID.
    @Synchronized fun adopt(header: String): Boolean {
        if (userId == null) return false
        val incoming = header.split(';').mapNotNull { Cookie.parse(root, it.trim() + "; Secure; Path=/") }
            .filter { authName.matches(it.name) || it.name == "cf_clearance" }
        if (!member(incoming) || incoming.any { it.name.endsWith("_u") && it.value.toLongOrNull() != userId }) return false
        cookies.clear()
        update(incoming)
        return connected.value
    }

    @Synchronized private fun update(updates: List<Cookie>) {
        val before = snapshot().toString()
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt <= now }
        for (item in updates) {
            cookies.removeAll { it.name == item.name && it.path == item.path }
            if (item.expiresAt > now && cookies.size < 64) cookies.add(item)
        }
        if (cookies.any { it.name.endsWith("_u") && (it.value.toLongOrNull() ?: 0) > 1 &&
                userId != null && it.value.toLongOrNull() != userId }) cookies.clear()
        connected.value = member(cookies)
        val after = snapshot()
        if (after.toString() != before) persist?.invoke(after)
    }

    @Synchronized private fun header(url: HttpUrl): String {
        if (cookies.any { it.expiresAt <= System.currentTimeMillis() }) update(emptyList())
        val values = cookies.filter { it.matches(url) }.map { it.name + "=" + it.value }.toMutableList()
        if (values.none { it.startsWith("cf_clearance=") }) {
            runCatching { CookieManager.getInstance().getCookie(root.toString()) }.getOrNull()
                ?.split(';')?.map(String::trim)?.firstOrNull { it.startsWith("cf_clearance=") }?.let(values::add)
        }
        return values.joinToString("; ")
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        require(url.isHttps && url.host == root.host && url.port == 443)
        val builder = request.newBuilder().removeHeader("Cookie").removeHeader("X-Auth-Token")
        header(url).takeIf(String::isNotEmpty)?.let { builder.header("Cookie", it) }
        val response = chain.proceed(builder.build())
        val updates = Cookie.parseAll(url, response.headers)
        if (updates.isNotEmpty()) update(updates)
        return response
    }
}
