package org.mobilism.material.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

object VsCodeTheme {
    fun template(): String {
        val colors = JSONObject()
        fun put(key: String, color: Color) {
            colors.put(key, "#%06X".format(Locale.ROOT, color.toArgb() and 0xffffff))
        }
        with(TokyoNight.colors) {
            put("editor.background", background)
            put("editor.foreground", onBackground)
            put("sideBar.background", surface)
            put("editorWidget.background", surfaceVariant)
            put("descriptionForeground", onSurfaceVariant)
            put("panel.border", outline)
            put("button.background", primary)
            put("button.foreground", onPrimary)
            put("textLink.foreground", secondary)
            put("terminal.ansiYellow", tertiary)
            put("terminal.ansiGreen", TokyoNight.success)
            put("errorForeground", error)
            put("editorWarning.foreground", TokyoNight.originalPoster)
        }
        return JSONObject().put("\$schema", "vscode://schemas/color-theme")
            .put("name", TokyoNight.name).put("type", "dark")
            .put("colors", colors).put("tokenColors", JSONArray()).toString(2)
    }

    // VS Code writes alpha last, including in the four-digit shorthand.
    private fun parseColor(hex: String): Color {
        require(hex.startsWith('#') && hex.length in listOf(4, 5, 7, 9))
        val digits = hex.drop(1)
        require(digits.all { it.digitToIntOrNull(16) != null })
        val full = if (digits.length <= 4) digits.map { "$it$it" }.joinToString("") else digits
        return Color(((full.drop(6).ifEmpty { "ff" }) + full.take(6)).toLong(16))
    }

    fun fromColors(name: String, type: String, colors: JSONObject): ThemeDefinition {
        val label = name.trim().filterNot(Char::isISOControl).take(60)
        require(label.isNotBlank())
        fun read(vararg keys: String) = keys.firstNotNullOfOrNull { key ->
            (colors.opt(key) as? String)?.let(::parseColor)
        }
        val bg = read("editor.background", "window.background", "sideBar.background")
        val fg = read("editor.foreground", "foreground")
        val button = read("button.background", "activityBarBadge.background", "progressBar.background", "focusBorder", "terminal.ansiBlue")
        val link = read("textLink.foreground", "terminal.ansiCyan")
        require(bg != null || fg != null || button != null || link != null)
        val dark = when (type) {
            "light", "vs", "hc-light" -> false
            "dark", "vs-dark", "hc-black" -> true
            else -> bg?.let { it.luminance() < 0.18f } ?: true
        }
        val base = (if (dark) TokyoNight else TokyoDay).colors
        val background = bg?.compositeOver(base.background) ?: base.background
        val text = listOfNotNull(fg?.compositeOver(background), base.onBackground, Color.White, Color.Black)
            .first { contrast(it, background) >= 4.5f }
        fun readable(color: Color?, fallback: Color, against: Color = background): Color =
            color?.compositeOver(against)?.takeIf { contrast(it, text) >= 4.5f } ?: fallback
        // Sparse themes still need distinct card and raised surface colors.
        val card = text.copy(alpha = 0.05f).compositeOver(background)
        val surface = readable(read("sideBar.background", "panel.background"), readable(card, background))
        val raised = text.copy(alpha = 0.04f).compositeOver(surface)
        val alt = readable(read("editorWidget.background", "list.hoverBackground"), readable(raised, surface), surface)
        fun ink(color: Color, preferred: Color = background): Color =
            if (contrast(preferred, color) >= 4.5f) preferred else listOf(Color.White, Color.Black).maxBy { contrast(it, color) }
        val error = read("errorForeground", "editorError.foreground", "terminal.ansiRed")?.compositeOver(surface)
            ?: base.error
        val errorTone = if (contrast(error, surface) >= 3f) error else text
        val warning = read("terminal.ansiYellow", "editorWarning.foreground")?.compositeOver(surface) ?: base.tertiary
        return paletteTheme(
            id = UUID.randomUUID().toString(), name = label, dark = dark,
            background = background, surface = surface, surfaceAlt = alt, text = text,
            subtext = read("descriptionForeground", "sideBar.foreground")?.compositeOver(alt)
                ?.takeIf { contrast(it, alt) >= 4.5f } ?: text,
            outline = read("panel.border", "contrastBorder")?.compositeOver(surface) ?: lerp(surface, text, 0.5f),
            primary = (button ?: link)?.compositeOver(surface) ?: base.primary,
            onPrimary = read("button.foreground")?.compositeOver(surface) ?: background,
            info = link?.compositeOver(surface) ?: base.secondary, onInfo = background,
            warning = warning, onWarning = background,
            success = read("terminal.ansiGreen", "testing.iconPassed")?.compositeOver(surface) ?: base.tertiary,
            onSuccess = background, error = errorTone, onError = ink(errorTone),
            originalPoster = read("editorWarning.foreground")?.compositeOver(surface) ?: warning,
        )
    }
}
