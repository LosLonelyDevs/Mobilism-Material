package org.mobilism.material.usage

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import org.mobilism.material.data.AppHttp
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.mobilism.material.BuildConfig
import org.mobilism.material.MobilismApplication
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

class DailyUsageWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as MobilismApplication
        val store = app.dailyUsage
        if (!DailyUsageSchedule.configured || !store.enabled.value) return@withContext Result.success()
        val body = inputData.getString("day")?.let { value ->
            runCatching { store.storedReport(LocalDate.parse(value)) }.getOrNull()
        } ?: inputData.getString("report") ?: return@withContext Result.failure()
        try {
            val report = JSONObject(body)
            val day = LocalDate.parse(report.getString("day"))
            if (!reportDayIsValid(day, LocalDate.now(ZoneOffset.UTC)) || store.journal.wasSent(day)) {
                return@withContext Result.success()
            }
            val (payload, acknowledge) = app.usagePayload(body)
            val request = Request.Builder().url(BuildConfig.DAILY_USAGE_ENDPOINT)
                .post(payload.toRequestBody("application/json".toMediaType())).build()
            val client = AppHttp.builder().followRedirects(false).followSslRedirects(false)
                .addInterceptor(app.appWriteAttestation.interceptor("usage")).callTimeout(20, TimeUnit.SECONDS).build()
            client.newCall(request).execute().use { response ->
                if (response.code == 200) {
                    val source = response.body?.source() ?: return@withContext Result.retry()
                    source.request(4097)
                    if (source.buffer.size > 4096) return@withContext Result.failure()
                    val receipt = JSONObject(source.readUtf8())
                    if (receipt.optBoolean("accepted") && receipt.optString("pingId") == report.getString("pingId") &&
                        receipt.optString("day") == day.toString()) {
                        acknowledge(response)
                        if (store.journal.markSent(day)) Result.success() else Result.retry()
                    } else Result.retry()
                } else if (response.code == 428 && runAttemptCount < 2) Result.retry()
                else if (response.code in listOf(408, 429) || response.code >= 500) Result.retry()
                else Result.failure()
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { Result.retry() }
    }
}

object DailyUsageSchedule {
    const val TAG = "daily-anonymous-usage"
    val configured: Boolean get() = !BuildConfig.DEBUG && BuildConfig.DAILY_USAGE_ENDPOINT.isNotBlank()

    suspend fun recordForegroundUse(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext as MobilismApplication
        val store = app.dailyUsage
        if (!configured || !store.enabled.value) return@withContext
        val day = LocalDate.now(ZoneOffset.UTC)
        store.report(day) {
            preferenceCountsSnapshot(app.appearance.savedSelection(), app.developer.state.value.enabled,
                app.contentPreferences.customCategoriesEnabled.value)
        } ?: return@withContext
        val work = OneTimeWorkRequestBuilder<DailyUsageWorker>()
            // The durable report can exceed WorkManager's 10 KiB data limit.
            .setInputData(workDataOf("day" to day.toString())).addTag(TAG)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork("$TAG-$day", ExistingWorkPolicy.KEEP, work)
    }
}
