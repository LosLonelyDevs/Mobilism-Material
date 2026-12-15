package org.mobilism.material.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.mobilism.material.data.ReleaseCategory
import org.mobilism.material.designsystem.ThemeDefinition

internal data class CategoryColors(val top: Color, val base: Color, val badge: Color, val icon: Color)

private fun Color.contrastAgainst(other: Color): Float {
    val a = luminance()
    val b = other.luminance()
    return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
}

internal fun categoryPalette(theme: ThemeDefinition): List<CategoryColors> = with(theme.colors) {
    val accents = listOf(primary, theme.originalPoster, tertiary, error, secondary,
        lerp(tertiary, theme.originalPoster, 0.5f), lerp(primary, error, 0.46f),
        lerp(secondary, theme.success, 0.52f))
    val baseTint = if (theme.isDark) 0.24f else 0.12f
    accents.map { accent ->
        val top = lerp(surface, accent, if (theme.isDark) 0.46f else 0.32f)
        val base = (0..10).asSequence().map { lerp(surface, accent, baseTint * (1f - it / 10f)) }
            .firstOrNull { it.contrastAgainst(onSurface) >= 4.5f } ?: surface
        val badge = lerp(surface, accent, if (theme.isDark) 0.18f else 0.10f)
        val icon = (0..10).asSequence().map { lerp(accent, onSurface, it / 10f) }
            .firstOrNull { it.contrastAgainst(badge) >= 3.5f } ?: onSurface
        CategoryColors(top, base, badge, icon)
    }
}

// Deal the full icon catalog across the palette so bucket sizes differ by at most one.
private val iconRanks = categoryIcons.map { it.key }.distinct()
    .sortedWith(compareBy<String> { it.hashCode().toUInt() }.thenBy { it })
    .withIndex().associate { it.value to it.index }

internal fun categoryColors(choices: List<CategoryChoice>, categories: List<ReleaseCategory>,
    palette: List<CategoryColors>) = buildMap {
    val originalGroups = categories.associate { it.id to it.group }
    for (choice in choices) {
        val forum = choice.forum
        val icon = categoryIcon(forum?.id, choice.custom?.icon)
        put(choice.key, palette[iconRanks.getValue(icon.key) % palette.size])
        forum?.group?.let { group ->
            val key = originalGroups[forum.id] ?: group
            val hash = key.lowercase().filter(Char::isLetter).hashCode()
            put("group-$group", palette[Math.floorMod(hash, palette.size)])
        }
    }
}
