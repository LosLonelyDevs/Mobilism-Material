package org.mobilism.material.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import org.mobilism.material.designsystem.LocalAppTheme
import org.mobilism.material.R
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

internal fun compactViews(views: Long, locale: Locale, units: Array<String>): String {
    if (views < 1000) return views.toString()
    var unit = 0
    var value = BigDecimal.valueOf(views, 3)
    while (unit < units.lastIndex && value.setScale(1, RoundingMode.HALF_UP) >= BigDecimal.valueOf(1000)) {
        value = value.movePointLeft(3)
        unit++
    }
    val format = DecimalFormat("0.#", DecimalFormatSymbols.getInstance(locale)).apply {
        roundingMode = RoundingMode.HALF_UP
    }
    return format.format(value) + units[unit]
}

@Composable
internal fun ReleaseViewCount(views: Long, modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.labelSmall, color: Color = LocalAppTheme.current.featured,
    numberOnly: Boolean = false) {
    // Missing API counts and forum-only releases both use zero. Do not present it as a measured count.
    if (views <= 0) return
    val locale = LocalConfiguration.current.locales[0]
    val units = stringArrayResource(R.array.view_count_units)
    val short = remember(views, locale) { compactViews(views, locale, units) }
    val count = views.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    val label = pluralStringResource(R.plurals.discussion_views, count, views)
    val text = if (numberOnly) short else pluralStringResource(R.plurals.release_view_count, count, short)
    MetadataCount(Icons.Outlined.Visibility, text, label, color, modifier, textStyle)
}

@Composable
internal fun MetadataCount(icon: ImageVector, text: String, label: String, color: Color, modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.labelSmall) {
    Row(modifier.clearAndSetSemantics { contentDescription = label }, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(14.dp), tint = color)
        Text(text, style = textStyle, color = color)
    }
}
