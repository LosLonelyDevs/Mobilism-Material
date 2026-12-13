package org.mobilism.material.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import java.text.DateFormat
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date
import kotlinx.coroutines.delay

internal data class CommentAge(val count: Int, val unit: ChronoUnit, val nextChange: Instant)

internal fun commentAge(posted: Instant, now: Instant, zone: ZoneId): CommentAge {
    val today = now.atZone(zone).toLocalDate()
    val midnight = today.plusDays(1).atStartOfDay(zone).toInstant()
    val days = ChronoUnit.DAYS.between(posted.atZone(zone).toLocalDate(), today)
    val minutes = Duration.between(posted, now).toMinutes().coerceAtLeast(0)
    if (minutes < 60) return CommentAge(minutes.toInt(), ChronoUnit.MINUTES,
        posted.plus(minutes + 1, ChronoUnit.MINUTES))
    if (days > 0) return CommentAge(days.toInt(), ChronoUnit.DAYS, midnight)
    val hours = minutes / 60
    val nextHour = posted.plus(hours + 1, ChronoUnit.HOURS)
    return CommentAge(hours.toInt(), ChronoUnit.HOURS, minOf(nextHour, midnight))
}

@Composable
internal fun CommentTimestamp(epochSeconds: Long) {
    val posted = remember(epochSeconds) { Instant.ofEpochSecond(epochSeconds) }
    val zone = ZoneId.systemDefault()
    val age by produceState(commentAge(posted, Instant.now(), zone), posted, zone) {
        while (true) {
            val now = Instant.now()
            value = commentAge(posted, now, zone)
            delay(Duration.between(now, value.nextChange).toMillis().coerceAtLeast(1))
        }
    }
    val locale = LocalConfiguration.current.locales[0]
    val fullDate = remember(posted, zone, locale) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date.from(posted))
    }
    val label = when {
        age.count == 0 -> stringResource(R.string.comment_just_now)
        age.unit == ChronoUnit.MINUTES -> pluralStringResource(R.plurals.comment_age_minutes, age.count, age.count)
        age.unit == ChronoUnit.HOURS -> pluralStringResource(R.plurals.comment_age_hours, age.count, age.count)
        else -> pluralStringResource(R.plurals.comment_age_days, age.count, age.count)
    }
    Text(stringResource(R.string.comment_age_label, label), Modifier.clearAndSetSemantics { contentDescription = fullDate }, maxLines = 1, softWrap = false,
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
