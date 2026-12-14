package org.mobilism.material.data

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Test

class GateVersionObserverTest {
    @Test fun onlyAcceptsOneValidVersionFromConfiguredHttpsOrigin() {
        val seen = mutableListOf<Int>()
        val observer = GateVersionObserver("https://service.example/api/ping") { seen += it }
        fun check(url: String, vararg versions: String) {
            val response = Response.Builder().request(Request.Builder().url(url).build())
                .protocol(Protocol.HTTP_1_1).code(200).message("OK")
            versions.forEach { response.addHeader("X-Feature-Gate-Version", it) }
            observer.observe(response.build())
        }
        val url = "https://service.example/api/latest-apps"
        check(url)
        check(url, "2", "3")
        for (value in listOf("-1", "+1", "2147483648", "1.0", "abc")) check(url, value)
        check("http://service.example/api/ping", "2")
        check("https://service.example.invalid/api/ping", "2")
        check("https://service.example:444/api/ping", "2")
        check(url, "3")
        check("https://service.example/api/app-config", "4")
        assertEquals(listOf(3, 4), seen)
    }
}
