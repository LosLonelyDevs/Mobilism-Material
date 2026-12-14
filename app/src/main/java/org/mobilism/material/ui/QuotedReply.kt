package org.mobilism.material.ui

import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jsoup.Jsoup
import org.mobilism.material.designsystem.AppTextButton

@Composable
internal fun QuotedReply(author: String, html: String, baseUrl: String,
    onRelease: ((Long) -> Unit)? = null, onRemove: (() -> Unit)? = null) {
    val quote = remember(author, html) { QuotedComment(author, CommentContent.parse(html)) }
    QuotedReply(quote, baseUrl, onRelease, onRemove)
}

@Composable
internal fun QuotedReply(quote: QuotedComment, baseUrl: String, onRelease: ((Long) -> Unit)? = null,
    onRemove: (() -> Unit)? = null, depth: Int = 1) {
    var expanded by rememberSaveable(quote.author, quote.content.html) { mutableStateOf(false) }
    val bodyState = rememberSaveableStateHolder()
    val preview = remember(quote.content.html) { Jsoup.parse(quote.content.html).text() }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.commentRail(depth).padding(start = if (depth <= 4) 12.dp else 4.dp, end = 4.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UsernameLink(quote.author, Modifier.weight(1f), label = quote.author.ifBlank { stringResource(R.string.quote_quoted_message) },
                    prefix = if (quote.author.isBlank()) "" else stringResource(R.string.quote_replying_to_prefix),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 2)
                AppTextButton(if (expanded) stringResource(R.string.quote_hide_quote) else stringResource(R.string.quote_show_quote), { expanded = !expanded })
            }
            if (expanded) {
                bodyState.SaveableStateProvider("quote") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        quote.content.quotes.forEach { QuotedReply(it, baseUrl, onRelease, depth = depth + 1) }
                        if (quote.content.html.isNotBlank()) ReleaseBody(quote.content.html, baseUrl, onRelease)
                    }
                }
            } else {
                if (preview.isNotBlank()) Text(preview, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (quote.content.quotes.isNotEmpty()) Text(pluralStringResource(R.plurals.quote_earlier_replies, quote.content.quotes.size, quote.content.quotes.size),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            onRemove?.let { AppTextButton(stringResource(R.string.quote_remove_reply), it) }
        }
    }
}
