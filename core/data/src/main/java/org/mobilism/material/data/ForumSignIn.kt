package org.mobilism.material.data

import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody
import okio.BufferedSink
import org.jsoup.Jsoup

internal object ForumSignIn {
    private val login = "https://forum.mobilism.org/ucp.php?mode=login".toHttpUrl()

    fun body(html: String, username: String, password: String): RequestBody? {
        val form = Jsoup.parse(html).selectFirst("form#login:has(input[type=password][name=password])") ?: return null
        if (!form.attr("method").equals("post", true)) return null
        val action = login.resolve(form.attr("action")) ?: return null
        if (action.newBuilder().removeAllQueryParameters("sid").build() != login) return null
        val button = form.selectFirst("button[name=login], input[type=submit][name=login]") ?: return null
        val fields = FormBody.Builder()
        form.select("input[type=hidden][name]").filter { it.attr("name") in setOf("sid", "form_token", "creation_time") }
            .forEach { fields.add(it.attr("name"), it.attr("value")) }
        if (form.selectFirst("input[name=autologin]") != null) fields.add("autologin", "on")
        val body = fields.add("username", username).add("password", password)
            .add("redirect", "./index.php").add("login", button.attr("value").ifBlank { button.text() }).build()
        return object : RequestBody() {
            override fun contentType() = body.contentType()
            override fun contentLength() = body.contentLength()
            override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
            override fun isOneShot() = true
        }
    }
}
