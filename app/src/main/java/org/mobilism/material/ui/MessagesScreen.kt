package org.mobilism.material.ui

import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.mobilism.material.data.MessageFolder
import org.mobilism.material.data.FailureKind
import org.mobilism.material.data.PrivateMessage
import org.mobilism.material.data.PrivateMessages
import org.mobilism.material.designsystem.AppIconButton
import org.mobilism.material.designsystem.AppTextButton
import org.mobilism.material.designsystem.ExpressiveButton
import org.mobilism.material.designsystem.LoadingState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(state: MessagesState, username: String, onFolder: (MessageFolder) -> Unit,
    onRefresh: () -> Unit, onMore: () -> Unit, onOpen: (PrivateMessage) -> Unit, onRead: (Long) -> Unit,
    onBack: () -> Unit, onSignIn: () -> Unit, onRefreshConversation: () -> Unit,
    onReply: () -> Unit, onEdit: (String) -> Unit, onSend: () -> Unit, onCloseReply: () -> Unit,
    onNoticeShown: () -> Unit, onRelease: (Long) -> Unit = {},
    onCheckReply: () -> Unit = {}, onRetryReply: () -> Unit = {}, onNewReply: () -> Unit = {},
    actions: MailboxActions? = null) {
    val snackbar = remember { SnackbarHostState() }
    val inboxScroll = rememberLazyListState()
    val sentScroll = rememberLazyListState()
    val detail = state.conversationId != null
    val actionState = actions?.state?.collectAsStateWithLifecycle()?.value
    BackHandler(detail) { if (!state.sending && actionState?.busy != true) onBack() }
    if (actionState != null && actions != null) MailboxActionDialogs(actionState, actions, onRefreshConversation, onSignIn)
    LaunchedEffect(state.notice) { state.notice?.let { snackbar.showSnackbar(it); onNoticeShown() } }
    if (state.replying) MessageReplyComposer(state, username, onEdit, onSend, onCloseReply,
        onCheck = onCheckReply, onRetry = onRetryReply, onNew = onNewReply, onSignIn = onSignIn)
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(
            title = { AppHeading(if (detail) stringResource(R.string.message_conversation) else stringResource(R.string.notification_messages_channel), HeadingLevel.Page,
                style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onBack, enabled = !state.sending) },
            actions = {
                if (!detail && actions != null) AppTextButton(stringResource(R.string.notification_message_new), actions::compose)
                AppIconButton(Icons.Outlined.Refresh, stringResource(R.string.message_refresh_messages),
                if (detail) onRefreshConversation else onRefresh,
                enabled = !state.sending && !state.checkingReply && !(if (detail) state.loading else state.mailbox.busy)) },
        ) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (!detail) PrimaryTabRow(selectedTabIndex = state.folder.ordinal) {
                MessageFolder.entries.forEach { folder ->
                    Tab(selected = state.folder == folder, onClick = { onFolder(folder) }, text = { Text(stringResource(if (folder == MessageFolder.Inbox) R.string.message_inbox else R.string.message_sent_folder)) })
                }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                if (detail) key(state.conversationId) {
                    LazyColumn(Modifier.widthIn(max = 840.dp).fillMaxSize().testTag("message-conversation"),
                        contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        state.conversation.firstOrNull()?.let { item -> item("subject") {
                            AppHeading(item.subject.ifBlank { stringResource(R.string.message_no_subject) }, HeadingLevel.Section,
                                style = MaterialTheme.typography.headlineSmall)
                        } }
                        if (state.loading) item { LoadingState(stringResource(R.string.message_loading_conversation), Modifier.fillMaxWidth()) }
                        state.error?.let { item { ErrorPanel(it, onRetry = onRefreshConversation) } }
                        state.readError?.let { item { ErrorPanel(it, onRetry = onRefreshConversation) } }
                        items(state.conversation, key = { it.id }) { message ->
                            MessageBubble(message, username, onRead = { onRead(message.id) },
                                marking = message.id in state.marking, onRelease = onRelease,
                                onDelete = actions?.takeUnless { state.loading || state.sending || state.checkingReply }
                                    ?.let { { it.selectForDeletion(message) } })
                        }
                        if (state.replyTarget != null) item("reply") {
                            ExpressiveButton(if (state.sendUnconfirmed) onNewReply else onReply,
                                Modifier.fillMaxWidth(), enabled = !state.loading && !state.sending) {
                                Text(if (state.sendUnconfirmed) stringResource(R.string.message_new_reply) else if (state.draft.isBlank()) stringResource(R.string.comment_reply) else stringResource(R.string.message_continue_reply))
                            }
                            if (state.sendUnconfirmed) AppTextButton(stringResource(R.string.message_review_previous_reply), onReply)
                        }
                    }
                } else {
                    val mailbox = state.mailbox
                    LazyColumn(Modifier.widthIn(max = 840.dp).fillMaxSize().testTag("message-mailbox"),
                        state = if (state.folder == MessageFolder.Inbox) inboxScroll else sentScroll,
                        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        state.readError?.let { item { ErrorPanel(it, onRetry = onRefresh) } }
                        items(mailbox.threads, key = { it.id }) { thread ->
                            MessageThreadCard(thread, state.folder, state.marking, onOpen, onRead)
                        }
                        if (mailbox.busy) item { LoadingState(stringResource(R.string.message_loading_messages), Modifier.fillMaxWidth()) }
                        mailbox.error?.let { item {
                            ErrorPanel(it, onRetry = if (mailbox.page == 0 || mailbox.refreshFailed) onRefresh else onMore)
                            if (mailbox.needsSignIn) AppTextButton(stringResource(R.string.premium_sign_in_again), onSignIn)
                        } }
                        if (!mailbox.busy && mailbox.error == null) {
                            if (mailbox.items.isEmpty()) item { Text(if (state.folder == MessageFolder.Inbox) stringResource(R.string.message_your_inbox_is_empty) else stringResource(R.string.message_no_sent_messages)) }
                            else if (mailbox.canLoadMore) item { AppTextButton(stringResource(R.string.message_load_more_messages), onMore) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageReplyComposer(state: MessagesState, username: String, onEdit: (String) -> Unit,
    onSend: () -> Unit, onClose: () -> Unit, onCheck: () -> Unit, onRetry: () -> Unit,
    onNew: () -> Unit, onSignIn: () -> Unit) {
    var confirmRetry by remember(state.messageId) { mutableStateOf(false) }
    var verifying by remember(state.messageId) { mutableStateOf(false) }
    val needsSignIn = state.sendFailure in setOf(FailureKind.Session, FailureKind.Credentials)
    val needsVerification = state.sendFailure == FailureKind.Challenge
    if (verifying) MessageAccessVerification(onDismiss = { verifying = false },
        onContinue = { verifying = false; onCheck() })
    if (confirmRetry && state.sendUnconfirmed && !state.sending) AlertDialog(
        onDismissRequest = { confirmRetry = false },
        title = { Text(stringResource(R.string.message_send_this_reply_again)) },
        text = { Text(stringResource(R.string.message_duplicate_warning)) },
        confirmButton = { AppTextButton(stringResource(R.string.mailbox_send_again), { confirmRetry = false; onRetry() },
            enabled = !state.checkingReply, modifier = Modifier.testTag("confirm-message-retry")) },
        dismissButton = { AppTextButton(stringResource(R.string.forum_comment_cancel), { confirmRetry = false }) },
    )
    ModalBottomSheet(onDismissRequest = { if (!state.sending) onClose() },
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        sheetGesturesEnabled = !state.sending,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !state.sending,
            shouldDismissOnClickOutside = !state.sending)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AppHeading(stringResource(R.string.message_reply_to, state.replyTarget?.recipient(username).orEmpty()), HeadingLevel.Page,
                style = MaterialTheme.typography.headlineSmall)
            Text(state.replyTarget?.subject.orEmpty(), style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(state.draft, onEdit, Modifier.fillMaxWidth().testTag("message-draft"),
                readOnly = state.sending || state.sendUnconfirmed, label = { Text(stringResource(R.string.message_body_label)) }, minLines = 4, maxLines = 8,
                shape = MaterialTheme.shapes.large, supportingText = { Text(stringResource(R.string.forum_comment_length, state.draft.length, PrivateMessages.MAX_LENGTH)) })
            state.sendError?.let {
                Text(it, color = if (state.sendUnconfirmed) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error)
            }
            if (state.sending) LoadingState(stringResource(R.string.message_sending_reply), Modifier.fillMaxWidth())
            else if (state.checkingReply) LoadingState(stringResource(R.string.message_checking_send_status), Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppTextButton(stringResource(R.string.forum_comment_close), onClose, enabled = !state.sending)
                if (needsVerification) ExpressiveButton({ verifying = true }, Modifier.weight(1f).testTag("verify-message-access"),
                    enabled = !state.sending && !state.checkingReply) { Text(stringResource(R.string.mailbox_verify_access)) }
                else if (needsSignIn) ExpressiveButton(onSignIn, Modifier.weight(1f),
                    enabled = !state.sending && !state.checkingReply) { Text(stringResource(R.string.premium_sign_in_again)) }
                else if (state.sendUnconfirmed) ExpressiveButton(onCheck, Modifier.weight(1f).testTag("check-message-delivery"),
                    enabled = !state.sending && !state.checkingReply) { Text(stringResource(R.string.message_check_status)) }
                else ExpressiveButton(onSend, Modifier.weight(1f).testTag("send-message"),
                    enabled = !state.sending && !state.checkingReply && state.draft.isNotBlank() && state.draft.length <= PrivateMessages.MAX_LENGTH) { Text(stringResource(R.string.message_send_reply)) }
            }
            if (state.sendUnconfirmed && !state.sending)
                AppTextButton(stringResource(R.string.message_new_reply), onNew, modifier = Modifier.testTag("new-message-reply"))
            if (state.sendUnconfirmed && !state.sending && !state.checkingReply && !needsSignIn && !needsVerification)
                AppTextButton(stringResource(R.string.message_send_again_prompt), { confirmRetry = true }, modifier = Modifier.testTag("retry-message"))
            Text(stringResource(R.string.message_draft_hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}
