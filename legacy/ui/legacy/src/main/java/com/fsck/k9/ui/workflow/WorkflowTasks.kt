package com.fsck.k9.ui.workflow

import app.k9mail.legacy.mailstore.MessageListRepository
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.mailstore.MessageColumns
import net.thunderbird.core.android.account.LegacyAccountManager

/** An email a workflow applies to. */
data class WorkflowTask(
    val workflow: Workflow,
    val messageReference: String,
    val accountName: String,
    val senderName: String,
    val senderEmail: String,
    val subject: String,
    val date: Long,
    /** Emails of the workflow that were already prepared. */
    val preparedOutputs: List<String>,
    val done: WorkflowDone?,
) {
    val isOpen: Boolean get() = done == null

    fun run() = WorkflowRun(workflow.id, messageReference, senderName, senderEmail, subject)
}

/**
 * Finds the emails in the inboxes that match a workflow. Runs entirely on the local message database: nothing is
 * downloaded or sent anywhere.
 */
class WorkflowTaskFinder(
    private val accountManager: LegacyAccountManager,
    private val messageListRepository: MessageListRepository,
    private val store: WorkflowStore,
) {
    fun find(days: Int = DEFAULT_DAYS, now: Long = System.currentTimeMillis()): List<WorkflowTask> {
        val workflows = store.all().filter { it.hasTrigger }
        if (workflows.isEmpty()) return emptyList()
        val done = store.done()
        val since = now - days * DAY_MILLIS

        return accountManager.findAll().flatMap { account ->
            val inbox = account.inboxFolderId ?: return@flatMap emptyList()
            val accountName = account.name?.takeIf { it.isNotBlank() } ?: account.email
            runCatching {
                messageListRepository.getMessages(
                    accountId = account.id,
                    selection = "${MessageColumns.FOLDER_ID} = ? AND ${MessageColumns.DATE} > ?",
                    selectionArgs = arrayOf(inbox.toString(), since.toString()),
                    sortOrder = "${MessageColumns.DATE} DESC",
                ) { message ->
                    val from = message.fromAddresses.firstOrNull()
                    val facts = MailFacts(
                        senderName = from?.personal.orEmpty(),
                        senderEmail = from?.address.orEmpty(),
                        subject = message.subject.orEmpty(),
                        hasAttachments = message.hasAttachments,
                    )
                    val reference = MessageReference(account.id, message.folderId, message.messageServerId)
                        .toIdentityString()
                    WorkflowMatcher.matching(workflows, facts).map { workflow ->
                        val entry = done.firstOrNull { it.messageReference == reference && it.workflowId == workflow.id }
                        // A reply that was sent counts as done for reply-only workflows.
                        val answered = workflow.outputs.isNotEmpty() &&
                            workflow.outputs.all { it.mode == SendMode.REPLY } && message.isAnswered
                        WorkflowTask(
                            workflow = workflow,
                            messageReference = reference,
                            accountName = accountName,
                            senderName = facts.senderName,
                            senderEmail = facts.senderEmail,
                            subject = facts.subject,
                            date = message.messageDate,
                            preparedOutputs = entry?.preparedOutputs.orEmpty(),
                            done = entry?.takeIf { it.finished || it.dismissed }
                                ?: if (answered) WorkflowDone(reference, workflow.id, message.messageDate) else null,
                        )
                    }
                }.flatten()
            }.getOrDefault(emptyList())
        }.sortedByDescending { it.date }
    }

    companion object {
        const val DEFAULT_DAYS = 60
        private const val DAY_MILLIS = 24L * 60 * 60 * 1000
    }
}
