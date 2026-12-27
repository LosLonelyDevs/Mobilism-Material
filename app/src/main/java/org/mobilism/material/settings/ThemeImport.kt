package org.mobilism.material.settings

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import org.json.JSONObject
import org.mobilism.material.R
import org.mobilism.material.designsystem.ThemeCatalog
import org.mobilism.material.designsystem.ThemeDefinition
import org.mobilism.material.designsystem.VsCodeTheme

internal class ImportedThemes(val themes: List<ThemeDefinition>, val logo: ByteArray? = null)

internal object ThemeImport {
    const val maxPackage = 12 * 1024 * 1024
    const val maxJson = 2 * 1024 * 1024

    fun bytes(input: InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return output.toByteArray()
            if (output.size() + count > limit) throw ThemeFileError(R.string.theme_too_large)
            output.write(buffer, 0, count)
        }
    }

    // JSONC permits comments and trailing commas. Never strip comment markers inside strings.
    private fun document(bytes: ByteArray): JSONObject {
        if (bytes.size > maxJson) throw ThemeFileError(R.string.theme_too_large)
        val source = bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
        val out = StringBuilder()
        var quoted = false
        var depth = 0
        var last = -1
        var i = 0
        while (i < source.length) {
            val c = source[i++]
            if (quoted) {
                out.append(c)
                if (c == '\\') out.append(source[i++]) else if (c == '"') quoted = false
                continue
            }
            if (c == '/' && source.getOrNull(i) == '/') {
                while (i < source.length && source[i] != '\n' && source[i] != '\r') i++
                continue
            }
            if (c == '/' && source.getOrNull(i) == '*') {
                val end = source.indexOf("*/", i + 1)
                require(end >= 0)
                i = end + 2
                out.append(' ')
                continue
            }
            when (c) {
                '"' -> quoted = true
                '{', '[' -> require(++depth <= 64)
                '}', ']' -> {
                    require(--depth >= 0)
                    if (out.getOrNull(last) == ',') out.setCharAt(last, ' ')
                }
            }
            if (!c.isWhitespace()) last = out.length
            out.append(c)
        }
        require(!quoted && depth == 0)
        return JSONObject(out.toString())
    }

    fun parse(data: ByteArray, fallback: String): ImportedThemes {
        if (data.size > maxPackage) throw ThemeFileError(R.string.theme_too_large)
        if (data.size >= 2 && data[0] == 80.toByte() && data[1] == 75.toByte()) return archive(data)
        val root = document(data)
        if (root.has("schemaVersion")) {
            if (data.size > 64 * 1024) throw ThemeFileError(R.string.appearance_theme_size_error)
            return ImportedThemes(listOf(ThemeCatalog.parse(root.toString())))
        }
        val name = (root.opt("name") as? String)?.takeIf { it.isNotBlank() } ?: fallback
        return ImportedThemes(listOf(VsCodeTheme.fromColors(name, root.optString("type"), root.optJSONObject("colors") ?: root)))
    }

    private fun resolve(parent: String, relative: String): String {
        val path = parent.substringBeforeLast('/').split('/').toMutableList()
        for (part in relative.replace('\\', '/').split('/')) when (part) {
            "", "." -> Unit
            ".." -> { require(path.size > 1); path.removeAt(path.lastIndex) }
            else -> path.add(part)
        }
        return path.joinToString("/")
    }

    private fun archive(data: ByteArray): ImportedThemes {
        val files = mutableMapOf<String, ByteArray>()
        // Consume even ignored entries against the expansion budget. Nothing is extracted to disk.
        ZipInputStream(data.inputStream()).use { zip ->
            var remaining = 24 * 1024 * 1024
            var count = 0
            val buffer = ByteArray(8192)
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++count <= 2048)
                val path = entry.name.removePrefix("./")
                val keep = path.startsWith("extension/") && (path.endsWith(".json", true) || path.endsWith(".jsonc", true))
                val output = if (keep) ByteArrayOutputStream() else null
                while (true) {
                    val size = zip.read(buffer)
                    if (size < 0) break
                    remaining -= size
                    if (remaining < 0 || (output != null && output.size() + size > maxJson))
                        throw ThemeFileError(R.string.theme_too_large)
                    output?.write(buffer, 0, size)
                }
                if (output != null) require(files.put(path, output.toByteArray()) == null)
            }
        }
        val manifest = "extension/package.json"
        val labels = files["extension/package.nls.json"]?.let { runCatching { document(it) }.getOrNull() }
        val extension = document(files.getValue(manifest))
        val themes = extension.optJSONObject("contributes")?.optJSONArray("themes")
            ?: throw ThemeFileError(R.string.theme_no_palettes)
        require(themes.length() in 1..64)
        val palettes = mutableMapOf<String, JSONObject>()
        fun palette(path: String, depth: Int): JSONObject {
            require(depth < 10)
            palettes[path]?.let { return it }
            val root = document(files.getValue(path))
            val colors = JSONObject()
            fun merge(source: JSONObject) {
                for (key in source.keys()) if (source.opt(key) is String) colors.put(key, source.getString(key))
            }
            (root.opt("include") as? String)?.let { merge(palette(resolve(path, it), depth + 1)) }
            root.optJSONObject("colors")?.let(::merge)
            palettes[path] = colors
            return colors
        }
        val result = mutableListOf<ThemeDefinition>()
        for (i in 0 until themes.length()) {
            val item = themes.optJSONObject(i) ?: continue
            val path = resolve(manifest, item.optString("path"))
            val raw = item.optString("label")
            val translated = if (raw.startsWith('%') && raw.endsWith('%') && raw.length > 2)
                labels?.opt(raw.trim('%')) as? String else raw
            val label = translated?.takeIf { it.isNotBlank() } ?: item.optString("id").ifBlank {
                path.substringAfterLast('/').substringBeforeLast('.')
            }
            try {
                result += VsCodeTheme.fromColors(label, item.optString("uiTheme"), palette(path, 0))
            } catch (failure: ThemeFileError) {
                throw failure
            } catch (_: Exception) {
                // Other variants can still provide a usable workbench palette.
            }
        }
        if (result.isEmpty()) throw ThemeFileError(R.string.theme_no_palettes)
        val logo = (extension.opt("icon") as? String)?.let { icon ->
            runCatching { readLogo(data, resolve(manifest, icon)) }.getOrNull()
        }
        return ImportedThemes(result, logo)
    }

    // The archive was size-checked above. Reopen it to read only the declared extension logo.
    private fun readLogo(data: ByteArray, path: String): ByteArray? {
        ZipInputStream(data.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: return null
                if (entry.name.removePrefix("./") == path) return bytes(zip, 1024 * 1024)
            }
        }
    }
}
