package org.mobilism.material.data

import java.net.URLDecoder
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class TorBoxApiTest {
    private val key = "test+torbox=key"
    private val source = "https://gofile.io/d/test"

    private fun service(json: String, code: Int = 200, inspect: (Request) -> Unit = {}): DebridApi =
        DebridApi(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("api.torbox.app", request.url.host)
            inspect(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
                .body(json.toResponseBody()).build()
        }.build(), message = ::providerTestString)

    private fun success(data: String) = """{"success":true,"data":$data}"""

    @Test fun verifiesPaidPlanWithBearerAndRejectsFreeExpiredAndInvalidResponses() {
        for (plan in 1..3) service(success("""{"plan":$plan,"premium_expires_at":"2099-01-01T00:00:00Z"}""")) {
            assertEquals("/v1/api/user/me", it.url.encodedPath)
            assertEquals("Bearer $key", it.header("Authorization"))
            assertEquals("false", it.url.queryParameter("settings"))
        }.validate(DebridProvider.TorBox, key)
        for (account in listOf("""{"plan":0}""", """{"plan":1,"premium_expires_at":"2000-01-01T00:00:00Z"}""")) {
            assertTrue(assertThrows(DebridException::class.java) {
                service(success(account)).validate(DebridProvider.TorBox, key)
            }.invalidatesAccount)
        }
        assertThrows(DebridException::class.java) { service(success("{}")).validate(DebridProvider.TorBox, key) }
    }

    @Test fun listsOnlineHostAliasesWithoutSendingTheKeyToThePublicCatalog() {
        val hosts = service(success("""[
            {"name":"GoFile","status":true,"domains":["gofile.io","files.example","gofile.io"]},
            {"name":"Down","status":false,"domains":["down.example"]},
            {"name":"Unknown","domains":["unknown.example"]}
        ]""")) {
            assertEquals("/v1/api/webdl/hosters", it.url.encodedPath)
            assertNull(it.header("Authorization"))
            assertNull(it.url.query)
        }.availableHosts(DebridProvider.TorBox, key)
        assertEquals(listOf(SupportedHost("gofile.io", "GoFile"), SupportedHost("files.example", "GoFile")), hosts)
    }

    @Test fun createsAFormJobAndSelectsOnlyTheRequestedId() {
        val id = service(success("""{"webdownload_id":"82"}""")) {
            assertEquals("POST", it.method)
            assertEquals("/v1/api/webdl/createwebdownload", it.url.encodedPath)
            assertEquals("Bearer $key", it.header("Authorization"))
            val body = requireNotNull(it.body)
            assertTrue(body.isOneShot())
            assertEquals("application/x-www-form-urlencoded", body.contentType().toString())
            val encoded = Buffer().also(body::writeTo).readUtf8()
            assertEquals("link=$source", URLDecoder.decode(encoded, "UTF-8"))
        }.torBox.create(key, source)
        val job = """{"id":82,"download_present":true,"download_finished":true,"error":null,"files":[{"id":17}]}"""
        for (payload in listOf(job, """[{"id":53},$job]""")) {
            assertEquals(TorBoxStatus.Ready(17), service(success(payload)) {
                assertEquals("/v1/api/webdl/mylist", it.url.encodedPath)
                assertEquals("82", it.url.queryParameter("id"))
                assertEquals("Bearer $key", it.header("Authorization"))
            }.torBox.status(key, id))
        }
    }

    @Test fun distinguishesPendingFailedMissingAndMultiFileJobs() {
        fun status(data: String) = service(success(data)).torBox.status(key, 1)
        assertEquals(TorBoxStatus.Waiting, status("""{"id":1,"download_present":false}"""))
        assertEquals(TorBoxStatus.Waiting, status("""{"id":1,"download_present":true,"download_finished":false}"""))
        assertEquals(TorBoxStatus.Failed, status("""{"id":1,"download_state":"failed"}"""))
        assertEquals(TorBoxStatus.Failed, status("""{"id":1,"error":"transfer failed"}"""))
        assertEquals(TorBoxStatus.Missing, status("""[{"id":2}]"""))
        assertEquals(TorBoxStatus.Missing, service("""{"success":true,"error":"ITEM_NOT_FOUND"}""", 404).torBox.status(key, 1))
        assertEquals(TorBoxStatus.Ready(null), status("""{"id":1,"download_present":true,"download_finished":true,"files":[{"id":2},{"id":7}]}"""))
    }

    @Test fun requestsFreshCdnLinkForActualFileOrWholeFolder() {
        val direct = "https://cdn.example/file"
        for (fileId in listOf(17L, null)) {
            val result = service(success(""""$direct"""")) {
                assertEquals("/v1/api/webdl/requestdl", it.url.encodedPath)
                assertEquals(key, it.url.queryParameter("token"))
                assertEquals("82", it.url.queryParameter("web_id"))
                assertEquals(fileId?.toString(), it.url.queryParameter("file_id"))
                assertEquals(if (fileId == null) "true" else null, it.url.queryParameter("zip_link"))
                assertEquals("false", it.url.queryParameter("redirect"))
            }.torBox.download(key, 82, fileId, source)
            assertEquals(direct, result)
        }
    }

    @Test fun rejectsRedirectsUnsafeLinksAndSensitiveProviderErrors() {
        for (link in listOf(source, "http://cdn.example/file", "https://user@cdn.example/file",
            "https://api.torbox.app/v1/api/webdl/requestdl", "https://cdn.example/file?t=test%2Btorbox%3Dkey")) {
            val error = assertThrows(DebridException::class.java) {
                service(success(""""$link"""")).torBox.download(key, 82, 17, source)
            }
            assertFalse(error.message.orEmpty().contains(key))
        }
        for ((code, reason) in listOf(403 to "BAD_TOKEN", 500 to "AUTH_ERROR", 500 to "UNSUPPORTED_SITE", 429 to "RATE_LIMIT", 302 to "")) {
            val error = assertThrows(DebridException::class.java) {
                service("""{"success":false,"error":"$reason","detail":"secret $key $source"}""", code)
                    .torBox.create(key, source)
            }
            assertEquals(code == 403, error.invalidatesAccount)
            assertFalse(error.message.orEmpty().contains(key))
            assertFalse(error.message.orEmpty().contains(source))
        }
    }
}
