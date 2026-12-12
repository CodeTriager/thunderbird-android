package com.fsck.k9.ui.workflow

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Parcelable
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.activity.MessageCompose
import com.fsck.k9.ui.R
import kotlinx.parcelize.Parcelize

/** A workflow started for one email; travels from the message view through the editor to the compose screen. */
@Parcelize
data class WorkflowRun(
    val workflowId: String,
    val messageReference: String,
    val senderName: String,
    val senderEmail: String,
    val subject: String,
) : Parcelable {
    fun context(attachmentNames: List<String> = emptyList()) =
        WorkflowContext(senderName, senderEmail, subject, attachmentNames)
}

/** A file to attach to a prepared email. */
data class WorkflowFile(val uri: Uri, val mimeType: String, val name: String)

object WorkflowLauncher {
    /**
     * Builds the compose intent for one [output] of a workflow.
     *
     * @param files the documents to attach (edited copies, and unedited ones the user chose to send).
     * @param replacedOriginals original attachments that must not be forwarded again, because [files] replaces them.
     */
    fun composeIntent(
        context: Context,
        run: WorkflowRun,
        output: WorkflowOutput,
        files: List<WorkflowFile>,
        replacedOriginals: List<Uri> = emptyList(),
    ): Intent {
        val fill = run.context(files.map { it.name })
        return Intent(context, MessageCompose::class.java).apply {
            when (output.mode) {
                SendMode.REPLY -> {
                    action = MessageCompose.ACTION_REPLY
                    putExtra(MessageCompose.EXTRA_MESSAGE_REFERENCE, run.messageReference)
                }
                SendMode.FORWARD -> {
                    action = MessageCompose.ACTION_FORWARD
                    putExtra(MessageCompose.EXTRA_MESSAGE_REFERENCE, run.messageReference)
                    putParcelableArrayListExtra(
                        MessageCompose.EXTRA_EXCLUDED_SOURCE_ATTACHMENTS,
                        ArrayList(replacedOriginals),
                    )
                }
                SendMode.NEW -> {
                    action = MessageCompose.ACTION_COMPOSE
                    val accountId = MessageReference.parse(run.messageReference)?.accountId
                    putExtra(MessageCompose.EXTRA_ACCOUNT, accountId?.toString())
                }
            }
            putParcelableArrayListExtra(MessageCompose.EXTRA_ADDITIONAL_ATTACHMENTS, ArrayList(files.map { it.uri }))
            putStringArrayListExtra(
                MessageCompose.EXTRA_ADDITIONAL_ATTACHMENT_TYPES,
                ArrayList(files.map { it.mimeType }),
            )
            putStringArrayListExtra(MessageCompose.EXTRA_PRESET_TO, ArrayList(output.to))
            putStringArrayListExtra(MessageCompose.EXTRA_PRESET_CC, ArrayList(output.cc))
            if (output.subject.isNotBlank()) {
                putExtra(MessageCompose.EXTRA_PRESET_SUBJECT, fill.fill(output.subject))
            }
            if (output.body.isNotBlank()) {
                putExtra(MessageCompose.EXTRA_PRESET_BODY, fill.fill(output.body))
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

/** Short description of a prepared email, e.g. "Antwort an Lisa Jugend" or "Neue E-Mail an buero@example.org". */
fun workflowOutputLabel(context: Context, output: WorkflowOutput, sender: String): String {
    val recipients = (output.to + output.cc).joinToString(", ")
    val nobody = context.getString(R.string.workflow_output_nobody)
    return when (output.mode) {
        SendMode.REPLY -> if (recipients.isEmpty()) {
            context.getString(R.string.workflow_output_reply, sender)
        } else {
            context.getString(R.string.workflow_output_reply_plus, sender, recipients)
        }
        SendMode.FORWARD -> context.getString(R.string.workflow_output_forward, recipients.ifEmpty { nobody })
        SendMode.NEW -> context.getString(R.string.workflow_output_new, recipients.ifEmpty { nobody })
    }
}
