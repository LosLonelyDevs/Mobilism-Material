package org.mobilism.material.ui

import androidx.compose.ui.res.stringResource
import org.mobilism.material.R

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.mobilism.material.data.DownloadHelp

@Composable
internal fun DownloadNotes(html: String, baseUrl: String, onRelease: (Long) -> Unit,
    onBeforeHelp: () -> Unit = {}, highlights: Map<String, FindHighlights> = emptyMap(), findPrefix: String = "note-") {
    val openHelp = LocalDownloadHelpHandler.current
    val parts = remember(html, baseUrl) { DownloadNotesParser.parse(html, baseUrl) }
    Column {
        parts.forEachIndexed { index, part ->
            if (part.help && openHelp != null) DownloadHelpAction {
                onBeforeHelp()
                openHelp()
            } else ReleaseBody(part.html, baseUrl, onRelease, cleanUp = true, find = highlights["$findPrefix$index"])
        }
    }
}

@Composable
internal fun DownloadHelpAction(onOpen: () -> Unit) {
    var held by remember { mutableStateOf(false) }
    if (held) ForumLinkActions(DownloadHelp.URL, onDismiss = { held = false })
    val style = MaterialTheme.typography.bodyLarge
    val prompt = stringResource(R.string.download_help_prompt)
    val link = stringResource(R.string.download_help_link)
    Text(buildAnnotatedString {
        append(prompt)
        withStyle(SpanStyle(fontWeight = FontWeight.Bold,
            textDecoration = TextDecoration.Underline)) { append(link) }
        append(".")
    }, modifier = Modifier.fillMaxWidth().testTag("download-help-action")
        .combinedClickable(role = Role.Button, onClickLabel = stringResource(R.string.download_help_open),
            onLongClickLabel = stringResource(R.string.link_show_options), onClick = onOpen, onLongClick = { held = true })
        .heightIn(min = 48.dp).padding(top = if (LocalForumFormatting.current.cleanUpReleaseText) 0.dp else 4.dp, bottom = 8.dp),
        style = style, fontSize = (style.fontSize.value - 1).sp, color = MaterialTheme.colorScheme.secondary)
}
