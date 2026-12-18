package org.mobilism.material.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import android.content.ClipData
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import kotlinx.coroutines.launch
import org.mobilism.material.ReleaseLinks
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import org.mobilism.material.designsystem.AppIconButton
import org.mobilism.material.designsystem.LocalReducedMotion
import org.mobilism.material.designsystem.LocalAppTheme
import org.mobilism.material.designsystem.focusOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import org.mobilism.material.data.ReleaseComment

internal val LocalCommentHold = staticCompositionLocalOf<(() -> Unit)?> { null }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReleaseCommentCard(comment: ReleaseComment, baseUrl: String, onRelease: ((Long) -> Unit)? = null,
    onReply: (() -> Unit)? = null, replyEnabled: Boolean = true,
    collapsed: Boolean? = null, onToggleThread: (() -> Unit)? = null,
    threadContent: CommentContent? = null, earlierComment: Boolean = false,
    onEdit: (() -> Unit)? = null, onDelete: (() -> Unit)? = null,
    actionsEnabled: Boolean = true, originalPoster: String? = null,
    canCopyLink: Boolean = !earlierComment && comment.id > 0, highlighted: Boolean = false,
    topicId: Long? = null, openingPost: Boolean = false,
    find: FindHighlights? = null,
    onImage: (List<String>, Int) -> Unit) {
    var localExpanded by rememberSaveable(baseUrl, comment.id) { mutableStateOf(true) }
    var menu by remember(comment.id) { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val openMenu: (() -> Unit)? = if (canCopyLink) ({ menu = true }) else null
    val expanded = collapsed?.not() ?: localExpanded
    val toggle = { if (onToggleThread != null) onToggleThread() else localExpanded = !localExpanded }
    val bodyState = rememberSaveableStateHolder()
    val content = threadContent ?: remember(comment.contentHtml, comment.quotes) { CommentContent.parse(comment) }
    val interaction = remember { MutableInteractionSource() }
    val reduced = LocalReducedMotion.current
    val linkedLabel = stringResource(R.string.comment_linked)
    val expandedLabel = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    val originalPosterLabel = stringResource(R.string.comment_original_poster)
    val originalPostLabel = stringResource(R.string.comment_original_post)
    val optionsLabel = stringResource(R.string.comment_options)
    val isOriginalPoster = !earlierComment && !originalPoster.isNullOrBlank() &&
        originalPoster.trim().equals(comment.author.trim(), ignoreCase = true)
    val color by animateColorAsState(
        if (highlighted) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        if (reduced) snap() else tween(if (highlighted) 150 else 850), label = "Linked comment",
    )
    Surface(Modifier.fillMaxWidth().testTag("comment-${comment.id}")
        .then(if (highlighted) Modifier.semantics { stateDescription = linkedLabel } else Modifier)
        .then(if (canCopyLink) Modifier.pointerInput(comment.id) { detectTapGestures(onLongPress = { menu = true }) } else Modifier),
        shape = MaterialTheme.shapes.large, color = color) {
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("comment-toggle-${comment.id}")
                .semantics { stateDescription = expandedLabel }
                .focusOutline(interaction).combinedClickable(interactionSource = interaction, indication = ripple(), role = Role.Button,
                    onClickLabel = stringResource(if (expanded) R.string.comment_collapse else R.string.comment_expand), onClick = toggle,
                    onLongClickLabel = optionsLabel, onLongClick = openMenu)
                .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MessageAvatar(comment.author, comment.avatar, Modifier.size(28.dp))
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    UsernameLink(comment.author, style = MaterialTheme.typography.titleSmall, showAvatar = false,
                        color = if (isOriginalPoster) LocalAppTheme.current.originalPoster else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f, fill = false).then(
                            if (isOriginalPoster) Modifier.semantics { stateDescription = originalPosterLabel } else Modifier))
                    if (comment.publishedAt > 0) CommentTimestamp(comment.publishedAt)
                }
                Box {
                    if (onEdit != null || onDelete != null)
                        AppIconButton(Icons.Outlined.MoreVert, optionsLabel, { menu = true }, enabled = actionsEnabled)
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = MaterialTheme.shapes.extraLarge) {
                        val linkLabel = stringResource(R.string.comment_link_label)
                        if (canCopyLink) RoundedMenuItem(stringResource(R.string.comment_copy_link), {
                            menu = false
                            val link = ReleaseLinks.Comment(comment.id, topicId ?: ReleaseLinks.topicId(baseUrl))
                            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(linkLabel, link.url))) }
                        }, MaterialTheme.colorScheme.secondary, icon = Icons.Outlined.ContentCopy)
                        onEdit?.takeIf { actionsEnabled }?.let { edit -> RoundedMenuItem(stringResource(R.string.comment_edit), { menu = false; edit() },
                            MaterialTheme.colorScheme.primary, icon = Icons.Outlined.Edit) }
                        onDelete?.takeIf { actionsEnabled }?.let { delete -> RoundedMenuItem(stringResource(R.string.comment_delete), { menu = false; delete() },
                            MaterialTheme.colorScheme.error, icon = Icons.Outlined.Delete) }
                    }
                }
                if (!expanded) CommentCollapseButton(false, toggle)
                if (openingPost) AppHeading(stringResource(R.string.comment_op), HeadingLevel.Subsection,
                    Modifier.semantics { contentDescription = originalPostLabel }, style = MaterialTheme.typography.titleSmall)
            }
            if (earlierComment) Text(stringResource(R.string.comment_earlier), Modifier.padding(start = 48.dp, end = 12.dp),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AnimatedVisibility(expanded,
                enter = if (reduced) EnterTransition.None else expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
                exit = if (reduced) ExitTransition.None else shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec())) {
                bodyState.SaveableStateProvider("body") {
                    Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp).testTag("comment-body-${comment.id}"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CompositionLocalProvider(LocalCommentHold provides openMenu) {
                            content.quotes.forEach { quote -> QuotedReply(quote, baseUrl, onRelease) }
                            if (content.html.isNotBlank()) ReleaseBody(content.html, baseUrl, onRelease, find = find)
                        }
                        if (comment.images.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(comment.images) { index, url ->
                                ReleaseArtwork(url, stringResource(R.string.comment_open_image, index + 1), Modifier.size(120.dp).clip(MaterialTheme.shapes.large)
                                    .clickable { onImage(comment.images, index) }, contentScale = ContentScale.Fit)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            onReply?.let { reply ->
                                TextButton(reply, enabled = replyEnabled) {
                                    Icon(Icons.AutoMirrored.Outlined.Reply, null, Modifier.size(16.dp))
                                    Text(stringResource(R.string.comment_reply), Modifier.padding(start = 6.dp))
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            CommentCollapseButton(true, toggle)
                        }
                    }
                }
            }
        }
    }
}
