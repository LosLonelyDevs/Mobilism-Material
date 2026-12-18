package org.mobilism.material.remote

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import org.mobilism.material.MobilismApplication
import org.mobilism.material.data.AuthState

class AppUpdateGateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val request = OneTimeWorkRequestBuilder<RemoteNoticeWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        val operation = WorkManager.getInstance(context)
            .enqueueUniqueWork("app-update-gates", ExistingWorkPolicy.REPLACE, request)
        val pending = goAsync()
        operation.result.addListener({ pending.finish() }, ContextCompat.getMainExecutor(context))
    }
}

class RemoteNoticeWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        val app = applicationContext as MobilismApplication
        if (app.repository.auth.value == AuthState.Restoring) app.repository.restoreSession()
        val auth = app.repository.auth.value
        app.remoteControl.accountChanged((auth as? AuthState.SignedIn)?.username, known = auth != AuthState.Restoring)
        app.remoteControl.refresh(background = true)
        Result.success()
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { Result.success() }
}

internal object RemoteNoticeSchedule {
    fun update(context: Context, minutes: Int) {
        val request = PeriodicWorkRequestBuilder<RemoteNoticeWorker>(minutes.toLong(), TimeUnit.MINUTES)
            .setInitialDelay(minutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("remote-app-notices", ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
