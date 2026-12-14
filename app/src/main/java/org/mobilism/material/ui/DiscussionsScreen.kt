package org.mobilism.material.ui

import android.content.ClipData
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import org.jsoup.Jsoup
import org.mobilism.material.R
import org.mobilism.material.data.*
import org.mobilism.material.designsystem.*
import java.text.DateFormat
import java.util.Date

@Composable
fun DiscussionsScreen(model: DiscussionsViewModel, auth: AuthState, onBack: () -> Unit,
    onSignIn: (DiscussionTopic, DiscussionCategory?) -> Unit, linkedUrl: String? = null) {
    val context = LocalContext.current
    CompositionLocalProvider(LocalForumLinkHandler provides { url -> openForumBrowser(context, url); Unit }) {
        DiscussionsContent(model, auth, onBack, onSignIn, linkedUrl)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiscussionsContent(model: DiscussionsViewModel, auth: AuthState, onBack: () -> Unit,
    onSignIn: (DiscussionTopic, DiscussionCategory?) -> Unit, linkedUrl: String?) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val savedScreens = rememberSaveableStateHolder()
    var menu by remember(state.destination) { mutableStateOf(false) }
    var gallery by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var managedCommentId by rememberSaveable(state.topic?.key) { mutableStateOf<Long?>(null) }
    var commentAction by rememberSaveable(state.topic?.key) { mutableStateOf(ForumCommentAction.Edit.name) }
    if (auth is AuthState.SignedIn) state.topic?.let { topic -> managedCommentId?.let { postId ->
        val comment = state.comments.items.firstOrNull { it.id == postId && canManageComment(it, auth) }
        if (comment != null) ForumCommentEditor(ForumCommentTarget(topic.id, postId, ForumCommentAction.valueOf(commentAction), topic.forumId),
            auth.username, comment.contentHtml) { refresh ->
            managedCommentId = null
            if (refresh) model.refreshManagedComment(postId)
        }
    } }
    val busy = when { state.topic != null -> state.comments.busy; state.category != null -> state.topics.busy; else -> state.loading }
    val refresh = {
        if (!state.composer.posting && !busy) {
            when { state.topic != null -> model.loadComments(true); state.category != null -> model.loadTopics(true); else -> model.loadCategories() }
        }
    }
    val back = { if (!model.back()) onBack() }
    BackHandler(onBack = back)
    LaunchedEffect(state.notice) {
        state.notice?.let { snackbar.showSnackbar(it); model.noticeShown() }
    }
    gallery?.let { (urls, index) -> ReleaseImageViewer(urls, index, onDismiss = { gallery = null }) }
    if (state.composer.open) ReleaseCommentComposer(state.composer, model::editDraft, model::post, model::closeComposer,
        onCheckComments = { model.closeComposer(); model.loadComments(refresh = true) }, onRemoveReply = model::removeReply)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(title = { AppHeading(if (state.topic != null || linkedUrl != null) {
                if (state.announcementsOnly) stringResource(R.string.discussion_announcement) else stringResource(R.string.discussion_title)
            } else state.category?.name ?: if (state.announcementsOnly) stringResource(R.string.drawer_announcements) else stringResource(R.string.drawer_discussions),
                HeadingLevel.Page, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), back, enabled = !state.composer.posting) },
                actions = {
                    val url = state.topic?.browserUrl ?: linkedUrl ?: state.category?.browserUrl ?: "https://forum.mobilism.org/"
                    Box {
                        AppIconButton(Icons.Outlined.MoreVert, stringResource(R.string.discussion_options), { menu = true })
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = MaterialTheme.shapes.extraLarge) {
                            RoundedMenuItem(stringResource(R.string.discussion_copy_url), accent = LocalAppTheme.current.featured, icon = Icons.Outlined.ContentCopy, onClick = {
                                menu = false
                                scope.launch {
                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(resources.getString(R.string.discussion_url), url)))
                                    snackbar.showSnackbar(resources.getString(R.string.discussion_url_copied))
                                }
                            })
                            RoundedMenuItem(stringResource(R.string.release_open_browser), accent = MaterialTheme.colorScheme.tertiary, icon = Icons.Outlined.OpenInBrowser,
                                onClick = { menu = false; openForumBrowser(context, url) })
                        }
                    }
                })
        },
        bottomBar = {
            state.topic?.let { topic ->
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center) {
                        ExpressiveButton({ if (auth is AuthState.SignedIn) model.openComposer() else onSignIn(topic, state.category) },
                            Modifier.widthIn(max = 680.dp).fillMaxWidth(), enabled = !state.composer.posting) {
                            Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(20.dp))
                            Text(if (auth is AuthState.SignedIn) if (state.composer.draft.isNotEmpty()) stringResource(R.string.discussion_continue_draft) else stringResource(R.string.forum_comment_field)
                                else stringResource(R.string.release_sign_in_comment), Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            PullToRefreshBox(isRefreshing = busy, onRefresh = refresh, indicator = {},
                modifier = Modifier.widthIn(max = 760.dp).fillMaxSize().semantics {
                    customActions = listOf(CustomAccessibilityAction(resources.getString(R.string.release_refresh)) {
                        if (state.composer.posting || busy) false else { refresh(); true }
                    })
                }) {
                AppScreenContent(state, { it.destination }, state.forward) { screen ->
                    savedScreens.SaveableStateProvider(screen.destination) {
                        when {
                            screen.topic != null -> DiscussionReader(screen, model::loadComments,
                                onReply = { if (auth is AuthState.SignedIn) model.openComposer(it) else onSignIn(screen.topic, screen.category) },
                                auth = auth, onManage = { comment, action -> commentAction = action.name; managedCommentId = comment.id },
                                onImage = { urls, index -> gallery = urls to index })
                            linkedUrl != null -> Column(Modifier.padding(20.dp)) {
                                if (screen.loading) LoadingState(if (screen.announcementsOnly) stringResource(R.string.discussion_loading_announcement) else stringResource(R.string.discussion_loading_discussion), Modifier.fillMaxWidth())
                                screen.error?.let {
                                    ErrorPanel(it, onRetry = model::loadCategories)
                                    AppTextButton(stringResource(R.string.release_open_browser), { openForumBrowser(context, linkedUrl) })
                                }
                            }
                            screen.category != null -> DiscussionTopics(screen, model::openTopic, model::loadTopics,
                                model::editQuery, onSearch = { keyboard?.hide(); model.search() }, model::clearSearch)
                            else -> DiscussionCategories(screen, model::selectArea, model::openCategory, model::loadCategories, model::loadActivity)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscussionCategories(state: DiscussionsState, onArea: (DiscussionArea) -> Unit,
    onCategory: (DiscussionCategory) -> Unit, onRetry: () -> Unit, onVisible: suspend (DiscussionCategory) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val accents = listOf(colors.primary, colors.tertiary, colors.secondary)
    val now by produceState(System.currentTimeMillis()) {
        while (true) { delay(60_000); value = System.currentTimeMillis() }
    }
    Column(Modifier.fillMaxSize()) {
        if (!state.announcementsOnly) AppChoiceTabs(DiscussionArea.entries.map { area ->
            stringResource(when (area) {
                DiscussionArea.Apps -> R.string.category_section_apps
                DiscussionArea.Games -> R.string.category_section_games
                DiscussionArea.Books -> R.string.category_section_books
                DiscussionArea.Community -> R.string.profile_community
            })
        }, state.area.ordinal) { onArea(DiscussionArea.entries[it]) }
        key(state.area) {
            LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize().testTag("discussion-categories")) {
                if (state.loading) item { LoadingState(stringResource(R.string.discussion_loading_forums), Modifier.fillMaxWidth()) }
                state.error?.let { item { ErrorPanel(it, onRetry = onRetry) } }
                state.categories.groupBy { it.section }.forEach { (section, categories) ->
                    if (section.isNotBlank()) item(key = "section:$section") {
                        AppHeading(section, HeadingLevel.Section, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
                    }
                    itemsIndexed(categories, key = { _, category -> category.key }) { index, category ->
                        LaunchedEffect(category, state.activityGeneration, lifecycle) {
                            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { onVisible(category) }
                        }
                        val accent = accents[index % accents.size]
                        ExpressiveCard({ onCategory(category) }, Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))) {
                            Row(Modifier.padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Surface(color = accent.copy(alpha = 0.14f), shape = MaterialTheme.shapes.medium) {
                                    Icon(Icons.Outlined.Forum, null, Modifier.padding(12.dp).size(28.dp), tint = accent)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(category.name, style = MaterialTheme.typography.titleMedium, color = accent)
                                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        val topics = category.topics
                                        Text(if (topics != null) pluralStringResource(R.plurals.discussion_topics,
                                            topics.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), topics) else stringResource(R.string.discussion_browse_conversations),
                                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        state.categoryActivity[category.key]?.let { timestamp ->
                                            Text(DateUtils.getRelativeTimeSpanString(timestamp * 1000, now,
                                                DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString(),
                                                modifier = Modifier.weight(1.5f).testTag("discussion-activity:${category.key}"),
                                                style = MaterialTheme.typography.bodySmall, color = accent, textAlign = TextAlign.End,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (!state.loading && state.error == null && state.categories.isEmpty()) item {
                    DiscussionEmpty(stringResource(R.string.discussion_no_forums_available), stringResource(R.string.discussion_refresh_to_check_again))
                }
            }
        }
    }
}

@Composable
private fun DiscussionTopics(state: DiscussionsState, onTopic: (DiscussionTopic) -> Unit, onMore: (Boolean) -> Unit,
    onQuery: (String) -> Unit, onSearch: () -> Unit, onClear: () -> Unit) {
    val announcements = state.announcementsOnly || state.category?.section == "Announcements" || state.category?.id == 13L
    val cardPadding = if (announcements) PaddingValues(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 4.dp)
        else PaddingValues(20.dp)
    Column(Modifier.fillMaxSize()) {
        AppSearchField(state.query, onQuery, stringResource(R.string.discussion_search_topics),
            if (state.category?.id == 12L) stringResource(R.string.discussion_search_all_discussions) else stringResource(R.string.discussion_search_this_forum), onSearch,
            Icons.Outlined.Search, Icons.AutoMirrored.Outlined.ArrowForward,
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp).testTag("discussion-search"))
        key(state.submittedQuery) {
            LazyColumn(state = rememberLazyListState(), modifier = Modifier.fillMaxSize().testTag("discussion-topics"),
                contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.submittedQuery.isNotBlank()) item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.discussion_results, state.submittedQuery),
                            Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AppTextButton(stringResource(R.string.discussion_clear), onClear)
                    }
                }
                items(state.topics.items, key = { it.key }) { topic ->
                    val preview = remember(topic.contentHtml) { Jsoup.parse(topic.contentHtml).text() }
                    ExpressiveCard({ onTopic(topic) }, Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(cardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(topic.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                                fontSize = (MaterialTheme.typography.titleMedium.fontSize.value + 1).sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("discussion-title:${topic.key}"))
                            if (preview.isNotBlank()) Text(preview, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("discussion-preview:${topic.key}"))
                            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (announcements) {
                                    UsernameLink(topic.author, style = MaterialTheme.typography.labelMedium)
                                    SingleLineMetadataRow(10.dp, listCard = true, metadata = {
                                        ReleasePostDate(topic.activityAt, textStyle = MaterialTheme.typography.labelSmall)
                                        MetadataCount(Icons.Outlined.ChatBubbleOutline, topic.replies.toString(),
                                            pluralStringResource(R.plurals.release_replies,
                                                topic.replies.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), topic.replies),
                                            MaterialTheme.colorScheme.primary)
                                        MetadataCount(Icons.Outlined.Visibility, topic.views.toString(),
                                            pluralStringResource(R.plurals.discussion_views,
                                                topic.views.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), topic.views),
                                            LocalAppTheme.current.featured)
                                    }) {
                                        if (topic.pinned) Box(Modifier.padding(top = 12.dp)) { PinnedBadge() }
                                    }
                                } else {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        UsernameLink(topic.author, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                                        DiscussionDate(topic.activityAt)
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                            Text(pluralStringResource(R.plurals.release_replies,
                                                topic.replies.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), topic.replies),
                                                Modifier.weight(1f, fill = false),
                                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(pluralStringResource(R.plurals.discussion_views,
                                                topic.views.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), topic.views),
                                                Modifier.weight(1f, fill = false),
                                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        if (topic.pinned) PinnedBadge()
                                    }
                                }
                            }
                        }
                    }
                }
                if (state.topics.busy) item { LoadingState(stringResource(R.string.discussion_loading_topics), Modifier.fillMaxWidth()) }
                state.topics.error?.let { item { ErrorPanel(it, onRetry = { onMore(false) }) } }
                if (!state.topics.busy && state.topics.error == null) {
                    if (state.topics.items.isEmpty()) item {
                        DiscussionEmpty(if (state.submittedQuery.isBlank()) stringResource(R.string.discussion_no_topics_yet) else stringResource(R.string.discussion_no_matching_topics),
                            if (state.submittedQuery.isBlank()) stringResource(R.string.discussion_empty_hint) else stringResource(R.string.discussion_no_matches_hint))
                    } else if (state.topics.canLoadMore) item { AppTextButton(stringResource(R.string.discussion_load_more_topics), { onMore(false) }, Modifier.fillMaxWidth()) }
                }
            }
        }
    }
}

@Composable
private fun PinnedBadge() {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer, shape = MaterialTheme.shapes.small) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.PushPin, null, Modifier.size(14.dp))
            Text(stringResource(R.string.discussion_pinned), style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
private fun DiscussionReader(state: DiscussionsState, onMore: (Boolean) -> Unit, onReply: (ReleaseComment) -> Unit,
    auth: AuthState, onManage: (ReleaseComment, ForumCommentAction) -> Unit,
    onImage: (List<String>, Int) -> Unit) {
    val topic = state.topic ?: return
    var collapsedComments by rememberSaveable(topic.key) { mutableStateOf(emptyList<Long>()) }
    val commentTree = remember(state.comments.items) { CommentTree.build(state.comments.items) }
    var sort by rememberSaveable(topic.key) { mutableStateOf(CommentSort()) }
    val ordered = remember(commentTree, sort) { sort.order(commentTree) }
    val commentRows = remember(ordered, collapsedComments) { CommentTree.flatten(ordered, collapsedComments.toSet()) }
    val list = rememberLazyListState()
    // The opening card already has 12 dp of padding around its content.
    val pageInset = Modifier.padding(horizontal = 12.dp)
    CommentJumpList(topic.id, ordered, commentRows, collapsedComments, { collapsedComments = it }, list,
        firstRow = { 3 }, modifier = Modifier.fillMaxSize().testTag("discussion-reader"),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 20.dp)) { highlight, _ ->
        item {
            Column(pageInset, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppHeading(topic.title, HeadingLevel.Section, style = MaterialTheme.typography.headlineMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (topic.pinned) PinnedBadge()
                    Text(stringResource(R.string.discussion_replies_and_views,
                        pluralStringResource(R.plurals.release_replies,
                            topic.replies.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), topic.replies),
                        pluralStringResource(R.plurals.discussion_views,
                            topic.views.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), topic.views)),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            ReleaseCommentCard(topic.originalPost, topic.browserUrl, originalPoster = topic.author, openingPost = true,
                canCopyLink = false, onImage = onImage)
        }
        item("comments-heading") {
            Column(pageInset) {
                AppHeading(stringResource(R.string.release_comments), HeadingLevel.Section, style = MaterialTheme.typography.titleMedium)
                CommentSortMenu(sort, maxOf(topic.replies, state.comments.items.size.toLong())) { sort = sort.select(it) }
            }
        }
        items(commentRows, key = { it.comment.id }) { row ->
            val comment = row.comment
            val canManage = !row.placeholder && canManageComment(comment, auth)
            CommentThreadRow(row.depth, pageInset) {
                ReleaseCommentCard(comment, topic.browserUrl, onReply = if (row.placeholder) null else ({ onReply(comment) }),
                    replyEnabled = !state.composer.posting, threadContent = row.content, earlierComment = row.placeholder,
                    originalPoster = topic.author, highlighted = highlight == comment.id, topicId = topic.id,
                    onEdit = if (canManage) ({ onManage(comment, ForumCommentAction.Edit) }) else null,
                    onDelete = if (canManage) ({ onManage(comment, ForumCommentAction.Delete) }) else null,
                    actionsEnabled = !state.composer.posting,
                    collapsed = comment.id in collapsedComments,
                    onToggleThread = {
                        collapsedComments = if (comment.id in collapsedComments) collapsedComments - comment.id
                            else collapsedComments + comment.id
                    }, onImage = onImage)
            }
        }
        if (state.comments.busy) item { LoadingState(stringResource(R.string.release_loading_comments), pageInset.fillMaxWidth()) }
        state.comments.error?.let { item { ErrorPanel(it, pageInset, onRetry = { onMore(false) }) } }
        if (!state.comments.busy && state.comments.error == null) {
            if (state.comments.canLoadMore) item { AppTextButton(stringResource(R.string.release_load_more_comments), { onMore(false) }, pageInset.fillMaxWidth()) }
            else if (state.comments.items.isEmpty()) item { DiscussionEmpty(stringResource(R.string.discussion_start_the_conversation), stringResource(R.string.discussion_first_comment), pageInset) }
        }
    }
}

@Composable
private fun DiscussionEmpty(title: String, detail: String, modifier: Modifier = Modifier) {
    AppSurface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DiscussionDate(timestamp: Long) {
    if (timestamp > 0) Text(remember(timestamp) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(timestamp * 1000)) },
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
