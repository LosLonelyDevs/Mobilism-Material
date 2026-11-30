package org.mobilism.material

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mobilism.material.data.*
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.ui.DownloadLink
import org.mobilism.material.ui.DownloadLinkRow
import org.mobilism.material.ui.SettingsScreen

class TorBoxDownloadsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val provider = DebridProvider.TorBox
    private val key = "offline-torbox-fixture"
    private val source = "https://gofile.io/d/fixture"
    private val direct = "https://cdn.example/test.apk"
    private val creates = AtomicInteger()
    private val polled = CompletableDeferred<Unit>()
    @Volatile private var ready = false
    @Volatile private var catalogAvailable = true
    private val context by lazy {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = java.util.UUID.randomUUID().toString()
        object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) =
                base.getSharedPreferences("$prefix-$name", mode)
        }
    }
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        assertEquals("api.torbox.app", request.url.host)
        val data = when (request.url.encodedPath.substringAfterLast('/')) {
            "me" -> """{"plan":1}"""
            "hosters" -> """[{"status":true,"name":"GoFile","domains":["gofile.io"]}]"""
            "createwebdownload" -> { creates.incrementAndGet(); """{"webdownload_id":7}""" }
            "mylist" -> {
                polled.complete(Unit)
                """{"id":7,"download_present":$ready,"download_finished":$ready,"files":[{"id":3}]}"""
            }
            "requestdl" -> {
                assertEquals(key, request.url.queryParameter("token"))
                assertEquals("3", request.url.queryParameter("file_id"))
                """"$direct""""
            }
            else -> error("Unknown fixture endpoint")
        }
        val code = if (request.url.encodedPath.endsWith("/hosters") && !catalogAvailable) 503 else 200
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
            .body("""{"success":true,"data":$data}""".toResponseBody()).build()
    }.build()

    @Before fun signInToForum() = runBlocking { signIn("ForumUser") }

    private suspend fun signIn(user: String) {
        val forumClient = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.url.encodedPath.endsWith("/auth/login"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("""{"access_token":"fixture-token"}""".toResponseBody()).build()
        }.build()
        DefaultMobilismRepository(context, client = forumClient).signIn(user, "fixture")
    }

    @Test fun verifiesKeyInSettingsAndOpensOnlyTheResolvedUrlFromTheReleaseRow() = runBlocking {
        val repo = DebridRepository(context, client)
        repo.removeKey(provider)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val opened = AtomicReference<Intent?>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_VIEW) return null
                opened.set(intent)
                return Instrumentation.ActivityResult(Activity.RESULT_OK, null)
            }
        }
        instrumentation.addMonitor(monitor)
        fun capture(name: String) {
            if (InstrumentationRegistry.getArguments().getString("premiumScreenshots") != "true") return
            compose.waitForIdle()
            val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
            java.io.File(compose.activity.getExternalFilesDir(null), "$name.png").outputStream().use {
                check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        try {
            var showRow by mutableStateOf(false)
            compose.setContent { MobilismTheme(reduceMotion = true) {
                val state by repo.state.collectAsState()
                if (showRow) DownloadLinkRow(DownloadLink(source), state, {}, repo::resolve, snackbar = remember { SnackbarHostState() })
                else SettingsScreen(state, repo, {}, {}, {})
            } }
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Premium"))
            compose.onNodeWithText("Premium").performClick()
            compose.onNodeWithContentDescription("Log in (Mobilism Premium)").assertIsDisplayed()
            capture("premium-providers")
            for ((service, expected) in listOf(
                DebridProvider.Mobilism to "https://mblservices.org/amember/signup",
                DebridProvider.MegaDebrid to "https://www.mega-debrid.eu/",
                DebridProvider.RealDebrid to BuildConfig.REAL_DEBRID_REFERRAL_LINK,
                DebridProvider.TorBox to BuildConfig.TORBOX_REFERRAL_LINK,
            )) {
                val add = hasContentDescription((if (service.usesApiKey) "Add API key" else "Log in") + " (${service.label})")
                val get = hasContentDescription("Get Premium (${service.label})")
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(add)
                compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
                val left = compose.onNode(add).fetchSemanticsNode().boundsInRoot
                val right = compose.onNode(get).fetchSemanticsNode().boundsInRoot
                assertEquals(left.center.y, right.center.y, 1f)
                assertTrue(left.right <= right.left)
                compose.onNode(get).performClick()
                assertTrue(opened.getAndSet(null)?.dataString == expected)
            }
            compose.onNodeWithContentDescription("Add API key (TorBox)").performClick()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("TorBox API key"))
            val field = compose.onNodeWithText("TorBox API key").fetchSemanticsNode().boundsInRoot
            val verify = compose.onNodeWithContentDescription("Verify and save")
            verify.assertIsNotEnabled()
            val icon = verify.fetchSemanticsNode().boundsInRoot
            assertTrue(field.right <= icon.left && icon.center.y in field.top..field.bottom)
            capture("premium-api-key")
            compose.onNodeWithText("TorBox API key").performTextInput(key)
            verify.assertIsEnabled().performScrollTo().performClick()
            compose.waitUntil(15_000) { repo.state.value.supporting(source).isNotEmpty() }
            val stored = context.getSharedPreferences("material-debrid-keys", 0).getString("TorBox", "").orEmpty()
            assertTrue(stored.isNotEmpty() && !stored.contains(key))
            ready = true
            compose.runOnIdle { showRow = true }
            compose.onNodeWithTag("premium-download-check", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("GoFile").performClick()
            compose.waitUntil(15_000) { opened.get() != null }
            val intent = requireNotNull(opened.get())
            assertEquals(direct, intent.dataString)
            assertTrue(intent.hasCategory(Intent.CATEGORY_BROWSABLE))
            assertEquals(1, creates.get())
        } finally {
            instrumentation.removeMonitor(monitor)
            repo.removeKey(provider)
        }
    }

    @Test fun interruptedTransferResumesAfterReloadWithoutCreatingAnotherJob() = runBlocking {
        val first = DebridRepository(context, client)
        first.removeKey(provider)
        try {
            first.saveKey(provider, key)
            val resolution = launch { first.resolve(source) }
            withTimeout(10_000) { polled.await() }
            resolution.cancelAndJoin()
            val jobs = context.getSharedPreferences("material-torbox-jobs", 0)
            assertEquals(listOf(7L), jobs.all.values.toList())
            assertTrue(jobs.all.keys.none { it.contains(key) || it.contains(source) })
            val restored = DebridRepository(context, client)
            restored.load()
            catalogAvailable = false
            restored.refresh(provider)
            assertTrue(restored.state.value.supporting(source).isEmpty())
            catalogAvailable = true
            restored.refresh(provider)
            ready = true
            assertEquals(direct, restored.resolve(source))
            assertEquals(1, creates.get())
            assertTrue(jobs.all.isEmpty())
            restored.removeKey(provider)
            assertTrue(restored.state.value.supporting(source).isEmpty())
        } finally { first.removeKey(provider) }
    }

    @Test fun switchingForumUsersStopsAPendingTransfer() = runBlocking {
        val repo = DebridRepository(context, client)
        try {
            repo.saveKey(provider, key)
            val resolution = async { runCatching { repo.resolve(source) }.exceptionOrNull() }
            withTimeout(10_000) { polled.await() }
            signIn("SecondUser")
            ready = true
            assertTrue(withTimeout(10_000) { resolution.await() } is DebridException)
            assertFalse(repo.permitsDownload("SecondUser", source))
            assertEquals(1, creates.get())
        } finally { repo.removeKey(provider) }
    }

    @Test fun triesTorBoxAfterRealDebridRejectsAMirrorBothSupport() = runBlocking {
        val paths = mutableListOf<String>()
        val both = client.newBuilder().apply {
            interceptors().add(0) { chain ->
                val request = chain.request()
                val path = request.url.encodedPath
                paths += path
                val body = when (path) {
                    "/rest/1.0/user" -> """{"id":1,"type":"premium","premium":3600}"""
                    "/rest/1.0/hosts/domains" -> """["send.now"]"""
                    "/rest/1.0/hosts/status" -> """{"send.now":{"supported":1,"status":"up"}}"""
                    "/rest/1.0/unrestrict/link" -> """{"error_code":17}"""
                    "/v1/api/webdl/hosters" -> """{"success":true,"data":[{"status":true,"name":"Send","domains":["send.now"]}]}"""
                    else -> return@add chain.proceed(request)
                }
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                    .body(body.toResponseBody()).build()
            }
        }.build()
        val repo = DebridRepository(context, both)
        val real = DebridProvider.RealDebrid
        try {
            repo.saveKey(real, "offline-real-fixture")
            repo.saveKey(provider, key)
            val mirror = "https://send.now/fixture"
            assertEquals(listOf(real, provider), repo.state.value.supporting(mirror).map { it.provider })
            ready = true
            assertEquals(direct, repo.resolve(mirror))
            assertEquals(listOf("/rest/1.0/unrestrict/link", "/v1/api/webdl/createwebdownload",
                "/v1/api/webdl/mylist", "/v1/api/webdl/requestdl"), paths.takeLast(4))
        } finally {
            repo.removeKey(real)
            repo.removeKey(provider)
        }
    }
}
