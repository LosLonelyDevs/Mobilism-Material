package org.mobilism.material.ui

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mobilism.material.R
import org.mobilism.material.data.*
import org.mobilism.material.settings.MessageReadHistory

@OptIn(ExperimentalCoroutinesApi::class)
class MessagesViewModelTest {
    private fun testModel(repo: MessagesRepository, username: String, saved: SavedStateHandle,
        now: () -> Long = System::currentTimeMillis, readHistory: MessageReadHistory = MessageReadHistory()
    ) = MessagesViewModel(repo, username, saved, { id ->
        when (id) {
            R.string.message_reply_sent -> "Reply sent"
            R.string.message_reply_unconfirmed -> "Delivery isn't confirmed yet. You can check again or write another reply."
            R.string.message_delivery_unavailable -> "Can't check delivery while disconnected. You can write another reply."
            else -> id.toString()
        }
    }, now, readHistory)

    private val dispatcher = StandardTestDispatcher()
    @Before fun setMain() = Dispatchers.setMain(dispatcher)
    @After fun resetMain() = Dispatchers.resetMain()

    @Test fun newMessageRestoresDraftAndRequiresConfirmationAfterAnUncertainSend() = runTest(dispatcher) {
        val repo = Repository()
        val saved = SavedStateHandle()
        val model = testModel(repo, "Reader", saved)
        val draft = NewMessageDraft("caseSensitiveUser", "Question", "Hello there")
        model.actions.compose()
        model.actions.edit(draft)
        model.actions.close()
        model.actions.compose()
        assertEquals(draft, model.actions.state.value.draft)
        model.actions.send()
        model.actions.send()
        repo.sendResult.completeExceptionally(java.io.IOException("Disconnected"))
        advanceUntilIdle()
        assertEquals(1, repo.newMessages.size)
        val restored = testModel(repo, "Reader", saved)
        assertTrue(restored.actions.state.value.uncertainSend)
        restored.actions.send()
        restored.actions.viewSent()
        advanceUntilIdle()
        assertEquals(1, repo.newMessages.size)
        assertEquals(MessageFolder.Sent, restored.state.value.folder)
        restored.actions.compose()
        repo.sendResult = CompletableDeferred(Unit)
        restored.actions.send(confirmedResend = true)
        advanceUntilIdle()
        assertEquals(List(2) { Triple(draft.recipient, draft.subject, draft.body) }, repo.newMessages)
        assertFalse(restored.actions.state.value.composing)
        assertEquals(NewMessageDraft(), restored.actions.state.value.draft)
        assertEquals(2, repo.pages.count { it == MessageFolder.Sent to 1 })
    }

    @Test fun deletionUsesTheSelectedMessageAndNeedsAFreshReadAfterTimeout() = runTest(dispatcher) {
        val sibling = incoming.copy(messageId = 44)
        val repo = Repository().apply { inboxItems = listOf(incoming, sibling) }
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.openMessage(incoming)
        advanceUntilIdle()
        model.actions.selectForDeletion(incoming)
        model.actions.close()
        assertTrue(repo.deletions.isEmpty())
        model.actions.selectForDeletion(incoming)
        model.actions.confirmDelete()
        model.actions.confirmDelete()
        repo.sendResult.completeExceptionally(java.io.IOException("Disconnected"))
        advanceUntilIdle()
        model.actions.close()
        model.actions.selectForDeletion(incoming)
        model.actions.confirmDelete()
        advanceUntilIdle()
        assertTrue(model.actions.state.value.uncertainDelete)
        assertEquals(listOf(42L), repo.deletions)
        model.actions.close()
        model.loadConversation()
        advanceUntilIdle()
        model.actions.selectForDeletion(incoming)
        repo.sendResult = CompletableDeferred(Unit)
        model.actions.confirmDelete()
        advanceUntilIdle()
        assertEquals(listOf(42L, 42L), repo.deletions)
        assertEquals(listOf(43L), model.state.value.conversation.map { it.messageId })
        assertEquals(43L, model.state.value.messageId)
        assertEquals(listOf(44L), model.state.value.mailbox.items.map { it.messageId })
    }

    @Test fun threadGroupingAcrossPagesDoesNotStopPaginationOrLoseUnreadReplies() = runTest(dispatcher) {
        val newest = incoming.copy(messageId = 45, publishedAt = 300, read = true)
        val repo = Repository().apply {
            inboxPages[1] = listOf(newest)
            inboxPages[2] = listOf(incoming, incoming.copy(messageId = 44, publishedAt = 200))
            inboxPages[3] = listOf(incoming.copy(id = 11, messageId = 50))
        }
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.loadMailbox()
        advanceUntilIdle()
        val thread = model.state.value.mailbox.threads.single()
        assertEquals(newest, thread.latest)
        assertEquals(setOf(42L, 44L), thread.unreadIds.toSet())
        assertTrue(model.state.value.mailbox.canLoadMore)
        model.loadMailbox()
        advanceUntilIdle()
        assertEquals(listOf(10L, 11L), model.state.value.mailbox.threads.map { it.id })
        model.openMessage(thread.latest)
        advanceUntilIdle()
        assertEquals(10L, model.state.value.conversationId)
        assertEquals(45L, model.state.value.messageId)
        model.closeConversation()
        model.loadMailbox(refresh = true)
        advanceUntilIdle()
        assertEquals(listOf(newest), model.state.value.mailbox.threads.map { it.latest })
    }

    @Test fun threadStaysUnreadUntilEveryReadIsConfirmedAndCanRetryFailures() = runTest(dispatcher) {
        val repo = Repository().apply { inboxPages[1] = listOf(incoming, incoming.copy(messageId = 44)) }
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.state.value.mailbox.threads.single().unreadIds.forEach(model::markRead)
        runCurrent()
        assertEquals(setOf(42L, 44L), model.state.value.mailbox.threads.single().unreadIds.toSet())
        repo.readResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Offline"))
        advanceUntilIdle()
        assertEquals(2, model.state.value.mailbox.threads.single().unreadIds.size)
        repo.readResult = CompletableDeferred(Unit)
        model.markRead(42)
        advanceUntilIdle()
        assertEquals(listOf(44L), model.state.value.mailbox.threads.single().unreadIds)
        model.markRead(44)
        advanceUntilIdle()
        assertTrue(model.state.value.mailbox.threads.single().unreadIds.isEmpty())
        model.loadMailbox(refresh = true)
        advanceUntilIdle()
        assertTrue(model.state.value.mailbox.threads.single().unreadIds.isEmpty())
    }

    @Test fun tabsKeepIndependentPagesAndStopRepeatedResults() = runTest(dispatcher) {
        val repo = Repository()
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.selectFolder(MessageFolder.Sent)
        advanceUntilIdle()
        assertEquals("Reader", model.state.value.mailbox.items.single().from)
        model.selectFolder(MessageFolder.Inbox)
        model.loadMailbox()
        advanceUntilIdle()
        assertEquals(listOf(MessageFolder.Inbox to 1, MessageFolder.Sent to 1, MessageFolder.Inbox to 2), repo.pages)
        assertFalse(model.state.value.mailbox.canLoadMore)
        model.loadMailbox()
        advanceUntilIdle()
        assertEquals(3, repo.pages.size)
    }

    @Test fun failedRefreshKeepsRowsAndRetriesPageOneEvenAfterPaginationEnds() = runTest(dispatcher) {
        val repo = Repository()
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.loadMailbox()
        advanceUntilIdle()
        assertFalse(model.state.value.mailbox.canLoadMore)
        repo.mailboxError = ApiFailure(FailureKind.Connection, "Offline")
        model.loadMailbox(refresh = true)
        advanceUntilIdle()
        assertTrue(model.state.value.mailbox.refreshFailed)
        assertEquals(1, model.state.value.mailbox.items.size)
        repo.mailboxError = null
        model.loadMailbox(refresh = true)
        advanceUntilIdle()
        assertEquals(1, model.state.value.mailbox.page)
        assertFalse(model.state.value.mailbox.refreshFailed)
        assertNull(model.state.value.mailbox.error)
    }

    @Test fun openingMarksIncomingMessagesLocallyAndSendsServerReceipt() = runTest(dispatcher) {
        val repo = Repository()
        val model = testModel(repo, "reader", SavedStateHandle())
        advanceUntilIdle()
        model.openMessage(incoming)
        runCurrent()
        assertEquals(listOf(42L), repo.reads)
        assertTrue(model.state.value.mailbox.items.single().read)
        assertTrue(model.state.value.conversation.first().read)
        assertFalse(model.state.value.conversation.last().read)
        assertTrue(42L in model.state.value.marking)
        repo.readResult.complete(Unit)
        advanceUntilIdle()
        assertTrue(model.state.value.mailbox.items.single().read)
        assertTrue(model.state.value.conversation.first().read)
        model.closeConversation()
        model.loadMailbox(refresh = true)
        advanceUntilIdle()
        assertTrue(model.state.value.mailbox.items.single().read)
    }

    @Test fun failedReadKeepsUnreadAndOffersRetry() = runTest(dispatcher) {
        val repo = Repository()
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.markRead(42)
        repo.readResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Offline"))
        advanceUntilIdle()
        assertFalse(model.state.value.mailbox.items.single().read)
        assertNotNull(model.state.value.readError)
        assertTrue(model.state.value.marking.isEmpty())
        repo.readResult = CompletableDeferred(Unit)
        model.markRead(42)
        advanceUntilIdle()
        assertTrue(model.state.value.mailbox.items.single().read)
        assertNull(model.state.value.readError)
    }

    @Test fun refreshClearsOldReadErrorWhenServerAlreadyMarkedMessageRead() = runTest(dispatcher) {
        val repo = Repository().apply {
            readResult.completeExceptionally(ApiFailure(FailureKind.InvalidResponse, "Missing acknowledgement"))
        }
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.openMessage(incoming)
        advanceUntilIdle()
        assertNotNull(model.state.value.readError)
        repo.conversationItems = repo.conversationItems.map { it.copy(read = true) }
        model.loadConversation()
        advanceUntilIdle()
        assertNull(model.state.value.readError)
        assertTrue(model.state.value.mailbox.items.single().read)
        assertEquals(listOf(42L), repo.reads)
    }

    @Test fun missingReadAcknowledgementIsVerifiedWithoutRepeatingTheWrite() = runTest(dispatcher) {
        val repo = Repository()
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.openMessage(incoming)
        runCurrent()
        repo.conversationItems = repo.conversationItems.map { it.copy(read = true) }
        repo.readResult.completeExceptionally(ApiFailure(FailureKind.InvalidResponse, "Missing acknowledgement"))
        advanceUntilIdle()
        assertNull(model.state.value.readError)
        assertTrue(model.state.value.mailbox.items.single().read)
        assertTrue(model.state.value.conversation.first().read)
        assertEquals(listOf(42L), repo.reads)
        assertEquals(listOf(10L, 10L), repo.conversationCalls)
    }

    @Test fun anotherReadMessageDoesNotConfirmTheFailedRead() = runTest(dispatcher) {
        val repo = Repository().apply {
            conversationItems = conversationItems.map { if (it.id == 43L) it.copy(read = true) else it }
            readResult.completeExceptionally(ApiFailure(FailureKind.InvalidResponse, "Missing acknowledgement"))
        }
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.markRead(42)
        advanceUntilIdle()
        assertNotNull(model.state.value.readError)
        assertFalse(model.state.value.mailbox.items.single().read)
    }

    @Test fun viewedMessageStaysReadAfterReceiptFailureRefreshAndAppRecreation() = runTest(dispatcher) {
        var storedIds = emptySet<Long>()
        fun history() = MessageReadHistory(load = { storedIds }, save = { storedIds = it })
        val repo = Repository().apply {
            readResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Offline"))
        }
        val model = testModel(repo, "Reader", SavedStateHandle(), readHistory = history())
        advanceUntilIdle()
        model.openMessage(incoming)
        advanceUntilIdle()
        assertEquals(setOf(42L), storedIds)
        assertEquals(listOf(42L), repo.reads)
        assertTrue(model.state.value.mailbox.items.single().read)
        model.closeConversation()
        model.loadMailbox(refresh = true)
        advanceUntilIdle()
        assertTrue(model.state.value.mailbox.items.single().read)
        val restored = testModel(repo, "Reader", SavedStateHandle(), readHistory = history())
        advanceUntilIdle()
        assertTrue(restored.state.value.mailbox.items.single().read)
        repo.readResult = CompletableDeferred(Unit)
        restored.openMessage(incoming)
        advanceUntilIdle()
        assertEquals(listOf(42L, 42L), repo.reads)
        assertNull(restored.state.value.readError)
    }

    @Test fun failedConversationDoesNotClearUnreadBadge() = runTest(dispatcher) {
        val history = MessageReadHistory()
        val repo = Repository().apply { conversationError = ApiFailure(FailureKind.Connection, "Offline") }
        val model = testModel(repo, "Reader", SavedStateHandle(), readHistory = history)
        advanceUntilIdle()
        model.openMessage(incoming)
        advanceUntilIdle()
        assertFalse(model.state.value.mailbox.items.single().read)
        assertFalse(42L in history)
        assertTrue(repo.reads.isEmpty())
    }

    @Test fun newReplyInReadConversationStillShowsUnread() = runTest(dispatcher) {
        val history = MessageReadHistory().apply { remember(listOf(42L)) }
        val repo = Repository().apply { inboxItems = listOf(incoming.copy(messageId = 44, publishedAt = 2)) }
        val model = testModel(repo, "Reader", SavedStateHandle(), readHistory = history)
        advanceUntilIdle()
        assertFalse(model.state.value.mailbox.items.single().read)
        assertEquals(44L, model.state.value.mailbox.items.single().messageId)
    }

    @Test fun incomingReadHistoryDoesNotChangeRecipientsReadStateInSentFolder() = runTest(dispatcher) {
        val history = MessageReadHistory().apply { remember(listOf(42L)) }
        val repo = Repository().apply { sentItems = listOf(outgoing.copy(messageId = 42)) }
        val model = testModel(repo, "Reader", SavedStateHandle(), readHistory = history)
        advanceUntilIdle()
        assertTrue(model.state.value.mailbox.items.single().read)
        model.selectFolder(MessageFolder.Sent)
        advanceUntilIdle()
        assertFalse(model.state.value.mailbox.items.single().read)
    }

    @Test fun overlappingMailboxPageUsesUpdatedReadState() = runTest(dispatcher) {
        val repo = Repository()
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        assertFalse(model.state.value.mailbox.items.single().read)
        repo.inboxItems = listOf(incoming.copy(read = true, preview = "Updated preview"))
        model.loadMailbox()
        advanceUntilIdle()
        assertTrue(model.state.value.mailbox.items.single().read)
        assertEquals("Updated preview", model.state.value.mailbox.items.single().preview)
        assertFalse(model.state.value.mailbox.canLoadMore)
    }

    @Test fun lateReadFailureCannotLeakIntoAnotherConversation() = runTest(dispatcher) {
        val repo = Repository().apply { otherConversations[20L] = listOf(outgoing.copy(id = 50)) }
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.openMessage(incoming)
        runCurrent()
        model.openMessage(outgoing.copy(id = 20))
        runCurrent()
        repo.readResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Offline"))
        advanceUntilIdle()
        assertEquals(20L, model.state.value.conversationId)
        assertNull(model.state.value.readError)
    }

    @Test fun lateReadFailureCannotReturnAfterRefreshConfirmsRead() = runTest(dispatcher) {
        val repo = Repository()
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.openMessage(incoming)
        runCurrent()
        repo.conversationItems = repo.conversationItems.map { it.copy(read = true) }
        model.loadConversation()
        runCurrent()
        repo.readResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Offline"))
        advanceUntilIdle()
        assertNull(model.state.value.readError)
        assertTrue(model.state.value.conversation.first().read)
    }

    @Test fun replyUsesSelectedMessageAndCannotDoubleSendOrLoseDraftOnFailure() = runTest(dispatcher) {
        val repo = Repository().apply { readResult.complete(Unit) }
        val saved = SavedStateHandle()
        val model = testModel(repo, "Reader", saved)
        advanceUntilIdle()
        model.openMessage(incoming)
        advanceUntilIdle()
        model.openReply()
        model.editReply("  Thanks & hello  ")
        model.sendReply()
        model.sendReply()
        model.closeConversation()
        runCurrent()
        assertEquals(10L, model.state.value.conversationId)
        assertEquals(listOf(42L to "Thanks & hello"), repo.posts)
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "timeout"))
        advanceUntilIdle()
        assertEquals("  Thanks & hello  ", model.state.value.draft)
        assertTrue(model.state.value.sendUnconfirmed)
        assertEquals("Delivery isn't confirmed yet. You can check again or write another reply.", model.state.value.sendError)
        model.sendReply()
        model.editReply("Changed")
        advanceUntilIdle()
        assertEquals("  Thanks & hello  ", model.state.value.draft)
        model.closeReply()
        model.openReply()
        advanceUntilIdle()
        assertEquals(1, repo.posts.size)
        val restored = testModel(repo, "Reader", saved)
        advanceUntilIdle()
        assertEquals(model.state.value.draft, restored.state.value.draft)
        assertNotNull(restored.state.value.sendError)
    }

    @Test fun confirmedSendClearsDraftEvenIfReloadFails() = runTest(dispatcher) {
        val repo = Repository().apply { readResult.complete(Unit) }
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.openMessage(incoming)
        advanceUntilIdle()
        model.editReply("Accepted")
        model.sendReply()
        runCurrent()
        repo.conversationError = ApiFailure(FailureKind.Connection, "Offline")
        repo.sendResult.complete(Unit)
        advanceUntilIdle()
        assertEquals("Reply sent", model.state.value.notice)
        assertEquals("", model.state.value.draft)
        assertNotNull(model.state.value.error)
        model.sendReply()
        advanceUntilIdle()
        assertEquals(1, repo.posts.size)
    }

    @Test fun cancelledConversationCannotReopenAfterBack() = runTest(dispatcher) {
        val repo = Repository().apply { pendingConversation = CompletableDeferred() }
        val model = testModel(repo, "Reader", SavedStateHandle())
        advanceUntilIdle()
        model.openMessage(incoming)
        runCurrent()
        model.closeConversation()
        repo.pendingConversation!!.complete(listOf(incoming))
        advanceUntilIdle()
        assertNull(model.state.value.conversationId)
        assertTrue(model.state.value.conversation.isEmpty())
        assertTrue(repo.reads.isEmpty())
    }

    @Test fun missingAcknowledgementIsRecoveredFromConversationWithoutAnotherPost() = runTest(dispatcher) {
        val repo = Repository()
        val saved = SavedStateHandle()
        val model = ready(repo, saved)
        model.sendReply()
        runCurrent()
        repo.conversationItems += delivered
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.InvalidResponse, "Unknown response", 200))
        advanceUntilIdle()
        assertEquals("Reply sent", model.state.value.notice)
        assertEquals("", model.state.value.draft)
        assertFalse(model.state.value.replying)
        assertFalse(model.state.value.sendUnconfirmed)
        assertEquals(1, repo.posts.size)
        assertTrue(saved.keys().none { it.startsWith("message-pending-") || it.startsWith("message-draft-") })
    }

    @Test fun newSentEntryRequiresFullBodyButNotOriginalThreadHistory() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.sentItems = listOf(delivered.copy(id = 99, contentHtml = "", preview = "Thanks & hello"))
        repo.otherConversations[99] = listOf(delivered.copy(contentHtml = "Thanks & hello, with more text"))
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        assertTrue(model.state.value.sendUnconfirmed)
        repo.otherConversations[99] = listOf(delivered)
        model.checkReplyDelivery()
        advanceUntilIdle()
        assertEquals("Reply sent", model.state.value.notice)
        assertEquals(1, repo.posts.size)
        assertTrue(99L in repo.conversationCalls)
    }

    @Test fun automaticCheckConfirmsNewSentReplyWithIndependentConversationId() = runTest(dispatcher) {
        val repo = Repository()
        val saved = SavedStateHandle()
        val model = ready(repo, saved)
        model.sendReply()
        runCurrent()
        repo.sentItems = listOf(delivered.copy(id = 99, contentHtml = ""))
        repo.otherConversations[99] = listOf(delivered)
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.InvalidResponse, "Missing acknowledgement"))
        advanceUntilIdle()
        assertEquals("Reply sent", model.state.value.notice)
        assertFalse(model.state.value.replying)
        assertFalse(model.state.value.sendUnconfirmed)
        assertEquals("", model.state.value.draft)
        assertEquals(1, repo.posts.size)
        assertTrue(saved.keys().none { it.startsWith("message-pending-") })
    }

    @Test fun existingSentReplyCannotConfirmNewSendEvenWhenConversationIsStale() = runTest(dispatcher) {
        val repo = Repository().apply { sentItems = listOf(delivered.copy(id = 10)) }
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.InvalidResponse, "Missing acknowledgement"))
        advanceUntilIdle()
        assertTrue(model.state.value.sendUnconfirmed)
        assertEquals("Thanks & hello", model.state.value.draft)
        assertEquals(1, repo.posts.size)
    }

    @Test fun missingSentBaselineStillRequiresOriginalThreadEvidence() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        repo.mailboxError = ApiFailure(FailureKind.Connection, "Offline")
        model.sendReply()
        runCurrent()
        repo.mailboxError = null
        repo.sentItems = listOf(delivered.copy(id = 99, contentHtml = ""))
        repo.otherConversations[99] = listOf(delivered)
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        assertTrue(model.state.value.sendUnconfirmed)
        repo.otherConversations[99] = listOf(incoming.copy(id = 42), delivered)
        model.checkReplyDelivery()
        advanceUntilIdle()
        assertEquals("Reply sent", model.state.value.notice)
    }

    @Test fun anotherMessageInSentThreadCannotStandInForCandidate() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.sentItems = listOf(delivered.copy(id = 99, messageId = 45, contentHtml = ""))
        repo.otherConversations[99] = listOf(delivered, delivered.copy(id = 45, messageId = 45, contentHtml = "Other text"))
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        assertTrue(model.state.value.sendUnconfirmed)
        assertEquals("Thanks & hello", model.state.value.draft)
    }

    @Test fun retryChecksSentBeforePostingAgain() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        repo.sentItems = listOf(delivered.copy(id = 99, contentHtml = ""))
        repo.otherConversations[99] = listOf(delivered)
        model.retryReply()
        advanceUntilIdle()
        assertEquals("Reply sent", model.state.value.notice)
        assertEquals(1, repo.posts.size)
    }

    @Test fun sentBaselineSurvivesRestorationAndConfirmsDelayedDelivery() = runTest(dispatcher) {
        val repo = Repository()
        val saved = SavedStateHandle()
        val model = ready(repo, saved)
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        val snapshot = SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) })
        repo.sentItems = listOf(delivered.copy(id = 99, contentHtml = ""))
        repo.otherConversations[99] = listOf(delivered)
        val restored = testModel(repo, "Reader", snapshot)
        advanceUntilIdle()
        assertEquals("Reply sent", restored.state.value.notice)
        assertEquals("", restored.state.value.draft)
        assertEquals(1, repo.posts.size)
    }

    @Test fun identicalOlderReplyCannotConfirmANewAttempt() = runTest(dispatcher) {
        val repo = Repository().apply { conversationItems += delivered }
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        assertTrue(model.state.value.sendUnconfirmed)
        assertEquals("Thanks & hello", model.state.value.draft)
        assertNull(model.state.value.notice)
    }

    @Test fun retryFindsLateDeliveryBeforePostingAgain() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        repo.conversationItems += delivered
        model.retryReply()
        advanceUntilIdle()
        assertEquals(1, repo.posts.size)
        assertEquals("Reply sent", model.state.value.notice)
    }

    @Test fun explicitRetryCanSendButNormalSendCannotReplayUnconfirmedReply() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Server, "Request timeout", 408))
        advanceUntilIdle()
        model.sendReply()
        advanceUntilIdle()
        assertEquals(1, repo.posts.size)
        repo.sendResult = CompletableDeferred(Unit)
        model.retryReply()
        model.retryReply()
        advanceUntilIdle()
        assertEquals(2, repo.posts.size)
        assertEquals("Reply sent", model.state.value.notice)
    }

    @Test fun offlineDeliveryCheckKeepsDraftAndManualCheckRecovers() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.conversationError = ApiFailure(FailureKind.Connection, "Offline")
        repo.mailboxError = repo.conversationError
        repo.sendResult.completeExceptionally(repo.conversationError!!)
        advanceUntilIdle()
        assertEquals("Can't check delivery while disconnected. You can write another reply.", model.state.value.sendError)
        assertEquals("Thanks & hello", model.state.value.draft)
        repo.conversationError = null
        repo.mailboxError = null
        repo.conversationItems += delivered
        model.checkReplyDelivery()
        advanceUntilIdle()
        assertEquals("Reply sent", model.state.value.notice)
        assertEquals(1, repo.posts.size)
    }

    @Test fun restoredPendingReplyChecksDeliveryWithoutSendingAgain() = runTest(dispatcher) {
        val repo = Repository()
        val saved = SavedStateHandle()
        val model = ready(repo, saved)
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        val snapshot = SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) })
        repo.conversationItems += delivered
        val restored = testModel(repo, "Reader", snapshot)
        advanceUntilIdle()
        assertEquals("Reply sent", restored.state.value.notice)
        assertEquals("", restored.state.value.draft)
        assertEquals(1, repo.posts.size)
    }

    @Test fun leavingConversationCancelsDeliveryCheckAndCannotClearAnotherDraft() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.pendingConversation = CompletableDeferred()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        runCurrent()
        assertTrue(model.state.value.checkingReply)
        model.closeConversation()
        repo.pendingConversation!!.complete(listOf(incoming, delivered))
        repo.pendingConversation = null
        val other = incoming.copy(id = 11, messageId = 50)
        model.openMessage(other)
        advanceUntilIdle()
        model.editReply("Another draft")
        advanceUntilIdle()
        assertEquals(11L, model.state.value.conversationId)
        assertEquals("Another draft", model.state.value.draft)
        assertNull(model.state.value.notice)
        assertFalse(model.state.value.checkingReply)
    }

    @Test fun definiteServerRejectionKeepsDraftEditableWithoutDeliveryChecks() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        val reads = repo.conversationCalls.size
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Server, "Recipient unavailable", 200))
        advanceUntilIdle()
        assertFalse(model.state.value.sendUnconfirmed)
        assertFalse(model.state.value.checkingReply)
        assertNotNull(model.state.value.sendError)
        assertEquals(reads, repo.conversationCalls.size)
        model.editReply("Revised")
        assertEquals("Revised", model.state.value.draft)
    }

    @Test fun stalledReadBackTimesOutAndLeavesManualRecoveryAvailable() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.pendingConversation = CompletableDeferred()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        runCurrent()
        assertTrue(model.state.value.checkingReply)
        model.retryReply()
        advanceUntilIdle()
        assertFalse(model.state.value.checkingReply)
        assertTrue(model.state.value.sendUnconfirmed)
        assertEquals("Thanks & hello", model.state.value.draft)
        assertEquals(1, repo.posts.size)
    }

    @Test fun deliveryCheckStartsWithoutAnIdleUnconfirmedFrame() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        val states = mutableListOf<MessagesState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.toList(states) }
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        assertTrue(states.filter { it.sendUnconfirmed && !it.sending }
            .all { it.checkingReply || it.sendError != null })
    }

    @Test fun reopeningSameConversationDoesNotCancelItsNewDeliveryState() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        runCurrent()
        assertTrue(model.state.value.checkingReply)
        model.closeConversation()
        model.openMessage(incoming)
        runCurrent()
        assertTrue(model.state.value.checkingReply)
        repo.conversationItems += delivered
        advanceUntilIdle()
        assertEquals("Reply sent", model.state.value.notice)
        assertEquals(1, repo.posts.size)
    }

    @Test fun newReplyReleasesUnconfirmedDraftAndDoesNotResendIt() = runTest(dispatcher) {
        val repo = Repository()
        val saved = SavedStateHandle()
        val model = ready(repo, saved)
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        model.newReply()
        assertTrue(model.state.value.replying)
        assertFalse(model.state.value.sendUnconfirmed)
        assertEquals("", model.state.value.draft)
        assertNull(model.state.value.notice)
        assertTrue(saved.keys().none { it.startsWith("message-pending-") || it.startsWith("message-draft-") })
        model.editReply("A different reply")
        assertEquals(1, repo.posts.size)
        val restored = testModel(repo, "Reader", saved)
        advanceUntilIdle()
        assertEquals("A different reply", restored.state.value.draft)
        assertFalse(restored.state.value.sendUnconfirmed)
        repo.sendResult = CompletableDeferred(Unit)
        model.sendReply()
        advanceUntilIdle()
        assertEquals(listOf(42L to "Thanks & hello", 42L to "A different reply"), repo.posts)
    }

    @Test fun startingNewReplyCancelsOldCheckWithoutClearingNewDraft() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        val oldRead = CompletableDeferred<List<PrivateMessage>>()
        repo.pendingConversation = oldRead
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        runCurrent()
        assertTrue(model.state.value.checkingReply)
        model.newReply()
        model.editReply("Next reply")
        oldRead.complete(listOf(incoming, delivered))
        advanceUntilIdle()
        assertEquals("Next reply", model.state.value.draft)
        assertFalse(model.state.value.checkingReply)
        assertFalse(model.state.value.sendUnconfirmed)
        assertNull(model.state.value.notice)
        assertEquals(1, repo.posts.size)
    }

    @Test fun refreshedVisibleReplyConfirmsWhileOlderCheckIsStillWaiting() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.pendingConversation = CompletableDeferred()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.InvalidResponse, "Missing acknowledgement"))
        runCurrent()
        assertTrue(model.state.value.checkingReply)
        repo.pendingConversation = null
        repo.conversationItems += delivered.copy(subject = "", to = "", messageId = 41)
        model.loadConversation()
        advanceUntilIdle()
        assertFalse(model.state.value.sendUnconfirmed)
        assertFalse(model.state.value.checkingReply)
        assertEquals("Reply sent", model.state.value.notice)
        assertEquals("", model.state.value.draft)
        model.openReply()
        model.editReply("Another reply")
        assertEquals("Another reply", model.state.value.draft)
        assertEquals(1, repo.posts.size)
    }

    @Test fun blockedAccessBeforeSendPreservesDraftAndVerificationOnlyReads() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        repo.conversationError = ApiFailure(FailureKind.Challenge, "Browser check", 403)
        model.sendReply()
        advanceUntilIdle()
        assertTrue(repo.posts.isEmpty())
        assertFalse(model.state.value.sendUnconfirmed)
        assertEquals(FailureKind.Challenge, model.state.value.sendFailure)
        assertEquals("Thanks & hello", model.state.value.draft)
        repo.conversationError = null
        model.checkReplyDelivery()
        advanceUntilIdle()
        assertNull(model.state.value.sendFailure)
        assertNull(model.state.value.sendError)
        assertEquals("Thanks & hello", model.state.value.draft)
        assertTrue(repo.posts.isEmpty())
        repo.sendResult.complete(Unit)
        model.sendReply()
        advanceUntilIdle()
        assertEquals(1, repo.posts.size)
    }

    @Test fun blockedDeliveryCheckSurfacesVerificationAndRecoversWithoutResend() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.conversationError = ApiFailure(FailureKind.Challenge, "Browser check", 403)
        repo.mailboxError = repo.conversationError
        val reads = repo.conversationCalls.size
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.InvalidResponse, "Missing acknowledgement"))
        advanceUntilIdle()
        assertEquals(reads + 1, repo.conversationCalls.size)
        assertEquals(FailureKind.Challenge, model.state.value.sendFailure)
        assertTrue(model.state.value.sendUnconfirmed)
        assertFalse(model.state.value.checkingReply)
        repo.conversationError = null
        repo.mailboxError = null
        repo.conversationItems += delivered
        model.checkReplyDelivery()
        advanceUntilIdle()
        assertEquals("Reply sent", model.state.value.notice)
        assertNull(model.state.value.sendFailure)
        assertEquals(1, repo.posts.size)
    }

    @Test fun retryWithExpiredSessionKeepsPendingAttemptAndDoesNotPost() = runTest(dispatcher) {
        val repo = Repository()
        val saved = SavedStateHandle()
        val model = ready(repo, saved)
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        repo.conversationError = ApiFailure(FailureKind.Session, "Expired", 401)
        repo.mailboxError = repo.conversationError
        model.retryReply()
        advanceUntilIdle()
        assertEquals(FailureKind.Session, model.state.value.sendFailure)
        assertTrue(model.state.value.sendUnconfirmed)
        assertEquals(true, saved.get<Boolean>("message-pending-42"))
        assertEquals(1, repo.posts.size)
    }

    @Test fun retryDoesNotPostWhenReadingSentCandidateNeedsVerification() = runTest(dispatcher) {
        val repo = Repository()
        val model = ready(repo)
        model.sendReply()
        runCurrent()
        repo.sendResult.completeExceptionally(ApiFailure(FailureKind.Connection, "Timeout"))
        advanceUntilIdle()
        repo.sentItems = listOf(delivered.copy(id = 99, contentHtml = ""))
        repo.conversationErrors[99] = ApiFailure(FailureKind.Challenge, "Browser check", 403)
        model.retryReply()
        advanceUntilIdle()
        assertEquals(1, repo.posts.size)
        assertEquals(FailureKind.Challenge, model.state.value.sendFailure)
        assertTrue(model.state.value.sendUnconfirmed)
        assertFalse(model.state.value.checkingReply)
    }

    private fun TestScope.ready(repo: Repository, saved: SavedStateHandle = SavedStateHandle()): MessagesViewModel {
        repo.readResult.complete(Unit)
        val model = testModel(repo, "Reader", saved, now = { 1_700_000_100_000 })
        advanceUntilIdle()
        model.openMessage(incoming)
        advanceUntilIdle()
        model.openReply()
        model.editReply("Thanks & hello")
        return model
    }

    private class Repository : MessagesRepository {
        val pages = mutableListOf<Pair<MessageFolder, Int>>()
        val reads = mutableListOf<Long>()
        val posts = mutableListOf<Pair<Long, String>>()
        val newMessages = mutableListOf<Triple<String, String, String>>()
        val deletions = mutableListOf<Long>()
        override suspend fun sendMessage(recipient: String, subject: String, body: String) {
            newMessages += Triple(recipient, subject, body)
            sendResult.await()
        }
        override suspend fun deleteMessage(messageId: Long) {
            deletions += messageId
            sendResult.await()
        }
        var readResult = CompletableDeferred<Unit>()
        var sendResult = CompletableDeferred<Unit>()
        var conversationItems = listOf(incoming.copy(id = 42), outgoing.copy(id = 43))
        var inboxItems = listOf(incoming)
        var sentItems = listOf(outgoing)
        val inboxPages = mutableMapOf<Int, List<PrivateMessage>>()
        val otherConversations = mutableMapOf<Long, List<PrivateMessage>>()
        val conversationErrors = mutableMapOf<Long, Exception>()
        val conversationCalls = mutableListOf<Long>()
        var conversationError: Exception? = null
        var mailboxError: Exception? = null
        var pendingConversation: CompletableDeferred<List<PrivateMessage>>? = null
        override suspend fun messages(folder: MessageFolder, page: Int, fresh: Boolean): MessagePage {
            pages += folder to page
            mailboxError?.let { throw it }
            return MessagePage(if (folder == MessageFolder.Inbox) inboxPages[page] ?: inboxItems else sentItems, true)
        }
        override suspend fun conversation(id: Long): List<PrivateMessage> {
            conversationCalls += id
            conversationError?.let { throw it }
            conversationErrors[id]?.let { throw it }
            return pendingConversation?.await() ?: otherConversations[id] ?: conversationItems
        }
        override suspend fun markMessageRead(id: Long) { reads += id; readResult.await() }
        override suspend fun replyToMessage(message: PrivateMessage, text: String) { posts += message.messageId to text; sendResult.await() }
    }

    companion object {
        private val incoming = PrivateMessage(10, 42, "Question", "Author", "Reader", "Hello", "Hello", 1, false)
        private val outgoing = incoming.copy(messageId = 43, from = "Reader", to = "Author", read = false)
        private val delivered = outgoing.copy(id = 44, messageId = 44, subject = "Re: Question",
            contentHtml = "<p>Thanks &amp; hello</p>", publishedAt = 1_700_000_100, read = true)
    }
}
