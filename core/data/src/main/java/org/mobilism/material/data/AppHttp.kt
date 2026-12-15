package org.mobilism.material.data

import android.content.Context
import android.webkit.WebView
import java.net.HttpURLConnection
import java.net.URL
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal const val GATE_VERSION_HEADER = "X-Feature-Gate-Version"

internal fun Response.gateVersion(): Int? = headers.values(GATE_VERSION_HEADER).singleOrNull()
    ?.takeIf { it.length in 1..10 && it.all { char -> char in '0'..'9' } }?.toIntOrNull()

internal class GateVersionObserver(endpoint: String, private val signal: (Int) -> Unit) {
    private val origin = endpoint.toHttpUrlOrNull()?.takeIf { it.isHttps }

    fun observe(response: Response) {
        val url = response.request.url
        if (origin != null && url.isHttps && url.host == origin.host && url.port == origin.port)
            response.gateVersion()?.let(signal)
    }
}

object AppHttp {
    const val USER_AGENT_HEADER = "User-Agent"
    @Volatile private var application: Context? = null
    private val transport = OkHttpClient()

    @Volatile private var gateObserver: GateVersionObserver? = null

    fun initialize(context: Context, serviceEndpoint: String = "", signal: (Int) -> Unit = {}) {
        application = context.applicationContext
        gateObserver = GateVersionObserver(serviceEndpoint, signal)
    }

    private fun currentUserAgent() = AppUserAgent.value(checkNotNull(application) { "AppHttp is not initialized" })

    val client: OkHttpClient by lazy { builder().build() }

    fun builder(base: OkHttpClient = transport): OkHttpClient.Builder = builder(base, ::currentUserAgent)

    internal fun builder(base: OkHttpClient, userAgent: () -> String): OkHttpClient.Builder = base.newBuilder().apply {
        if (interceptors().none { it is Identity }) interceptors().add(0, Identity(userAgent))
    }

    fun openConnection(url: URL): HttpURLConnection = (url.openConnection() as HttpURLConnection).apply {
        setRequestProperty(USER_AGENT_HEADER, currentUserAgent())
    }

    fun webView(context: Context): WebView = webView(context) {}

    fun webView(context: Context, initializeProfile: (WebView) -> Unit): WebView =
        WebView(context).also(initializeProfile).also(::applyBrowserIdentity)

    fun applyBrowserIdentity(view: WebView) {
        view.settings.userAgentString = currentUserAgent()
    }

    private class Identity(private val userAgent: () -> String) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response =
            chain.proceed(chain.request().newBuilder().header(USER_AGENT_HEADER, userAgent()).build())
                .also { gateObserver?.observe(it) }
    }
}
