package org.mobilism.material.ui

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.widget.TextView
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.core.view.doOnLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.mobilism.material.data.Release
import org.mobilism.material.data.ReleaseTitles

internal data class FindBlock(val key: String, val item: Int, val text: String)
internal data class FindHit(val key: String, val item: Int, val range: IntRange)

internal fun List<FindBlock>.findOccurrences(query: String): List<FindHit> {
    if (query.isBlank()) return emptyList()
    return buildList {
        for (block in this@findOccurrences) {
            val text = block.text.replace('\u00a0', ' ')
            var start = text.indexOf(query, ignoreCase = true)
            while (start >= 0) {
                val end = start + query.length
                add(FindHit(block.key, block.item, start until end))
                start = text.indexOf(query, end, ignoreCase = true)
            }
        }
    }
}

// Index rendered forum text once per open search, including rows the lazy list hasn't composed.
@Composable
internal fun rememberReleaseText(release: Release, sections: List<ReleaseTextSection>, first: ReleaseTextSection?,
    hasImages: Boolean, groups: List<DownloadGroup>, notes: String, comments: List<ThreadComment>,
    collapsed: List<Long>, titleIndex: Int): List<FindBlock>? {
    val options = LocalForumFormatting.current
    val nativeHelp = LocalDownloadHelpHandler.current != null
    // Drop stale offsets immediately if the post or comment order changes during a search.
    return key(release, sections, first, hasImages, groups, notes, comments, collapsed, titleIndex, options, nativeHelp) {
        var blocks by remember { mutableStateOf<List<FindBlock>?>(null) }
        LaunchedEffect(Unit) {
            blocks = withContext(Dispatchers.Default) {
                val base = release.browserUrl ?: "https://forum.mobilism.org/"
                buildList {
                    add(FindBlock("title", titleIndex, ReleaseTitles.parse(release.title, release.section).name))
                    var item = titleIndex + 2 // Title and author metadata
                    fun section(part: ReleaseTextSection) {
                        val text = part.changelogPlaceholder ?: forumText(part.html, base,
                            options.copy(section = part.kind),
                            descriptionTitle = release.title.takeIf { part.kind == ReleaseSection.Description }).toString()
                        add(FindBlock(part.kind.name, item++, text))
                    }
                    first?.let(::section)
                    if (hasImages) item++
                    sections.forEach { if (it !== first) section(it) }
                    fun downloadNotes(html: String, prefix: String) {
                        if (html.isBlank()) return
                        DownloadNotesParser.parse(html, base).forEachIndexed { index, part ->
                            if (!part.help || !nativeHelp) add(FindBlock("$prefix$index", item, forumText(part.html, base, options).toString()))
                        }
                    }
                    if (groups.isNotEmpty() || notes.isNotBlank()) {
                        downloadNotes(notes, "note-")
                        groups.forEachIndexed { index, group -> downloadNotes(group.notesHtml, "note-group-$index-") }
                        item++
                    }
                    item++ // Comments heading
                    val commentBase = release.browserUrl ?: "https://forum.mobilism.org/viewtopic.php?t=${release.id}"
                    comments.forEachIndexed { index, row ->
                        ensureActive()
                        if (row.comment.id !in collapsed && row.content.html.isNotBlank()) {
                            add(FindBlock("comment-${row.comment.id}", item + index, forumText(row.content.html, commentBase,
                                options.copy(cleanUpReleaseText = false)).toString()))
                        }
                    }
                }
            }
        }
        blocks
    }
}

internal class FindTarget(val hit: FindHit) {
    val requester = BringIntoViewRequester()
    var line by mutableStateOf<Rect?>(null)

    fun locate(view: TextView) = view.doOnLayout {
        val layout = view.layout ?: return@doOnLayout
        val row = layout.getLineForOffset(hit.range.first)
        val top = view.totalPaddingTop
        line = Rect(0f, (top + layout.getLineTop(row)).toFloat(), view.width.toFloat(),
            (top + layout.getLineBottom(row)).toFloat())
    }
}

@Composable
internal fun RevealFindTarget(list: LazyListState, target: FindTarget?) {
    LaunchedEffect(target, list) {
        if (target == null) return@LaunchedEffect
        val item = target.hit.item
        if (target.hit.key == "title" || list.layoutInfo.visibleItemsInfo.none { it.index == item }) {
            list.scrollToItem(item)
        }
        // The keyboard can still be resizing the viewport when the first match arrives.
        snapshotFlow { target.line to list.layoutInfo.viewportSize }.collectLatest { (line, _) ->
            if (line != null) target.requester.bringIntoView(line)
        }
    }
}

internal class FindHighlights(val hits: List<FindHit>, val target: FindTarget?) {
    @Composable
    fun annotated(text: String) = MaterialTheme.colorScheme.let { colors ->
        buildAnnotatedString {
            append(text)
            for (hit in hits) {
                val active = hit == target?.hit
                addStyle(SpanStyle(color = if (active) colors.onPrimary else colors.onTertiaryContainer,
                    background = if (active) colors.primary else colors.tertiaryContainer),
                    hit.range.first, hit.range.last + 1)
            }
        }
    }

    @Composable
    fun styled(text: Spanned): Spanned {
        val colors = MaterialTheme.colorScheme
        return remember(this, text, colors) {
            SpannableStringBuilder(text).apply {
                for (hit in hits) {
                    val active = hit == target?.hit
                    val background = if (active) colors.primary else colors.tertiaryContainer
                    val foreground = if (active) colors.onPrimary else colors.onTertiaryContainer
                    setSpan(BackgroundColorSpan(background.toArgb()), hit.range.first, hit.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(ForegroundColorSpan(foreground.toArgb()), hit.range.first, hit.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
    }
}
