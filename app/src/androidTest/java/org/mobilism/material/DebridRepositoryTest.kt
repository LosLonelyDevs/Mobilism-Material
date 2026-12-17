package org.mobilism.material

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mobilism.material.data.*

@RunWith(AndroidJUnit4::class)
class DebridRepositoryTest {
    private val context = DebridTestContext()

    @Before fun signInToForum() = runBlocking { context.signIn() }

    @Test fun debridLinkGateHidesProviderWithoutRemovingCredentialsOrAllowingCachedDownloads() = runBlocking {
        val enabled = AtomicBoolean(false)
        var requests = 0
        val source = "https://rapidgator.net/file/fixture"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            val body = when (chain.request().url.encodedPath) {
                "/api/v2/account/infos" -> """{"success":true,"value":{"accountType":1,"premiumLeft":3600}}"""
                "/api/v2/downloader/hosts" -> """{"success":true,"value":[{"status":1,"domains":["rapidgator.net"]}]}"""
                "/api/v2/downloader/add" -> """{"success":true,"value":{"downloadUrl":"https://dl6.debrid.link/dl/fixture"}}"""
                else -> error("Unexpected provider request")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(body.toResponseBody()).build()
        }.build()
        val provider = DebridProvider.DebridLink
        val repository = DebridRepository(context, client, isProviderEnabled = { it != provider || enabled.get() })
        try {
            assertTrue(repository.state.value.accounts.none { it.provider == provider })
            assertTrue(runCatching { repository.saveKey(provider, "fixture-key") }.exceptionOrNull() is DebridException)
            assertEquals(0, requests)
            enabled.set(true)
            repository.syncProviderAvailability()
            repository.saveKey(provider, "fixture-key")
            assertEquals(listOf(provider), repository.state.value.supporting(source).map { it.provider })
            assertTrue(repository.permitsDownload("ForumUser", source))
            assertEquals("https://dl6.debrid.link/dl/fixture", repository.resolve(source))
            enabled.set(false)
            repository.syncProviderAvailability()
            val before = requests
            assertTrue(repository.state.value.accounts.none { it.provider == provider })
            assertFalse(repository.permitsDownload("ForumUser", source))
            assertTrue(runCatching { repository.resolve(source) }.exceptionOrNull() is DebridException)
            repository.load()
            assertEquals(before, requests)
            assertTrue(context.getSharedPreferences("material-debrid-keys", 0).contains(provider.name))
            enabled.set(true)
            repository.syncProviderAvailability()
            repository.load()
            assertTrue(repository.state.value.accounts.single { it.provider == provider }.hostsVerified)
            assertTrue(repository.permitsDownload("ForumUser", source))
        } finally { repository.removeKey(provider) }
    }

    @Test fun debridLinkTracksActiveCatalogDomainsOnRefresh() = runBlocking {
        val active = AtomicBoolean(true)
        val source = "https://dailyuploads.net/examplefile1"
        val alias = "https://dailyuploads.io/examplefile1"
        val inactive = "https://wdupload.com/file/example"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val body = when (chain.request().url.encodedPath) {
                "/api/v2/account/infos" -> """{"success":true,"value":{"accountType":1,"premiumLeft":3600}}"""
                "/api/v2/downloader/hosts" -> """{"success":true,"value":[
                    {"name":"dailyuploads","type":"host","status":${if (active.get()) 1 else 0},
                     "domains":["dailyuploads.net","dailyuploads.io"]},
                    {"name":"wdupload","type":"host","status":0,"domains":["wdupload.com"]}
                ]}"""
                else -> error("Unexpected provider request")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(body.toResponseBody()).build()
        }.build()
        val provider = DebridProvider.DebridLink
        val repository = DebridRepository(context, client)
        try {
            repository.saveKey(provider, "fixture-key")
            assertEquals(listOf(provider), repository.state.value.supporting(source).map { it.provider })
            assertEquals(listOf(provider), repository.state.value.supporting(alias).map { it.provider })
            assertTrue(repository.permitsDownload("ForumUser", source))
            assertTrue(repository.state.value.supporting(inactive).isEmpty())
            active.set(false)
            repository.refresh(provider)
            assertTrue(repository.state.value.supporting(source).isEmpty())
            assertFalse(repository.permitsDownload("ForumUser", source))
        } finally { repository.removeKey(provider) }
    }

    @Test fun mixedProviderFailuresKeepSubscriptionErrorVisible() = runBlocking {
        val source = "https://rapidgator.net/file/fixture"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            val code = when (path) {
                "/rest/1.0/unrestrict/link" -> 404
                "/api/v2/downloader/add" -> 403
                else -> 200
            }
            val body = when (path) {
                "/rest/1.0/user" -> """{"id":1,"type":"premium","premium":3600}"""
                "/rest/1.0/hosts/domains" -> """["rapidgator.net"]"""
                "/rest/1.0/hosts/status" -> """{"rapidgator.net":{"supported":1,"status":"up"}}"""
                "/rest/1.0/unrestrict/link" -> """{"error_code":7}"""
                "/api/v2/account/infos" -> """{"success":true,"value":{"accountType":1,"premiumLeft":3600}}"""
                "/api/v2/downloader/hosts" -> """{"success":true,"value":[{"status":1,"domains":["rapidgator.net"]}]}"""
                "/api/v2/downloader/add" -> """{"success":false,"error":"notFreeHost"}"""
                else -> error("Unexpected provider request")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
                .body(body.toResponseBody()).build()
        }.build()
        val repository = DebridRepository(context, client)
        try {
            repository.saveKey(DebridProvider.RealDebrid, "real-fixture")
            repository.saveKey(DebridProvider.DebridLink, "link-fixture")
            val error = runCatching { repository.resolve(source) }.exceptionOrNull() as DebridException
            assertFalse(error.fileUnavailable)
            assertTrue(error.message.orEmpty().contains("Real-Debrid:"))
            assertTrue(error.message.orEmpty().contains("Debrid-Link:"))
            assertTrue(error.message.orEmpty().contains(context.getString(
                org.mobilism.material.data.R.string.debrid_link_subscription_required)))
        } finally {
            repository.removeKey(DebridProvider.RealDebrid)
            repository.removeKey(DebridProvider.DebridLink)
        }
    }

    @Test fun automaticReloadsAreThrottledButManualRefreshAndExpiryStillWork() = runBlocking {
        var calls = 0
        var time = 1_000L
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            val request = chain.request()
            val body = when {
                request.url.encodedPath.endsWith("/user") -> """{"id":1,"type":"premium","premium":3600}"""
                request.url.encodedPath.endsWith("/hosts/domains") -> """["send.now"]"""
                request.url.encodedPath.endsWith("/hosts/status") -> """{"send.now":{"supported":1,"status":"up"}}"""
                else -> error("Unexpected provider request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                .body(body.toResponseBody()).build()
        }.build()
        val repository = DebridRepository(context, client, now = { time })
        try {
            repository.saveKey(DebridProvider.RealDebrid, "fixture")
            val restored = DebridRepository(context, client, now = { time })
            val before = calls
            restored.load()
            assertEquals(before + 3, calls)
            repeat(10) { restored.load() }
            assertEquals(before + 3, calls)
            restored.refresh(DebridProvider.RealDebrid)
            assertEquals(before + 6, calls)
            time += 15 * 60_000
            restored.load()
            assertEquals(before + 9, calls)
            assertTrue(restored.state.value.accounts.single { it.provider == DebridProvider.RealDebrid }.hostsVerified)
        } finally { repository.removeKey(DebridProvider.RealDebrid) }
    }

    @Test fun expiredMegaSessionRenewsAfterReloadAndDuringConcurrentDownloads() = runBlocking {
        var signIns = 0
        var rejectedToken = "renewal-token-1"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = when (request.url.queryParameter("action")) {
                "connectUser" -> {
                    signIns++
                    """{"response_code":"ok","token":"renewal-token-$signIns","vip_end":${System.currentTimeMillis() / 1000 + 3600}}"""
                }
                "getHostersList" -> """{"response_code":"ok","hosters":[{"name":"Send.now","domains":["send.now"],"status":"up"}]}"""
                "getUserHistory", "getLink" -> when {
                    request.url.queryParameter("token") == rejectedToken -> """{"response_code":"TOKEN_ERROR"}"""
                    request.url.queryParameter("action") == "getLink" -> """{"response_code":"ok","debridLink":"https://example.org/direct"}"""
                    else -> """{"response_code":"ok","history":[]}"""
                }
                else -> error("Unexpected action")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        val first = DebridRepository(context, client)
        try {
            first.connectMegaDebrid("sample-user", "private-password")
            val saved = context.getSharedPreferences("material-debrid-keys", 0).getString("MegaDebrid", "").orEmpty()
            assertTrue(saved.isNotBlank())
            for (secret in listOf("sample-user", "private-password", "renewal-token-1")) assertFalse(saved.contains(secret))
            val restored = DebridRepository(context, client)
            restored.load()
            assertEquals(2, signIns)
            assertTrue(restored.state.value.accounts.single { it.provider == DebridProvider.MegaDebrid }.validated)
            rejectedToken = "renewal-token-2"
            val results = kotlinx.coroutines.coroutineScope {
                listOf(async { restored.resolve("https://send.now/file") },
                    async { restored.resolve("https://send.now/other") }).map { it.await() }
            }
            assertEquals(listOf("https://example.org/direct", "https://example.org/direct"), results)
            assertEquals(3, signIns)
            restored.removeKey(DebridProvider.MegaDebrid)
            assertFalse(context.getSharedPreferences("material-debrid-keys", 0).contains("MegaDebrid"))
            assertTrue(restored.state.value.supporting("https://send.now/file").isEmpty())
        } finally { first.removeKey(DebridProvider.MegaDebrid) }
    }

    @Test fun bothProvidersRefreshWithoutContactingMobilismAndKeepStaleHostsInactive() = runBlocking {
        val requestedHosts = mutableListOf<String>()
        var failHostRefresh = false
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requestedHosts += request.url.host
            val action = request.url.queryParameter("action")
            val body = when {
                request.url.host == "forum.mobilism.org" -> error("Bundled host list must not contact the forum")
                request.url.encodedPath.endsWith("/user") -> """{"id":1,"type":"premium","premium":3600}"""
                request.url.encodedPath.endsWith("/hosts/domains") -> """["send.now","uploadrar.com","unrelated.example.org"]"""
                request.url.encodedPath.endsWith("/hosts/status") -> if (failHostRefresh) """{"error_code":5}""" else
                    """{"uploadrar.com":{"supported":1,"status":"down","name":"Uploadrar"}}"""
                action == "getUserHistory" -> """{"response_code":"ok","history":[]}"""
                action == "connectUser" -> """{"response_code":"ok","token":"test-only-token","vip_end":${System.currentTimeMillis() / 1000 + 3600}}"""
                action == "getHostersList" -> if (failHostRefresh) """{"response_code":"SERVER_ERROR"}""" else
                    """{"response_code":"ok","hosters":[{"name":"Send.now","domains":["send.now"],"status":"up"},{"name":"Uploadrar","domains":["uploadrar.com"],"status":"down"}]}"""
                else -> error("Unexpected provider request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        var enabled = false
        val repository = DebridRepository(context, client, isEnabled = { enabled })
        try {
            assertTrue(DebridRepository(context, client).state.value.enabled)
            val disabled = DebridRepository(context, client, isEnabled = { false })
            disabled.load()
            disabled.refresh(DebridProvider.RealDebrid)
            assertTrue(runCatching { disabled.saveKey(DebridProvider.RealDebrid, "test-only-token") }.exceptionOrNull() is DebridException)
            assertTrue(requestedHosts.isEmpty())
            enabled = true
            repository.syncProviderAvailability()
            assertTrue(repository.state.value.enabled)
            assertTrue(repository.fileHosts().any { it.domain == "send.now" })
            assertTrue(requestedHosts.isEmpty())
            assertTrue(runCatching { repository.saveKey(DebridProvider.MegaDebrid, "application-key") }.exceptionOrNull() is DebridException)
            repository.saveKey(DebridProvider.RealDebrid, "test-only-token")
            repository.connectMegaDebrid("sample", "test-password")
            assertEquals(2, repository.state.value.supporting("https://send.now/file").size)
            assertTrue(repository.state.value.supporting("https://uploadrar.com/file").isEmpty())
            assertTrue(repository.state.value.supporting("https://unrelated.example.org/file").isEmpty())
            failHostRefresh = true
            for (provider in DebridProvider.entries) repository.refresh(provider)
            assertTrue(repository.state.value.accounts.filter { it.configured }.all { it.validated && !it.hostsVerified && it.error != null })
            assertTrue(repository.state.value.supporting("https://send.now/file").isEmpty())
            failHostRefresh = false
            for (provider in DebridProvider.entries) repository.refresh(provider)
            assertEquals(2, repository.state.value.supporting("https://send.now/file").size)
            assertTrue(repository.state.value.accounts.all { it.error == null && !it.busy })
            assertEquals(setOf("api.real-debrid.com", "www.mega-debrid.eu"), requestedHosts.toSet())
            enabled = false
            repository.deactivate()
            val before = requestedHosts.size
            repository.load()
            repository.refresh(DebridProvider.RealDebrid)
            assertTrue(runCatching { repository.resolve("https://send.now/file") }.exceptionOrNull() is DebridException)
            assertTrue(runCatching { repository.saveKey(DebridProvider.RealDebrid, "replacement-token") }.exceptionOrNull() is DebridException)
            assertEquals(before, requestedHosts.size)
            assertFalse(repository.state.value.enabled)
            assertTrue(repository.state.value.supporting("https://send.now/file").isEmpty())
            enabled = true
            repository.load()
            assertEquals(setOf(DebridProvider.RealDebrid, DebridProvider.MegaDebrid),
                repository.state.value.accounts.filter { it.configured }.map { it.provider }.toSet())
            assertEquals(2, repository.state.value.supporting("https://send.now/file").size)
            context.getSharedPreferences("material-debrid-hosts", 0).edit().remove("mega-premium-until").commit()
            repository.refresh(DebridProvider.MegaDebrid)
            val restored = repository.state.value.accounts.single { it.provider == DebridProvider.MegaDebrid }
            assertTrue(restored.configured && restored.validated && restored.hostsVerified)
            assertNull(restored.error)
        } finally {
            for (provider in DebridProvider.entries) repository.removeKey(provider)
        }
    }
}
