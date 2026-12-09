package org.mobilism.material.data

import org.json.JSONObject

data class HiddenRelease(
    val id: Long, val section: ContentSection?, val name: String, val author: String?,
    val series: Boolean, val packageName: String?, val thumbnail: String? = null,
) {
    fun matches(other: HiddenRelease): Boolean {
        if (id == other.id) return true
        if (section != other.section || section == null || series != other.series) return false
        if (packageName != null && other.packageName != null) return packageName == other.packageName
        return name.isNotBlank() && name.equals(other.name, true) &&
            (author == null || other.author == null || author.equals(other.author, true))
    }

    internal fun encode(): String = JSONObject().put("id", id).put("section", section?.name)
        .put("name", name).put("author", author).put("series", series).put("package", packageName)
        .put("thumbnail", thumbnail).toString()

    companion object {
        private const val month = "(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?|Spring|Summer|Fall|Autumn|Winter)"
        private val issue = Regex("""(?i)[\s,:\u2013\u2014-]+(?:(?:issue|vol(?:ume)?\.?|no\.?|number|#)\s*#?\d+\b.*|(?:\d{1,2}\s+)?$month\b.*\b(?:19|20)\d{2}\b.*|(?:19|20)\d{2}[-/.]\d{1,2}(?:[-/.]\d{1,2})?|\d{1,2}[-/.]\d{1,2}[-/.](?:19|20)\d{2})$""")
        // Mobilism's Magazines & Newspapers forum also uses plain numbered or year-only issues.
        private val periodicalNumber = Regex("""\s+[-\u2013\u2014]\s+\d+(?:/\d+)?$""")
        private val edition = Regex("""(?i)[\s,:(-]+(?:\d+(?:st|nd|rd|th)|first|second|third|revised|updated)\s+edition\)?$""")
        private val trailingVersion = Regex("""\s+\d+(?:\.\d+)+$""")

        fun from(release: Release, thumbnail: String? = release.thumbnail): HiddenRelease {
            val book = release.section == ContentSection.Books
            val title = if (book) ReleaseTitles.parse(release.title, ContentSection.Books) else release.appTitle
            val seriesName = BookTitles.seriesName(title.series)
            val publication = if (book && title.bookAuthor == null) {
                val base = title.name.replace(issue, "")
                (if (release.categoryId == 123L) base.replace(periodicalNumber, "") else base)
                    .trim().takeIf { it.isNotEmpty() && it != title.name }
            } else null
            val name = seriesName ?: publication ?: if (book) title.name.replace(edition, "")
                else if (title.version == null) title.name.replace(trailingVersion, "") else title.name
            val pkg = if (book) null else release.storePackage ?: release.contentHtml.takeIf { it.isNotBlank() }
                ?.let { ReleaseVersions.packageName(release) }
            return HiddenRelease(release.id, release.section, name, title.bookAuthor, seriesName != null || publication != null,
                pkg, thumbnail?.takeIf(String::isNotBlank))
        }

        internal fun decode(value: String): HiddenRelease = JSONObject(value).run {
            HiddenRelease(getLong("id"), optString("section").takeIf(String::isNotEmpty)?.let(ContentSection::valueOf),
                getString("name"), optString("author").takeIf(String::isNotEmpty), getBoolean("series"),
                optString("package").takeIf(String::isNotEmpty), (opt("thumbnail") as? String)?.takeIf(String::isNotBlank))
        }
    }
}

fun List<HiddenRelease>.hides(release: Release): Boolean {
    if (isEmpty()) return false
    // A release can omit its section. Compare against saved sections in that case.
    if (release.section == null) {
        return groupBy { it.section }.any { (section, rules) ->
            val candidate = HiddenRelease.from(release.copy(section = section))
            rules.any { it.matches(candidate) }
        }
    }
    val candidate = HiddenRelease.from(release)
    return any { it.matches(candidate) }
}
