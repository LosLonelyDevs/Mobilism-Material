package org.mobilism.material.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import org.json.JSONObject
import java.util.Locale

/** Theme identity and semantic roles stay independent of every feature screen. */
@Immutable
data class ThemeDefinition(
    val id: String,
    val name: String,
    val isDark: Boolean,
    val colors: ColorScheme,
    val success: Color = colors.tertiary,
    val onSuccess: Color = colors.onTertiary,
    val reading: Color = colors.tertiary,
    val onReading: Color = colors.onTertiary,
    val featured: Color = colors.secondary,
    val onFeatured: Color = colors.onSecondary,
    val personalization: Color = colors.primary,
    val onPersonalization: Color = colors.onPrimary,
    val originalPoster: Color = originalPosterTone(colors),
)

private fun originalPosterTone(colors: ColorScheme): Color {
    val accent = lerp(colors.tertiary, colors.error, 0.5f)
    return (0..20).map { lerp(accent, colors.onSurface, it / 20f) }
        .firstOrNull { contrast(it, colors.surfaceContainerLow) >= 4.5f } ?: colors.onSurface
}

data class ThemePair(val name: String, val light: ThemeDefinition, val dark: ThemeDefinition)

object ThemeCatalog {
    val default = TokyoNight
    val pairs = listOf(ThemePair("Catppuccin", CatppuccinLatte, CatppuccinFrappe),
        ThemePair("Rosé Pine", RosePineDawn, RosePine), ThemePair("Solarized", SolarizedLight, SolarizedDark),
        ThemePair("Atom One", AtomOneLight, AtomOneDark), ThemePair("Tokyo", TokyoDay, TokyoNight),
        ThemePair("Dracula", Alucard, Dracula))
    val builtIn: List<ThemeDefinition> = pairs.flatMap { listOf(it.light, it.dark) } + AmoledBlack

    fun forMode(dark: Boolean, custom: List<ThemeDefinition> = emptyList()): List<ThemeDefinition> =
        (builtIn + custom).filter { it.isDark == dark }.sortedBy { it.name.lowercase(Locale.ROOT) }

    fun resolve(id: String, custom: List<ThemeDefinition> = emptyList()): ThemeDefinition =
        if (id == MaterialYou.id) MaterialYou else (builtIn + custom).firstOrNull { it.id == id } ?: default

    fun toJson(theme: ThemeDefinition): String {
        val roles = JSONObject()
        fun put(role: String, color: Color) {
            roles.put(role, "#%06X".format(Locale.ROOT, color.toArgb() and 0xFFFFFF))
        }
        with(theme.colors) {
            put("primary", primary)
            put("onPrimary", onPrimary)
            put("primaryContainer", primaryContainer)
            put("onPrimaryContainer", onPrimaryContainer)
            put("inversePrimary", inversePrimary)
            put("secondary", secondary)
            put("onSecondary", onSecondary)
            put("secondaryContainer", secondaryContainer)
            put("onSecondaryContainer", onSecondaryContainer)
            put("tertiary", tertiary)
            put("onTertiary", onTertiary)
            put("tertiaryContainer", tertiaryContainer)
            put("onTertiaryContainer", onTertiaryContainer)
            put("background", background)
            put("onBackground", onBackground)
            put("surface", surface)
            put("onSurface", onSurface)
            put("surfaceVariant", surfaceVariant)
            put("onSurfaceVariant", onSurfaceVariant)
            put("surfaceTint", surfaceTint)
            put("inverseSurface", inverseSurface)
            put("inverseOnSurface", inverseOnSurface)
            put("error", error)
            put("onError", onError)
            put("errorContainer", errorContainer)
            put("onErrorContainer", onErrorContainer)
            put("outline", outline)
            put("outlineVariant", outlineVariant)
            put("scrim", scrim)
            put("surfaceBright", surfaceBright)
            put("surfaceDim", surfaceDim)
            put("surfaceContainer", surfaceContainer)
            put("surfaceContainerHigh", surfaceContainerHigh)
            put("surfaceContainerHighest", surfaceContainerHighest)
            put("surfaceContainerLow", surfaceContainerLow)
            put("surfaceContainerLowest", surfaceContainerLowest)
            put("primaryFixed", primaryFixed)
            put("onPrimaryFixed", onPrimaryFixed)
            put("primaryFixedDim", primaryFixedDim)
            put("onPrimaryFixedVariant", onPrimaryFixedVariant)
            put("secondaryFixed", secondaryFixed)
            put("onSecondaryFixed", onSecondaryFixed)
            put("secondaryFixedDim", secondaryFixedDim)
            put("onSecondaryFixedVariant", onSecondaryFixedVariant)
            put("tertiaryFixed", tertiaryFixed)
            put("onTertiaryFixed", onTertiaryFixed)
            put("tertiaryFixedDim", tertiaryFixedDim)
            put("onTertiaryFixedVariant", onTertiaryFixedVariant)
        }
        put("success", theme.success)
        put("onSuccess", theme.onSuccess)
        put("reading", theme.reading)
        put("onReading", theme.onReading)
        put("featured", theme.featured)
        put("onFeatured", theme.onFeatured)
        put("personalization", theme.personalization)
        put("onPersonalization", theme.onPersonalization)
        put("originalPoster", theme.originalPoster)
        return JSONObject().put("schemaVersion", 1).put("id", theme.id)
            .put("name", theme.name).put("dark", theme.isDark).put("colors", roles).toString(2)
    }

    /** Versioned import contract; storage and document picking belong to the app. */
    fun parse(json: String): ThemeDefinition {
        require(json.length <= 64 * 1024) { "Theme exceeds 64 KiB." }
        val root = JSONObject(json)
        require(root.get("schemaVersion") == 1) { "Unsupported theme schema." }
        val id = root.get("id") as String
        require(id.matches(Regex("[a-z0-9][a-z0-9-]{1,63}"))) { "Invalid theme ID." }
        require(id != MaterialYou.id && builtIn.none { it.id == id }) { "Built-in themes cannot be replaced." }
        val name = (root.get("name") as String).trim()
        require(name.length in 1..60 && name.none(Char::isISOControl)) { "Theme name must have 1 to 60 characters." }
        val dark = root.get("dark") as Boolean
        val roles = root.getJSONObject("colors")
        fun color(role: String): Color {
            val value = roles.getString(role)
            require(value.matches(Regex("#[0-9a-fA-F]{6}"))) { "Invalid color: $role" }
            return Color(0xFF000000L or value.substring(1).toLong(16))
        }
        val base = if (dark) darkColorScheme() else lightColorScheme()
        val colors = base.copy(
            primary = color("primary"), onPrimary = color("onPrimary"),
            primaryContainer = color("primaryContainer"),
            onPrimaryContainer = color("onPrimaryContainer"),
            inversePrimary = color("inversePrimary"),
            secondary = color("secondary"), onSecondary = color("onSecondary"),
            secondaryContainer = color("secondaryContainer"),
            onSecondaryContainer = color("onSecondaryContainer"),
            tertiary = color("tertiary"), onTertiary = color("onTertiary"),
            tertiaryContainer = color("tertiaryContainer"),
            onTertiaryContainer = color("onTertiaryContainer"),
            background = color("background"), onBackground = color("onBackground"),
            surface = color("surface"), onSurface = color("onSurface"),
            surfaceVariant = color("surfaceVariant"),
            onSurfaceVariant = color("onSurfaceVariant"),
            surfaceTint = color("surfaceTint"),
            inverseSurface = color("inverseSurface"),
            inverseOnSurface = color("inverseOnSurface"),
            error = color("error"), onError = color("onError"),
            errorContainer = color("errorContainer"),
            onErrorContainer = color("onErrorContainer"),
            outline = color("outline"), outlineVariant = color("outlineVariant"),
            scrim = color("scrim"), surfaceBright = color("surfaceBright"),
            surfaceDim = color("surfaceDim"),
            surfaceContainer = color("surfaceContainer"),
            surfaceContainerHigh = color("surfaceContainerHigh"),
            surfaceContainerHighest = color("surfaceContainerHighest"),
            surfaceContainerLow = color("surfaceContainerLow"),
            surfaceContainerLowest = color("surfaceContainerLowest"),
            primaryFixed = color("primaryFixed"), onPrimaryFixed = color("onPrimaryFixed"),
            primaryFixedDim = color("primaryFixedDim"),
            onPrimaryFixedVariant = color("onPrimaryFixedVariant"),
            secondaryFixed = color("secondaryFixed"), onSecondaryFixed = color("onSecondaryFixed"),
            secondaryFixedDim = color("secondaryFixedDim"),
            onSecondaryFixedVariant = color("onSecondaryFixedVariant"),
            tertiaryFixed = color("tertiaryFixed"), onTertiaryFixed = color("onTertiaryFixed"),
            tertiaryFixedDim = color("tertiaryFixedDim"),
            onTertiaryFixedVariant = color("onTertiaryFixedVariant"),
        )
        return ThemeDefinition(id, name, dark, colors,
            originalPoster = if (roles.has("originalPoster")) color("originalPoster") else originalPosterTone(colors),
            success = if (roles.has("success")) color("success") else colors.tertiary,
            onSuccess = if (roles.has("onSuccess")) color("onSuccess") else colors.onTertiary,
            reading = if (roles.has("reading")) color("reading") else colors.tertiary,
            onReading = if (roles.has("onReading")) color("onReading") else colors.onTertiary,
            featured = if (roles.has("featured")) color("featured") else colors.secondary,
            onFeatured = if (roles.has("onFeatured")) color("onFeatured") else colors.onSecondary,
            personalization = if (roles.has("personalization")) color("personalization") else colors.primary,
            onPersonalization = if (roles.has("onPersonalization")) color("onPersonalization") else colors.onPrimary,
        )
    }
}
