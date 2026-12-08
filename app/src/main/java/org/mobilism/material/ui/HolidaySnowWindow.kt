package org.mobilism.material.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import java.time.Clock
import java.time.LocalDate

private val holidaySnowDates = LocalDate.of(2026, 12, 24)..LocalDate.of(2027, 1, 1)

internal fun isHolidaySnowAvailable(clock: Clock = Clock.systemDefaultZone()): Boolean =
    LocalDate.now(clock) in holidaySnowDates

@Composable
internal fun rememberHolidaySnowAvailable(preview: Boolean): Boolean {
    val context = LocalContext.current
    var available by remember { mutableStateOf(isHolidaySnowAvailable()) }
    LifecycleStartEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                available = isHolidaySnowAvailable()
            }
        }
        val changes = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, changes, ContextCompat.RECEIVER_NOT_EXPORTED)
        available = isHolidaySnowAvailable()
        onStopOrDispose { context.unregisterReceiver(receiver) }
    }
    return available || preview
}
