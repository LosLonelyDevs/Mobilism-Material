package org.mobilism.material.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup

object ReleaseThanks {
    private val others = Regex("""\band\s+([0-9,]+)\s+others?\b""", RegexOption.IGNORE_CASE)

    fun count(html: String, id: Long): Long? {
        val page = Jsoup.parse(html, "https://forum.mobilism.org/")
        val heading = page.selectFirst(".page-category-topic h3 a[href], .topic-title a[href]") ?: return null
        val url = heading.absUrl("href").toHttpUrlOrNull() ?: return null
        if (url.host != "forum.mobilism.org" || url.encodedPath != "/viewtopic.php" ||
            url.queryParameterValues("t").singleOrNull() != id.toString()) return null
        val post = page.select(".post[id], div[id]:has(> article .postbody)")
            .firstOrNull { it.id().matches(Regex("p[1-9][0-9]*")) } ?: return null
        val body = post.selectFirst(".postbody") ?: return null
        body.select(".content, .signature, blockquote").remove()
        val names = body.select("#thanks_creators_list a#thanks_creator_link").size.toLong()
        val description = body.selectFirst("#thanks_describe")?.text().orEmpty()
        val extra = others.find(description)?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()
        if (extra != null) return extra.takeIf { it <= Long.MAX_VALUE - names }?.plus(names)
        if (body.selectFirst("#thanks_creators_show_button") != null) return null
        if (names > 0) return names
        val postId = post.id().drop(1)
        return 0L.takeIf { body.select("a[href*=thanks]").any { link ->
            link.absUrl("href").toHttpUrlOrNull()?.queryParameter("thanks") == postId
        } }
    }
}
