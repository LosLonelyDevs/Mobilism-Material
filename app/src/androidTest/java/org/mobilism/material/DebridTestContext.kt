package org.mobilism.material

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.mobilism.material.data.DefaultMobilismRepository

internal class DebridTestContext : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
    private val prefix = UUID.randomUUID().toString()

    override fun getApplicationContext(): Context = this
    override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("$prefix-$name", mode)

    suspend fun signIn(user: String = "ForumUser") {
        val forumClient = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.url.encodedPath.endsWith("/auth/login"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("""{"access_token":"fixture-token"}""".toResponseBody()).build()
        }.build()
        DefaultMobilismRepository(this, client = forumClient).signIn(user, "fixture")
    }
}
