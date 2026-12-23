package com.fsck.k9.ui.workflow

import app.k9mail.legacy.mailstore.MessageDetailsAccessor
import app.k9mail.legacy.mailstore.MessageListRepository
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.mailstore.MessageColumns
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory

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
    /** The user chose this workflow for the email (it might not recognize the email by itself). */
    val assigned: Boolean = false,
) {
    val isOpen: Boolean get() = done == null

    fun run() = WorkflowRun(workflow.id, messageReference, senderName, senderEmail, subject)
}

/** Tasks and suggestions, as shown on the workflow screen. */
data class WorkflowOverview(
    val tasks: List<WorkflowTask>,
    val suggestions: List<WorkflowSuggestion>,
)

/**
 * Finds the emails in the inboxes that match a workflow, plus the emails the user assigned to one. Runs entirely on
 * the local message database: nothing is downloaded or sent anywhere.
 */
class WorkflowTaskFinder(
    private val accountManager: LegacyAccountManager,
    private val messageListRepository: MessageListRepository,
    private val store: WorkflowStore,
) {
    fun find(days: Int = DEFAULT_DAYS, now: Long = System.currentTimeMillis()): List<WorkflowTask> =
        scan(days, now, hasTemplates = true).tasks

    fun scan(days: Int = DEFAULT_DAYS, now: Long = System.currentTimeMillis(), hasTemplates: Boolean): WorkflowOverview {
        val workflows = store.all()
        if (workflows.isEmpty()) return WorkflowOverview(emptyList(), emptyList())
        val recognizing = workflows.filter { it.hasTrigger }
        val byId = workflows.associateBy { it.id }
        val done = store.done()
        val assignments = store.assignments().filter { it.workflowId in byId }
        val since = now - days * DAY_MILLIS

        val tasks = mutableListOf<WorkflowTask>()
        val unmatched = mutableListOf<MailCandidate>()

        for (account in accountManager.findAll()) {
            val accountName = account.name?.takeIf { it.isNotBlank() } ?: account.email
            val seen = mutableSetOf<String>()
            fun collect(message: MessageDetailsAccessor, inInbox: Boolean) {
                val from = message.fromAddresses.firstOrNull()
                val facts = MailFacts(
                    senderName = from?.personal.orEmpty(),
                    senderEmail = from?.address.orEmpty(),
                    subject = message.subject.orEmpty(),
                    hasAttachments = message.hasAttachments,
                )
                val reference = MessageReference(account.id, message.folderId, message.messageServerId)
                    .toIdentityString()
                if (!seen.add(reference)) return
                val assignedIds = assignments.filter { it.messageReference == reference }.map { it.workflowId }
                val matched = if (inInbox) WorkflowMatcher.matching(recognizing, facts).map { it.id } else emptyList()
                val ids = (matched + assignedIds).distinct()
                if (ids.isEmpty() && inInbox) {
                    unmatched += MailCandidate(
                        reference,
                        facts.senderName,
                        facts.senderEmail,
                        facts.subject,
                        message.messageDate,
                        message.hasAttachments,
                    )
                }
                ids.mapNotNull { byId[it] }.forEach { workflow ->
                    val entry = done.firstOrNull { it.messageReference == reference && it.workflowId == workflow.id }
                    // A reply that was sent counts as done for reply-only workflows.
                    val answered = workflow.outputs.isNotEmpty() &&
                        workflow.outputs.all { it.mode == SendMode.REPLY } && message.isAnswered
                    tasks += WorkflowTask(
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
                        assigned = workflow.id in assignedIds,
                    )
                }
            }

            account.inboxFolderId?.let { inbox ->
                query(
                    account,
                    "${MessageColumns.FOLDER_ID} = ? AND ${MessageColumns.DATE} > ?",
                    LegacyFolderIdFactory.toLegacyId(inbox),
                    since,
                )
                    .forEach { collect(it, inInbox = true) }
            }
            // Assigned emails outside the inbox or older than the time span.
            assignments
                .mapNotNull { MessageReference.parse(it.messageReference) }
                .filter { it.accountId == account.id && it.toIdentityString() !in seen }
                .distinct()
                .forEach { reference ->
                    query(
                        account,
                        "${MessageColumns.UID} = ? AND ${MessageColumns.FOLDER_ID} = ?",
                        reference.uid,
                        LegacyFolderIdFactory.toLegacyId(reference.folderId),
                    )
                        .forEach { collect(it, inInbox = false) }
                }
        }

        val sorted = tasks.sortedByDescending { it.date }
        val suggestions = WorkflowAdvisor.suggest(
            workflows = workflows,
            assignments = assignments,
            unmatched = unmatched,
            tasks = sorted,
            hasTemplates = hasTemplates,
            dismissed = store.dismissedSuggestions(),
        )
        return WorkflowOverview(sorted, suggestions)
    }

    private fun query(account: LegacyAccount, selection: String, vararg args: Any): List<MessageDetailsAccessor> =
        runCatching {
            messageListRepository.getMessages(
                accountId = account.id,
                selection = selection,
                selectionArgs = args.map { it.toString() }.toTypedArray(),
                sortOrder = "${MessageColumns.DATE} DESC",
            ) { message -> SnapshotAccessor(message) }
        }.getOrDefault(emptyList())

    /** The cursor behind a [MessageDetailsAccessor] moves on, so its values are copied. */
    private class SnapshotAccessor(source: MessageDetailsAccessor) : MessageDetailsAccessor {
        override val id = source.id
        override val messageServerId = source.messageServerId
        override val folderId = source.folderId
        override val fromAddresses = source.fromAddresses
        override val toAddresses = source.toAddresses
        override val ccAddresses = source.ccAddresses
        override val messageDate = source.messageDate
        override val internalDate = source.internalDate
        override val subject = source.subject
        override val preview = source.preview
        override val isRead = source.isRead
        override val isStarred = source.isStarred
        override val isAnswered = source.isAnswered
        override val isForwarded = source.isForwarded
        override val hasAttachments = source.hasAttachments
        override val threadRoot = source.threadRoot
        override val threadCount = source.threadCount
    }

    companion object {
        const val DEFAULT_DAYS = 60
        private const val DAY_MILLIS = 24L * 60 * 60 * 1000
    }
}
