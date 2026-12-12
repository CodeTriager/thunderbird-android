package com.fsck.k9.ui.workflow

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * A recurring job for a certain kind of email, e.g. "Aufnahmeantrag": which emails it is for, whether their
 * attachments are opened for signing, and which emails are prepared afterwards (a reply to the sender, a new email to
 * the office, …). Everything is stored and evaluated on this device only.
 */
@Serializable
data class Workflow(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    /** Parts of the sender address or name, any of them matches (e.g. "jugend@", "@brk.de"). */
    val senders: List<String> = emptyList(),
    /** Words in the subject, any of them matches. */
    val subjectKeywords: List<String> = emptyList(),
    /** Words in attachment file names; only matching attachments are opened. Empty: all PDFs and images. */
    val attachmentKeywords: List<String> = emptyList(),
    /** Open the attachments in the editor (check, sign) before the emails are prepared. */
    val editAttachments: Boolean = true,
    val outputs: List<WorkflowOutput> = listOf(WorkflowOutput()),
    val createdAt: Long = System.currentTimeMillis(),
) {
    val hasTrigger: Boolean get() = senders.isNotEmpty() || subjectKeywords.isNotEmpty()
}

/** One email a workflow prepares. */
@Serializable
data class WorkflowOutput(
    val id: String = UUID.randomUUID().toString(),
    val mode: SendMode = SendMode.REPLY,
    /** Additional (reply) or main (forward, new email) recipients. */
    val to: List<String> = emptyList(),
    val cc: List<String> = emptyList(),
    /** Subject with placeholders; empty keeps the usual "Re: …" / "Fwd: …" subject. */
    val subject: String = "",
    /** Text with placeholders, put above the quoted message. */
    val body: String = "",
)

@Serializable
enum class SendMode {
    /** Reply to the sender, with the edited documents attached. */
    REPLY,

    /** Forward the email; the edited documents replace the originals. */
    FORWARD,

    /** A new email that only carries the edited documents. */
    NEW,
}

/** Values that fill the placeholders of a [WorkflowOutput]. */
data class WorkflowContext(
    val senderName: String,
    val senderEmail: String,
    val subject: String,
    val attachmentNames: List<String> = emptyList(),
    val today: Date = Date(),
) {
    fun fill(template: String): String {
        val date = SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY).format(today)
        val firstName = senderName.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        val values = mapOf(
            "name" to senderName.ifBlank { senderEmail },
            "vorname" to firstName.ifBlank { senderName.ifBlank { senderEmail } },
            "email" to senderEmail,
            "betreff" to subject,
            "datum" to date,
            "anhaenge" to attachmentNames.joinToString(", "),
            "anhänge" to attachmentNames.joinToString(", "),
        )
        return PLACEHOLDER.replace(template) { match ->
            values[match.groupValues[1].lowercase(Locale.GERMANY)] ?: match.value
        }
    }

    companion object {
        val PLACEHOLDER = Regex("\\{([\\p{L}_]+)\\}")
        val NAMES = listOf("{name}", "{vorname}", "{email}", "{betreff}", "{datum}", "{anhaenge}")
    }
}

/** The email facts a workflow is matched against. */
data class MailFacts(
    val senderName: String,
    val senderEmail: String,
    val subject: String,
    val attachmentNames: List<String>? = null,
    val hasAttachments: Boolean = attachmentNames?.isNotEmpty() ?: false,
)

object WorkflowMatcher {
    fun matches(workflow: Workflow, mail: MailFacts): Boolean {
        if (!workflow.hasTrigger) return false
        if (workflow.senders.isNotEmpty() &&
            workflow.senders.none { contains(mail.senderEmail, it) || contains(mail.senderName, it) }
        ) {
            return false
        }
        if (workflow.subjectKeywords.isNotEmpty() && workflow.subjectKeywords.none { contains(mail.subject, it) }) {
            return false
        }
        if (workflow.attachmentKeywords.isNotEmpty()) {
            val names = mail.attachmentNames
            if (names == null) return mail.hasAttachments
            return names.any { name -> workflow.attachmentKeywords.any { contains(name, it) } }
        }
        return true
    }

    fun matching(workflows: List<Workflow>, mail: MailFacts): List<Workflow> = workflows.filter { matches(it, mail) }

    /** Whether the attachment should be opened by the workflow. */
    fun selects(workflow: Workflow, attachmentName: String): Boolean =
        workflow.attachmentKeywords.isEmpty() || workflow.attachmentKeywords.any { contains(attachmentName, it) }

    internal fun contains(text: String, part: String): Boolean {
        val needle = part.trim()
        return needle.isNotEmpty() && normalize(text).contains(normalize(needle))
    }

    private fun normalize(text: String): String = text.lowercase(Locale.GERMANY)
        .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
}

/** A finished (or hidden) workflow task: the email it was for and which emails were prepared. */
@Serializable
data class WorkflowDone(
    val messageReference: String,
    val workflowId: String,
    val doneAt: Long,
    val preparedOutputs: List<String> = emptyList(),
    /** Done: all emails were prepared, or the user marked it done. */
    val finished: Boolean = true,
    /** Hidden by the user without doing it. */
    val dismissed: Boolean = false,
)

/** An email the user chose to process with a workflow, whether or not the workflow recognized it. */
@Serializable
data class WorkflowAssignment(
    val messageReference: String,
    val workflowId: String,
    val senderName: String,
    val senderEmail: String,
    val subject: String,
    val assignedAt: Long,
)

/** Workflows and finished tasks live in private files of the app, on this device only. */
class WorkflowStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "workflows")
    private val workflowFile = File(dir, "workflows.json")
    private val doneFile = File(dir, "done.json")
    private val assignmentFile = File(dir, "assignments.json")
    private val dismissedFile = File(dir, "dismissed_suggestions.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val workflowSerializer = ListSerializer(Workflow.serializer())
    private val doneSerializer = ListSerializer(WorkflowDone.serializer())
    private val assignmentSerializer = ListSerializer(WorkflowAssignment.serializer())
    private val stringsSerializer = ListSerializer(String.serializer())

    @Synchronized
    fun all(): List<Workflow> = read(workflowFile) { json.decodeFromString(workflowSerializer, it) }
        .sortedBy { it.name.lowercase(Locale.GERMANY) }

    @Synchronized
    fun get(id: String): Workflow? = all().firstOrNull { it.id == id }

    @Synchronized
    fun save(workflow: Workflow) {
        write(workflowFile, json.encodeToString(workflowSerializer, all().filterNot { it.id == workflow.id } + workflow))
    }

    @Synchronized
    fun delete(id: String) {
        write(workflowFile, json.encodeToString(workflowSerializer, all().filterNot { it.id == id }))
        write(doneFile, json.encodeToString(doneSerializer, done().filterNot { it.workflowId == id }))
        write(assignmentFile, json.encodeToString(assignmentSerializer, assignments().filterNot { it.workflowId == id }))
    }

    @Synchronized
    fun assignments(): List<WorkflowAssignment> =
        read(assignmentFile) { json.decodeFromString(assignmentSerializer, it) }

    /** Remembers that the user processes this email with the workflow (it then shows up as a task). */
    @Synchronized
    fun assign(assignment: WorkflowAssignment) {
        val others = assignments().filterNot {
            it.messageReference == assignment.messageReference && it.workflowId == assignment.workflowId
        }
        write(assignmentFile, json.encodeToString(assignmentSerializer, (others + assignment).takeLast(MAX_ASSIGNMENTS)))
    }

    @Synchronized
    fun dismissedSuggestions(): Set<String> =
        read(dismissedFile) { json.decodeFromString(stringsSerializer, it) }.toSet()

    @Synchronized
    fun dismissSuggestion(key: String) {
        write(dismissedFile, json.encodeToString(stringsSerializer, (dismissedSuggestions() + key).toList()))
    }

    @Synchronized
    fun done(): List<WorkflowDone> = read(doneFile) { json.decodeFromString(doneSerializer, it) }

    @Synchronized
    fun doneFor(messageReference: String, workflowId: String): WorkflowDone? =
        done().firstOrNull { it.messageReference == messageReference && it.workflowId == workflowId }

    /** Remembers that an email of the workflow was prepared for this message. */
    @Synchronized
    fun markPrepared(messageReference: String, workflowId: String, outputId: String, allOutputs: List<String>) {
        val current = doneFor(messageReference, workflowId)
        val prepared = (current?.preparedOutputs.orEmpty() + outputId).distinct()
        replace(
            WorkflowDone(
                messageReference = messageReference,
                workflowId = workflowId,
                doneAt = System.currentTimeMillis(),
                preparedOutputs = prepared,
                finished = current?.finished == true || allOutputs.all { it in prepared },
            ),
        )
    }

    @Synchronized
    fun markDone(messageReference: String, workflowId: String, dismissed: Boolean = false) {
        val current = doneFor(messageReference, workflowId)
        replace(
            WorkflowDone(
                messageReference = messageReference,
                workflowId = workflowId,
                doneAt = System.currentTimeMillis(),
                preparedOutputs = current?.preparedOutputs.orEmpty(),
                finished = true,
                dismissed = dismissed,
            ),
        )
    }

    @Synchronized
    fun reopen(messageReference: String, workflowId: String) {
        write(
            doneFile,
            json.encodeToString(
                doneSerializer,
                done().filterNot { it.messageReference == messageReference && it.workflowId == workflowId },
            ),
        )
    }

    private fun replace(entry: WorkflowDone) {
        val others = done().filterNot {
            it.messageReference == entry.messageReference && it.workflowId == entry.workflowId
        }
        // Keep the list small: entries older than a year are no longer shown anyway.
        val cutoff = System.currentTimeMillis() - KEEP_DONE_MILLIS
        write(doneFile, json.encodeToString(doneSerializer, others.filter { it.doneAt > cutoff } + entry))
    }

    private fun <T> read(file: File, decode: (String) -> List<T>): List<T> {
        if (!file.exists()) return emptyList()
        return runCatching { decode(file.readText()) }.getOrDefault(emptyList())
    }

    private fun write(file: File, text: String) {
        dir.mkdirs()
        val temp = File(dir, file.name + ".tmp")
        temp.writeText(text)
        temp.renameTo(file)
    }

    private companion object {
        const val KEEP_DONE_MILLIS = 365L * 24 * 60 * 60 * 1000
        const val MAX_ASSIGNMENTS = 500
    }
}
