package org.mobilism.material.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import org.mobilism.material.data.Alphabetical
import org.mobilism.material.data.ContentSection
import org.mobilism.material.data.CustomCategoryState
import org.mobilism.material.data.FeedFilters
import org.mobilism.material.data.Release

internal val LocalForumCategoryNames = compositionLocalOf { emptyMap<Long, String>() }
internal val LocalReleaseAssignments = compositionLocalOf<CustomCategoryState?> { null }
internal val LocalOpenReleaseCategory = compositionLocalOf<((ContentSection, FeedFilters) -> Unit)?> { null }

internal data class NamedCategory(val name: String, val filters: FeedFilters, val customIcon: String? = null)
private val chipVerticalPadding = 6.dp

@Composable
internal fun categoryChipInset(): Dp {
    // Keep the full touch target without querying a nested alignment line during lazy prefetch.
    val lineHeight = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }
    val target = androidx.compose.material3.LocalMinimumInteractiveComponentSize.current
    return ((target - lineHeight) / 2 - chipVerticalPadding).coerceAtLeast(0.dp)
}

@Composable
internal fun rememberReleaseCategories(release: Release): List<NamedCategory> {
    val forum = LocalForumCategoryNames.current[release.categoryId]
    val assignments = LocalReleaseAssignments.current
    return remember(release, forum, assignments) {
        val names = mutableMapOf<String, NamedCategory>()
        if (forum != null && release.categoryId != null) {
            names[forum.lowercase(Locale.ROOT)] = NamedCategory(forum, FeedFilters(categoryIds = setOfNotNull(release.categoryId)))
        }
        if (assignments != null) {
            val ids = assignments.memberships(release)
            for (category in assignments.categories) {
                if (category.id !in ids || category.section != release.section) continue
                val key = category.name.lowercase(Locale.ROOT)
                val matching = names[key] ?: NamedCategory(category.name, FeedFilters(), category.icon)
                names[key] = matching.copy(filters = matching.filters.copy(customCategoryIds = setOf(category.id)))
            }
        }
        Alphabetical.sorted(names.values) { it.name }
    }
}

@Composable
internal fun ReleaseMetadataFooter(release: Release, expanded: Boolean = false, spacing: Dp = 8.dp,
    singleRow: Boolean = false, showEmptyRow: Boolean = true, listCard: Boolean = false,
    categoryIconsOnly: Boolean = false, inlineIcons: Boolean = false, categoriesOnly: Boolean = false,
    categories: List<NamedCategory> = rememberReleaseCategories(release),
    metadata: @Composable () -> Unit) {
    if (!showEmptyRow && categories.isEmpty() && !(inlineIcons && release.publishedAt > 0)) return
    val open = LocalOpenReleaseCategory.current
    if (inlineIcons) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            val dateStyle = MaterialTheme.typography.labelSmall
            ReleasePostDate(release.publishedAt, modifier = Modifier.weight(1f, fill = false), textStyle = dateStyle.copy(fontSize = (dateStyle.fontSize.value - 1).sp), stacked = true)
            metadata()
            if (categories.isNotEmpty()) Row(Modifier.widthIn(max = 18.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (category in categories) {
                    val icon = categoryIcon(category.filters.categoryIds.firstOrNull(), category.customIcon)
                    Icon(painterResource(icon.drawable), category.name, Modifier.size(18.dp).clickable(
                        enabled = open != null && release.section != null, role = Role.Button,
                    ) { release.section?.let { open?.invoke(it, category.filters) } },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        return
    }
    val chips: @Composable () -> Unit = {
        for (category in categories) {
            val scheme = MaterialTheme.colorScheme
            val (container, foreground) = when (Math.floorMod(category.name.lowercase(Locale.ROOT).hashCode(), 5)) {
                0 -> scheme.primaryContainer to scheme.onPrimaryContainer
                1 -> scheme.secondaryContainer to scheme.onSecondaryContainer
                2 -> scheme.tertiaryContainer to scheme.onTertiaryContainer
                3 -> scheme.primaryFixedDim to scheme.onPrimaryFixed
                else -> scheme.tertiaryFixedDim to scheme.onTertiaryFixed
            }
            Surface(
                onClick = { release.section?.let { open?.invoke(it, category.filters) } },
                enabled = open != null && release.section != null,
                modifier = Modifier.semantics { role = Role.Button },
                shape = MaterialTheme.shapes.large,
                color = container, contentColor = foreground,
            ) {
                if (categoryIconsOnly) {
                    val icon = categoryIcon(category.filters.categoryIds.firstOrNull(), category.customIcon)
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        Icon(painterResource(icon.drawable), category.name, Modifier.size(22.dp))
                    }
                } else Box(Modifier.padding(horizontal = 14.dp, vertical = chipVerticalPadding),
                    contentAlignment = Alignment.Center) {
                    val style = MaterialTheme.typography.labelSmall
                    Text(category.name, style = style, fontSize = (style.fontSize.value - 1).sp,
                        maxLines = if (singleRow) 1 else if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    if (categoriesOnly) {
        if (categories.isNotEmpty()) Row(Modifier.fillMaxWidth().scrollCategoryChips(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) { chips() }
    } else if (singleRow) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val categoryWidth = maxWidth * when {
                categories.size == 1 -> 0.38f
                listCard -> 0.42f
                else -> 0.34f
            }
            SingleLineMetadataRow(spacing, listCard, metadata) {
                val width = if (categoryIconsOnly) 48.dp else categoryWidth
                if (categories.isNotEmpty()) Row(Modifier.widthIn(max = width).scrollCategoryChips(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) { chips() }
            }
        }
    } else {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            metadata()
            if (categories.isNotEmpty()) FlowRow(Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) { chips() }
        }
    }
}

@Composable
internal fun Modifier.scrollCategoryChips(): Modifier {
    val scroll = rememberScrollState()
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val rtl = layoutDirection == LayoutDirection.Rtl
        val fade = minOf(12.dp.toPx(), size.width / 3)
        if (fade > 0 && (if (rtl) scroll.canScrollForward else scroll.canScrollBackward)) {
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), endX = fade), blendMode = BlendMode.DstIn)
        }
        if (fade > 0 && (if (rtl) scroll.canScrollBackward else scroll.canScrollForward)) {
            drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fade, endX = size.width),
                blendMode = BlendMode.DstIn)
        }
    }.horizontalScroll(scroll)
}

@Composable
internal fun SingleLineMetadataRow(spacing: Dp, listCard: Boolean, metadata: @Composable () -> Unit,
    trailing: @Composable () -> Unit) {
    val chipInset = with(LocalDensity.current) { chipVerticalPadding.roundToPx() }
    val metadataAlignment = if (listCard) Alignment.Vertical { size, space ->
        // Align with the painted chip edge inside its larger touch target.
        (Alignment.CenterVertically.align(size, space) + chipInset).coerceAtMost(space - size)
    } else Alignment.CenterVertically
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (listCard) 4.dp else spacing)) {
        Row(Modifier.weight(1f).align(metadataAlignment).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically) { metadata() }
        trailing()
    }
}
