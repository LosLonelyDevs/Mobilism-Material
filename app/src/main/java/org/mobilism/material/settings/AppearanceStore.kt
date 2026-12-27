package org.mobilism.material.settings

import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import android.provider.OpenableColumns
import android.util.AtomicFile
import java.io.File
import java.text.Normalizer
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.mobilism.material.designsystem.MaterialYou
import org.mobilism.material.designsystem.VsCodeTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.mobilism.material.R
import org.mobilism.material.ui.BrowseTab
import org.mobilism.material.designsystem.AppFont
import org.mobilism.material.designsystem.ThemeCatalog
import org.mobilism.material.designsystem.ThemeDefinition

data class SnowSettings(val opacity: Int = 75, val volume: Int = DEFAULT_VOLUME, val lights: Boolean = true) {
    // Keep the stored density and flake count stable across changes to the displayed scale.
    val volumePercent: Int get() = (volume * 100 + DEFAULT_VOLUME / 2) / DEFAULT_VOLUME

    companion object {
        private const val DEFAULT_VOLUME = 150
        val opacityRange = 10..100 step 5
        val volumeRange = 25..300 step 25
    }
}

internal val textSizeRange = 80..150 step 10

enum class HapticLevel { Off, Light, Standard, Strong }

data class AppearanceState(
    val themeId: String = ThemeCatalog.default.id,
    val font: AppFont = AppFont.Geist,
    val reduceMotion: Boolean = false,
    val customThemes: List<ThemeDefinition> = emptyList(),
    val themeLogos: Map<String, File> = emptyMap(),
    val customFontFile: File? = null,
    val customFontName: String? = null,
    val compactFeed: Boolean = false,
    val releaseTextCleanup: Boolean = true,
    val releaseOverviewFirst: Boolean = false,
    val holidaySnow: Boolean = true,
    val snow: SnowSettings = SnowSettings(),
    val browseTabs: List<BrowseTab> = BrowseTab.entries,
    val tabOrder: List<BrowseTab> = BrowseTab.entries,
    val textSizePercent: Int = 100,
    val hapticLevel: HapticLevel = HapticLevel.Standard,
) {
    val themes: List<ThemeDefinition> get() = ThemeCatalog.builtIn + customThemes
    fun visibleBrowseTabs(): List<BrowseTab> =
        tabOrder.filter { it in browseTabs }
            .ifEmpty { listOf(BrowseTab.Home) }
    val theme: ThemeDefinition get() = ThemeCatalog.resolve(themeId, customThemes)
}

internal class ThemeFileError(val messageRes: Int) : IllegalArgumentException()

private val themeSpaces = Regex("[\\s\\p{Z}]+")
private fun nameKey(name: String) = Normalizer.normalize(name, Normalizer.Form.NFKC)
    .trim().replace(themeSpaces, " ").lowercase()

private val reservedNames = (ThemeCatalog.builtIn + MaterialYou).map { nameKey(it.name) }.toSet()

internal fun themeNameTaken(name: String, custom: List<ThemeDefinition>): Boolean {
    val key = nameKey(name)
    return key in reservedNames || custom.any { nameKey(it.name) == key }
}

class AppearanceStore(private val context: Context) {
    private val preferences = context.getSharedPreferences("material-appearance", Context.MODE_PRIVATE)
    private val directory = File(context.filesDir, "themes")
    private val fontDirectory = File(context.filesDir, "fonts")
    private val mutableState = MutableStateFlow(savedSelection().copy(releaseTextCleanup = restoreReleaseTextCleanup()))
    val state = mutableState.asStateFlow()

    internal fun savedSelection() = AppearanceState(
        themeId = preferences.getString("theme", ThemeCatalog.default.id) ?: ThemeCatalog.default.id,
        font = AppFont.entries.firstOrNull { it.name == preferences.getString("font", null) } ?: AppFont.Geist,
        reduceMotion = preferences.getBoolean("reduce-motion", false),
        compactFeed = preferences.getBoolean("compact-feed", false),
        textSizePercent = preferences.getInt("text-size-percent", 100).takeIf { it in textSizeRange } ?: 100,
        hapticLevel = HapticLevel.entries.firstOrNull { it.name == preferences.getString("haptic-level", null) }
            ?: HapticLevel.Standard,
        releaseOverviewFirst = preferences.getBoolean("release-overview-first", false),
        browseTabs = BrowseTab.entries.filter { it.name in preferences.getStringSet("browse-tabs", null).orEmpty() }
            .ifEmpty { BrowseTab.entries },
        tabOrder = (preferences.getString("tab-order", null).orEmpty().split(',').mapNotNull { name ->
            BrowseTab.entries.find { it.name == name }
        } + BrowseTab.entries).distinct(),
        holidaySnow = preferences.getBoolean(HOLIDAY_SNOW, true),
        snow = SnowSettings(
            preferences.getInt(SNOW_OPACITY, SnowSettings().opacity).coerceIn(10, 100),
            preferences.getInt(SNOW_VOLUME, SnowSettings().volume).coerceIn(25, 300),
            preferences.getBoolean(HOLIDAY_LIGHTS, SnowSettings().lights),
        ),
    )

    private val themeLock = Mutex()

    private fun savedThemes(): List<ThemeDefinition> {
        val themes = mutableListOf<ThemeDefinition>()
        val names = reservedNames.toMutableSet()
        directory.listFiles().orEmpty().filter { it.extension == "json" && it.length() <= 64 * 1024 }
            .sortedBy { it.name }.forEach { file ->
                val theme = runCatching { ThemeCatalog.parse(file.readText()) }.getOrNull() ?: return@forEach
                if (names.add(nameKey(theme.name))) themes.add(theme)
            }
        return themes
    }

    private fun savedLogos(themes: List<ThemeDefinition>) = themes.associate { theme ->
        theme.id to File(directory, "${theme.id}.png")
    }.filterValues { it.isFile }

    suspend fun load() = withContext(Dispatchers.IO) {
        themeLock.withLock { loadAppearance() }
    }

    private fun loadAppearance() {
        val themes = savedThemes()
        val customFont = preferences.getString("font-file", null)
            ?.takeIf { it.matches(Regex("font-[a-zA-Z0-9-]+\\.font")) }
            ?.let { File(fontDirectory, it) }
            ?.takeIf { it.isFile && it.length() in 1..MAX_FONT_BYTES && validFont(it) }
        val selected = savedSelection()
        mutableState.update { selected.copy(
            textSizePercent = it.textSizePercent,
            hapticLevel = it.hapticLevel,
            releaseTextCleanup = it.releaseTextCleanup,
            releaseOverviewFirst = it.releaseOverviewFirst,
            holidaySnow = it.holidaySnow,
            snow = it.snow,
            font = if (selected.font == AppFont.Custom && customFont == null) AppFont.Geist else selected.font,
            customThemes = themes,
            themeLogos = savedLogos(themes),
            customFontFile = customFont,
            customFontName = preferences.getString("font-name", null).takeIf { customFont != null },
        ) }
    }

    private fun restoreReleaseTextCleanup(): Boolean {
        if (preferences.contains(RELEASE_TEXT_CLEANUP)) return preferences.getBoolean(RELEASE_TEXT_CLEANUP, true)
        val developer = context.getSharedPreferences("material-developer", Context.MODE_PRIVATE)
        if (!developer.contains(RELEASE_TEXT_CLEANUP)) return true
        val saved = developer.getBoolean(RELEASE_TEXT_CLEANUP, true)
        preferences.edit().putBoolean(RELEASE_TEXT_CLEANUP, saved).apply()
        return saved
    }

    fun setReleaseOverviewFirst(enabled: Boolean) {
        preferences.edit().putBoolean("release-overview-first", enabled).apply()
        mutableState.update { it.copy(releaseOverviewFirst = enabled) }
    }

    fun setReleaseTextCleanup(enabled: Boolean) {
        preferences.edit().putBoolean(RELEASE_TEXT_CLEANUP, enabled).apply()
        mutableState.update { it.copy(releaseTextCleanup = enabled) }
    }

    fun setHolidaySnow(enabled: Boolean) {
        preferences.edit().putBoolean(HOLIDAY_SNOW, enabled).apply()
        mutableState.update { it.copy(holidaySnow = enabled) }
    }

    fun setSnowOpacity(value: Int) {
        if (value !in SnowSettings.opacityRange || value == mutableState.value.snow.opacity) return
        preferences.edit().putInt(SNOW_OPACITY, value).apply()
        mutableState.update { it.copy(snow = it.snow.copy(opacity = value)) }
    }

    fun setSnowVolume(value: Int) {
        if (value !in SnowSettings.volumeRange || value == mutableState.value.snow.volume) return
        preferences.edit().putInt(SNOW_VOLUME, value).apply()
        mutableState.update { it.copy(snow = it.snow.copy(volume = value)) }
    }

    fun setHolidayLights(enabled: Boolean) {
        preferences.edit().putBoolean(HOLIDAY_LIGHTS, enabled).apply()
        mutableState.update { it.copy(snow = it.snow.copy(lights = enabled)) }
    }

    fun selectTheme(theme: ThemeDefinition) {
        preferences.edit().putString("theme", theme.id).apply()
        mutableState.update { it.copy(themeId = theme.id) }
    }

    fun setTextSizePercent(value: Int) {
        if (value !in textSizeRange || value == mutableState.value.textSizePercent) return
        preferences.edit().putInt("text-size-percent", value).apply()
        mutableState.update { it.copy(textSizePercent = value) }
    }

    fun setHapticLevel(level: HapticLevel) {
        if (level == mutableState.value.hapticLevel) return
        preferences.edit().putString("haptic-level", level.name).apply()
        mutableState.update { it.copy(hapticLevel = level) }
    }

    fun selectFont(font: AppFont) {
        if (font == AppFont.Custom && mutableState.value.customFontFile == null) return
        preferences.edit().putString("font", font.name).apply()
        mutableState.update { it.copy(font = font) }
    }

    fun reorderTabs(order: List<BrowseTab>) {
        val current = mutableState.value.tabOrder
        if (order.distinct().size != order.size || !current.containsAll(order)) return
        val moved = order.iterator()
        val updated = current.map { if (it in order) moved.next() else it }
        if (updated == current) return
        preferences.edit().putString("tab-order", updated.joinToString(",") { it.name }).apply()
        mutableState.update { it.copy(tabOrder = updated) }
    }

    fun browseTab(tab: BrowseTab, visible: Boolean) {
        val current = mutableState.value.visibleBrowseTabs()
        val tabs = BrowseTab.entries.filter { if (it == tab) visible else it in current }
        if (tabs.isEmpty()) return
        preferences.edit().putStringSet("browse-tabs", tabs.map { it.name }.toSet()).apply()
        mutableState.update { it.copy(browseTabs = tabs) }
    }

    fun compactFeed(enabled: Boolean) {
        preferences.edit().putBoolean("compact-feed", enabled).apply()
        mutableState.update { it.copy(compactFeed = enabled) }
    }

    suspend fun importFont(uri: Uri) = withContext(Dispatchers.IO) {
        check(fontDirectory.isDirectory || fontDirectory.mkdirs()) { context.getString(R.string.appearance_font_save_error) }
        val file = File.createTempFile("font-", ".font", fontDirectory)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error(context.getString(R.string.appearance_font_open_error))
            input.use { stream ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read == -1) break
                        total += read
                        require(total <= MAX_FONT_BYTES) { context.getString(R.string.appearance_font_size_error) }
                        output.write(buffer, 0, read)
                    }
                }
            }
            require(validFont(file)) { context.getString(R.string.appearance_font_format_error) }
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()?.substringBeforeLast('.')?.filterNot { it.isISOControl() }?.trim()?.take(80)
                ?.takeIf { it.isNotEmpty() }
            check(preferences.edit().putString("font-file", file.name).putString("font-name", name)
                .putString("font", AppFont.Custom.name).commit()) { context.getString(R.string.appearance_font_save_error) }
            mutableState.update { it.copy(font = AppFont.Custom, customFontFile = file, customFontName = name) }
            // A new filename keeps Compose's font cache from reusing the previous upload.
            fontDirectory.listFiles().orEmpty().filter { it != file }.forEach { it.delete() }
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
    }

    private fun validFont(file: File): Boolean = runCatching {
        val bytes = ByteArray(4)
        if (file.inputStream().use { it.read(bytes) } != 4) return@runCatching false
        val header = bytes.toList()
        val signatures = listOf(byteArrayOf(0, 1, 0, 0), "OTTO".toByteArray(), "ttcf".toByteArray(), "true".toByteArray())
        signatures.any { it.toList() == header } && Typeface.Builder(file).build() != null
    }.getOrDefault(false)

    private companion object {
        const val MAX_FONT_BYTES = 10L * 1024 * 1024
        const val RELEASE_TEXT_CLEANUP = "release-text-cleanup"
        const val HOLIDAY_SNOW = "holiday-snow-2026"
        const val SNOW_OPACITY = "snow-opacity"
        const val SNOW_VOLUME = "snow-volume"
        const val HOLIDAY_LIGHTS = "holiday-lights"
    }

    fun reduceMotion(reduced: Boolean) {
        preferences.edit().putBoolean("reduce-motion", reduced).apply()
        mutableState.update { it.copy(reduceMotion = reduced) }
    }

    internal suspend fun exportTemplate(uri: Uri) = withContext(Dispatchers.IO) {
        val output = checkNotNull(context.contentResolver.openOutputStream(uri, "wt"))
        output.bufferedWriter().use { it.write(VsCodeTheme.template()) }
    }

    internal suspend fun readThemes(uri: Uri) = withContext(Dispatchers.IO) {
        val data = context.contentResolver.openInputStream(uri)?.use { ThemeImport.bytes(it, ThemeImport.maxPackage) }
            ?: throw ThemeFileError(R.string.appearance_theme_open_error)
        importPackage(data)
    }

    internal suspend fun downloadThemes(url: String) = withContext(Dispatchers.IO) {
        importPackage(ThemeRegistry.download(url))
    }

    private fun importPackage(data: ByteArray): ImportedThemes {
        val pack = ThemeImport.parse(data, context.getString(R.string.theme_untitled))
        val logo = pack.logo?.let { runCatching { thumbnail(it) }.getOrNull() }
        return ImportedThemes(pack.themes, logo)
    }

    private fun thumbnail(bytes: ByteArray): ByteArray? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..4096 || options.outHeight !in 1..4096) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) > 128 * options.inSampleSize) {
            options.inSampleSize *= 2
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        return try {
            val output = ByteArrayOutputStream()
            if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) output.toByteArray() else null
        } finally { bitmap.recycle() }
    }

    internal suspend fun addTheme(draft: ThemeDefinition, name: String, logo: ByteArray? = null) = withContext(Dispatchers.IO) {
        themeLock.withLock { saveTheme(draft, name.trim(), logo) }
    }

    private fun saveTheme(draft: ThemeDefinition, name: String, logo: ByteArray?) {
        val existing = savedThemes()
        if (themeNameTaken(name, existing)) throw ThemeFileError(R.string.theme_duplicate)
        // Reusing a template must never overwrite another palette.
        val id = if (File(directory, "${draft.id}.json").exists()) UUID.randomUUID().toString() else draft.id
        val json = ThemeCatalog.toJson(draft.copy(id = id, name = name))
        val theme = ThemeCatalog.parse(json)
        if (!directory.isDirectory && !directory.mkdirs()) throw ThemeFileError(R.string.appearance_theme_folder_error)
        val file = AtomicFile(File(directory, "${theme.id}.json"))
        val output = file.startWrite()
        try {
            output.write(json.toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
        if (logo != null) {
            val image = File(directory, "$id.png")
            runCatching { image.writeBytes(logo) }.onFailure { image.delete() }
        }
        val themes = existing + theme
        val logos = savedLogos(themes)
        mutableState.update { it.copy(customThemes = themes, themeLogos = logos) }
        selectTheme(theme)
    }
}
