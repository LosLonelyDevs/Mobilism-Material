package org.mobilism.material.ui

import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jsoup.Jsoup
import org.mobilism.material.data.FailureKind
import org.mobilism.material.data.PrivateMessages
import org.mobilism.material.designsystem.AppTextButton
import org.mobilism.material.designsystem.ExpressiveButton
import org.mobilism.material.designsystem.LoadingState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MailboxActionDialogs(state: MailboxActionState, actions: MailboxActions,
    refreshConversation: () -> Unit, signIn: () -> Unit) {
    if (!state.composing && state.deletion == null) return
    var verifying by remember { mutableStateOf(false) }
    var verified by remember(state.failure) { mutableStateOf(false) }
    if (verifying) MessageAccessVerification(onDismiss = { verifying = false },
        onContinue = { verifying = false; verified = true })
    val recoverAccess: @Composable () -> Unit = {
        when (state.failure) {
            FailureKind.Challenge -> if (!verified) AppTextButton(stringResource(R.string.mailbox_verify_access), { verifying = true })
            FailureKind.Credentials, FailureKind.Session -> AppTextButton(stringResource(R.string.premium_sign_in_again), signIn)
            else -> Unit
        }
    }
    state.deletion?.let { message ->
        AlertDialog(onDismissRequest = actions::close, title = { Text(stringResource(R.string.mailbox_delete_this_message)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(listOf(message.from, message.subject).filter(String::isNotBlank).joinToString(" · "),
                        style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(remember(message) { Jsoup.parse(message.contentHtml).text().ifBlank { message.preview } },
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    recoverAccess()
                    if (state.busy) LoadingState(stringResource(R.string.mailbox_deleting_message))
                }
            },
            confirmButton = {
                if (state.uncertainDelete) AppTextButton(stringResource(R.string.mailbox_refresh_conversation), { actions.close(); refreshConversation() })
                else AppTextButton(stringResource(R.string.forum_comment_delete), actions::confirmDelete, enabled = !state.busy)
            },
            dismissButton = { AppTextButton(stringResource(R.string.forum_comment_cancel), actions::close, enabled = !state.busy) })
        return
    }
    var confirmResend by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    if (confirmResend || confirmDiscard) AlertDialog(
        onDismissRequest = { confirmResend = false; confirmDiscard = false },
        title = { Text(if (confirmResend) stringResource(R.string.mailbox_send_this_message_again) else stringResource(R.string.mailbox_discard_this_draft)) },
        text = { Text(if (confirmResend) stringResource(R.string.mailbox_delete_warning) else stringResource(R.string.mailbox_your_draft_will_be_removed)) },
        confirmButton = { AppTextButton(if (confirmResend) stringResource(R.string.mailbox_send_again) else stringResource(R.string.forum_comment_discard), {
            if (confirmResend) actions.send(confirmedResend = true) else actions.discard()
            confirmResend = false
            confirmDiscard = false
        }) },
        dismissButton = { AppTextButton(stringResource(R.string.forum_comment_cancel), { confirmResend = false; confirmDiscard = false }) })
    val draft = state.draft
    val locked = state.busy || state.uncertainSend
    ModalBottomSheet(onDismissRequest = actions::close,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        sheetGesturesEnabled = !state.busy,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !state.busy,
            shouldDismissOnClickOutside = !state.busy)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppHeading(stringResource(R.string.notification_message_new), HeadingLevel.Page, style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(draft.recipient, { actions.edit(draft.copy(recipient = it)) },
                Modifier.fillMaxWidth().testTag("new-message-to"), singleLine = true, readOnly = locked,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                label = { Text(stringResource(R.string.mailbox_recipient_username)) }, shape = MaterialTheme.shapes.large)
            OutlinedTextField(draft.subject, { actions.edit(draft.copy(subject = it)) },
                Modifier.fillMaxWidth().testTag("new-message-subject"), singleLine = true, readOnly = locked,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                label = { Text(stringResource(R.string.mailbox_subject)) }, shape = MaterialTheme.shapes.large)
            OutlinedTextField(draft.body, { actions.edit(draft.copy(body = it)) },
                Modifier.fillMaxWidth().testTag("new-message-body"), minLines = 3, maxLines = 8, readOnly = locked,
                label = { Text(stringResource(R.string.message_body_label)) }, shape = MaterialTheme.shapes.large,
                supportingText = { Text(stringResource(R.string.forum_comment_length, draft.body.length, PrivateMessages.MAX_LENGTH)) })
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.uncertainSend) Text(stringResource(R.string.mailbox_delivery_unconfirmed))
            recoverAccess()
            if (state.busy) LoadingState(stringResource(R.string.mailbox_sending_message))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextButton(stringResource(R.string.forum_comment_close), actions::close, enabled = !state.busy)
                if (state.uncertainSend) ExpressiveButton(actions::viewSent, Modifier.weight(1f),
                    enabled = !state.busy) { Text(stringResource(R.string.mailbox_view_sent)) }
                else ExpressiveButton({ actions.send() }, Modifier.weight(1f).testTag("new-message-send"),
                    enabled = draft.ready && !state.busy) { Text(stringResource(R.string.mailbox_send_message)) }
            }
            if (state.uncertainSend) AppTextButton(stringResource(R.string.message_send_again_prompt), { confirmResend = true }, enabled = !state.busy)
            if (draft != NewMessageDraft()) AppTextButton(stringResource(R.string.mailbox_discard_draft), { confirmDiscard = true }, enabled = !state.busy)
        }
    }
}
