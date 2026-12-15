package org.mobilism.material.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DebridLinkApiTest {
    private val key = "test-private-key"
    private val original = "https://rapidgator.net/file/123"
    private val direct = "https://dl6.debrid.link/dl/example"

    private fun api(body: String, status: Int = 200, inspect: (Request) -> Unit = {}): DebridApi =
        DebridApi(OkHttpClient.Builder().addInterceptor { chain ->
            inspect(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(status).message("Test response")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build(), message = ::providerTestString)

    @Test fun validatesPremiumAndLifetimeWithBearerKey() {
        for ((type, left) in listOf(1 to 3600, 2 to 0)) {
            api("""{"success":true,"value":{"accountType":$type,"premiumLeft":$left}}""") { request ->
                assertEquals("GET", request.method)
                assertEquals("https://debrid-link.com/api/v2/account/infos", request.url.toString())
                assertEquals("Bearer $key", request.header("Authorization"))
                assertNull(request.url.query)
            }.validate(DebridProvider.DebridLink, key)
        }
        for ((type, left) in listOf(0 to 0, 1 to 0)) {
            val failure = assertThrows(DebridException::class.java) {
                api("""{"success":true,"value":{"accountType":$type,"premiumLeft":$left}}""")
                    .validate(DebridProvider.DebridLink, key)
            }
            assertTrue(failure.invalidatesAccount)
        }
    }

    @Test fun usesPublicHostCatalogAndSkipsUnavailableHosts() {
        val hosts = api("""{"success":true,"value":[
            {"name":"rapidgator","type":"host","status":1,"domains":["rapidgator.net","rg.to"]},
            {"name":"offline","type":"host","status":0,"domains":["offline.example"]},
            {"name":"alias","type":"host","status":2,"domains":["www.rapidgator.net","filedot.sc"]}
        ]}""") { request ->
            assertEquals("GET", request.method)
            assertEquals("/api/v2/downloader/hosts", request.url.encodedPath)
            assertEquals("host", request.url.queryParameter("types"))
            assertNull(request.header("Authorization"))
        }.availableHosts(DebridProvider.DebridLink, key)
        assertEquals(listOf("rapidgator.net", "rg.to", "filedot.sc"), hosts.map { it.domain })
    }

    @Test fun generatesDirectLinkWithJsonAndNeverPlacesKeyInUrl() {
        val result = api("""{"success":true,"value":{"downloadUrl":"$direct","expired":false}}""") { request ->
            assertEquals("POST", request.method)
            assertEquals("https://debrid-link.com/api/v2/downloader/add", request.url.toString())
            assertEquals("Bearer $key", request.header("Authorization"))
            assertEquals("application", request.body?.contentType()?.type)
            assertEquals("json", request.body?.contentType()?.subtype)
            assertTrue(request.body!!.isOneShot())
            val bytes = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            assertEquals(original, JSONObject(bytes).getString("url"))
            assertFalse(bytes.contains(key))
        }.resolve(DebridProvider.DebridLink, key, original)
        assertEquals(direct, result)
    }

    @Test fun acceptsOneFileButDoesNotSilentlyChooseAmongSeveral() {
        assertEquals(direct, api("""{"success":true,"value":[{"downloadUrl":"$direct"}]}""")
            .resolve(DebridProvider.DebridLink, key, original))
        val failure = assertThrows(DebridException::class.java) {
            api("""{"success":true,"value":[{"downloadUrl":"$direct"},{"downloadUrl":"https://dl6.debrid.link/other"}]}""")
                .resolve(DebridProvider.DebridLink, key, original)
        }
        assertTrue(failure.message.orEmpty().contains("multiple files"))
    }

    @Test fun upgradesHttpLinksFromDebridLinkDownloadServers() {
        val http = "http://dl117-4.debrid.link/dl/example"
        assertEquals("https://dl117-4.debrid.link/dl/example",
            api("""{"success":true,"value":{"downloadUrl":"$http"}}""")
                .resolve(DebridProvider.DebridLink, key, original))
        for (url in listOf("http://other.example/dl/example", "http://dl117-4.debrid.link/other",
            "http://dl117-4.debrid.link.evil.example/dl/example")) {
            assertThrows(DebridException::class.java) {
                api("""{"success":true,"value":{"downloadUrl":"$url"}}""")
                    .resolve(DebridProvider.DebridLink, key, original)
            }
        }
    }

    @Test fun rejectsPendingAndUnsafeDirectLinks() {
        for (value in listOf("http://untrusted.example/dl/test", "https://user:pass@dl6.debrid.link/dl/test",
            original, "https://dl6.debrid.link/dl/$key", "javascript:alert(1)")) {
            assertThrows(DebridException::class.java) {
                api("""{"success":true,"value":{"downloadUrl":"$value"}}""")
                    .resolve(DebridProvider.DebridLink, key, original)
            }
        }
        val pending = assertThrows(DebridException::class.java) {
            api("""{"success":true,"value":{"downloadUrl":"$direct","isProcessing":true}}""")
                .resolve(DebridProvider.DebridLink, key, original)
        }
        assertTrue(pending.message.orEmpty().contains("preparing"))
    }

    @Test fun classifiesProviderErrorsWithoutDisplayingPrivateData() {
        for ((code, invalidates, unavailable) in listOf(
            Triple("badToken", true, false), Triple("notFreeHost", true, false),
            Triple("hostNotValid", false, false), Triple("fileNotFound", false, true),
            Triple("floodDetected", false, false),
        )) {
            val error = assertThrows(DebridException::class.java) {
                api("""{"success":false,"error":"$code","details":"$key"}""", 403)
                    .resolve(DebridProvider.DebridLink, key, original)
            }
            assertEquals(code, invalidates, error.invalidatesAccount)
            assertEquals(code, unavailable, error.fileUnavailable)
            assertFalse(error.message.orEmpty().contains(key))
        }
    }
}
