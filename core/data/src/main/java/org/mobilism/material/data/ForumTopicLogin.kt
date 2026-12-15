package org.mobilism.material.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup

class ForumTopicLogin private constructor(val url: String, private val id: Long) : Exception() {
    fun read(html: String): TopicContent? = try {
        ForumReleaseParser.linkedTopic(html, id)
    } catch (_: ApiFailure) {
        null
    }

    companion object {
        internal fun fromPage(html: String, id: Long): ForumTopicLogin? {
            val base = "https://forum.mobilism.org/".toHttpUrl()
            val form = Jsoup.parse(html).selectFirst("form#login:has(input[type=password])") ?: return null
            val action = base.resolve(form.attr("action")) ?: return null
            if (action.encodedPath != "/ucp.php" || action.queryParameter("mode") != "login") return null
            val redirect = base.resolve(form.selectFirst("input[name=redirect]")?.attr("value") ?: return null) ?: return null
            if (listOf(action, redirect).any { !it.isHttps || it.host != base.host || it.port != 443 ||
                    it.username.isNotEmpty() || it.password.isNotEmpty() }) return null
            if (redirect.encodedPath != "/viewtopic.php" || redirect.queryParameterValues("t").singleOrNull() != id.toString()) return null
            val url = base.newBuilder().addPathSegment("viewtopic.php")
            redirect.queryParameter("f")?.toLongOrNull()?.takeIf { it > 0 }?.let { url.addQueryParameter("f", it.toString()) }
            return ForumTopicLogin(url.addQueryParameter("t", id.toString()).build().toString(), id)
        }
    }
}
