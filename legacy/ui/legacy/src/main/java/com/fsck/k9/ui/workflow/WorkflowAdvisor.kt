package com.fsck.k9.ui.workflow

import java.util.Locale

/** A hint how a workflow could work better; computed on the device from the workflows and the user's choices. */
sealed interface WorkflowSuggestion {
    val workflowId: String

    /** Identifies the suggestion, so that it stays hidden once the user dismissed it. */
    val key: String

    /** Emails the user processed with the workflow came from this sender, but the workflow does not recognize it. */
    data class AddSender(override val workflowId: String, val sender: String, val count: Int) : WorkflowSuggestion {
        override val key get() = "sender:$workflowId:${sender.lowercase(Locale.ROOT)}"
    }

    /** A word the subjects of the emails the user processed with the workflow have in common. */
    data class AddSubjectWord(override val workflowId: String, val word: String, val count: Int) : WorkflowSuggestion {
        override val key get() = "subject:$workflowId:${word.lowercase(Locale.ROOT)}"
    }

    /** An email in the inbox that is not recognized, but comes from a sender the workflow was used for. */
    data class SimilarMail(override val workflowId: String, val mail: MailCandidate) : WorkflowSuggestion {
        override val key get() = "mail:$workflowId:${mail.messageReference}"
    }

    data class MissingText(override val workflowId: String, val outputId: String) : WorkflowSuggestion {
        override val key get() = "text:$workflowId:$outputId"
    }

    data class MissingRecipient(override val workflowId: String, val outputId: String) : WorkflowSuggestion {
        override val key get() = "recipient:$workflowId:$outputId"
    }

    data class NoTrigger(override val workflowId: String) : WorkflowSuggestion {
        override val key get() = "trigger:$workflowId"
    }

    /** Documents are signed by hand every time: a template would place the fields automatically. */
    data class CreateTemplate(override val workflowId: String) : WorkflowSuggestion {
        override val key get() = "template:$workflowId"
    }

    /** Another workflow is suggested for the same emails. */
    data class Overlap(override val workflowId: String, val otherWorkflowId: String, val count: Int) : WorkflowSuggestion {
        override val key get() = "overlap:" + listOf(workflowId, otherWorkflowId).sorted().joinToString(":")
    }
}

/** An inbox email, as far as suggestions need it. */
data class MailCandidate(
    val messageReference: String,
    val senderName: String,
    val senderEmail: String,
    val subject: String,
    val date: Long,
    val hasAttachments: Boolean,
)

object WorkflowAdvisor {
    /** Suggestions that make the workflow recognize these assigned emails by itself next time. */
    fun triggerSuggestions(workflow: Workflow, assigned: List<WorkflowAssignment>): List<WorkflowSuggestion> {
        val missed = assigned.filter { !WorkflowMatcher.matches(workflow, it.facts()) }
        if (missed.isEmpty()) return emptyList()
        val suggestions = mutableListOf<WorkflowSuggestion>()

        val senderMissed = missed.filter { assignment ->
            workflow.senders.isEmpty() ||
                workflow.senders.none { contains(assignment.senderEmail, it) || contains(assignment.senderName, it) }
        }
        if (workflow.senders.isNotEmpty() || !workflow.hasTrigger) {
            senderMissed.filter { it.senderEmail.isNotBlank() }
                .groupBy { senderPattern(it.senderEmail, senderMissed) }
                .forEach { (pattern, list) ->
                    suggestions += WorkflowSuggestion.AddSender(workflow.id, pattern, list.distinctBy { it.messageReference }.size)
                }
        }

        val subjectMissed = missed.filter { assignment ->
            workflow.subjectKeywords.isEmpty() || workflow.subjectKeywords.none { contains(assignment.subject, it) }
        }
        if (workflow.subjectKeywords.isNotEmpty() || !workflow.hasTrigger) {
            bestSubjectWord(subjectMissed.map { it.subject })?.let { (word, count) ->
                suggestions += WorkflowSuggestion.AddSubjectWord(workflow.id, word, count)
            }
        }
        return suggestions
    }

    /** All suggestions for the workflows, without those the user dismissed. */
    fun suggest(
        workflows: List<Workflow>,
        assignments: List<WorkflowAssignment>,
        unmatched: List<MailCandidate>,
        tasks: List<WorkflowTask>,
        hasTemplates: Boolean,
        dismissed: Set<String>,
    ): List<WorkflowSuggestion> {
        val result = mutableListOf<WorkflowSuggestion>()
        for (workflow in workflows) {
            val assigned = assignments.filter { it.workflowId == workflow.id }
            if (!workflow.hasTrigger && assigned.isEmpty()) result += WorkflowSuggestion.NoTrigger(workflow.id)
            result += triggerSuggestions(workflow, assigned)

            val senders = assigned.map { it.senderEmail.lowercase(Locale.ROOT) }.filter { it.isNotBlank() }.toSet()
            unmatched
                .filter { it.senderEmail.lowercase(Locale.ROOT) in senders }
                .filter { mail -> assignments.none { it.messageReference == mail.messageReference } }
                .take(MAX_SIMILAR)
                .forEach { result += WorkflowSuggestion.SimilarMail(workflow.id, it) }

            workflow.outputs.forEach { output ->
                if (output.body.isBlank()) result += WorkflowSuggestion.MissingText(workflow.id, output.id)
                if (output.mode != SendMode.REPLY && output.to.isEmpty()) {
                    result += WorkflowSuggestion.MissingRecipient(workflow.id, output.id)
                }
            }
            val worked = tasks.count { it.workflow.id == workflow.id && it.preparedOutputs.isNotEmpty() }
            if (workflow.editAttachments && !hasTemplates && worked > 0) {
                result += WorkflowSuggestion.CreateTemplate(workflow.id)
            }
        }

        // Emails that two workflows both claim.
        tasks.groupBy { it.messageReference }.values
            .filter { it.size > 1 }
            .flatMap { list ->
                val ids = list.map { it.workflow.id }.distinct().sorted()
                ids.flatMapIndexed { index, a -> ids.drop(index + 1).map { b -> a to b } }
            }
            .groupingBy { it }.eachCount()
            .forEach { (pair, count) -> result += WorkflowSuggestion.Overlap(pair.first, pair.second, count) }

        return result.distinctBy { it.key }.filter { it.key !in dismissed }
    }

    /** Applies a trigger suggestion to the workflow. */
    fun apply(workflow: Workflow, suggestion: WorkflowSuggestion): Workflow = when (suggestion) {
        is WorkflowSuggestion.AddSender -> workflow.copy(senders = (workflow.senders + suggestion.sender).distinct())
        is WorkflowSuggestion.AddSubjectWord ->
            workflow.copy(subjectKeywords = (workflow.subjectKeywords + suggestion.word).distinct())
        else -> workflow
    }

    /** The whole address, or "@domain" when several addresses of the same domain were used. */
    private fun senderPattern(email: String, all: List<WorkflowAssignment>): String {
        val domain = email.substringAfter('@', "").lowercase(Locale.ROOT)
        if (domain.isEmpty() || domain in COMMON_DOMAINS) return email.lowercase(Locale.ROOT)
        val sameDomain = all.map { it.senderEmail.lowercase(Locale.ROOT) }.distinct()
            .count { it.substringAfter('@', "") == domain }
        return if (sameDomain > 1) "@$domain" else email.lowercase(Locale.ROOT)
    }

    /** The most frequent meaningful word of the subjects; with ties the longest. */
    internal fun bestSubjectWord(subjects: List<String>): Pair<String, Int>? {
        if (subjects.isEmpty()) return null
        val counts = mutableMapOf<String, Int>()
        val display = mutableMapOf<String, String>()
        subjects.forEach { subject ->
            words(subject).distinctBy { it.lowercase(Locale.GERMANY) }.forEach { word ->
                val key = word.lowercase(Locale.GERMANY)
                counts[key] = (counts[key] ?: 0) + 1
                display.putIfAbsent(key, word)
            }
        }
        val best = counts.entries.maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key.length })
            ?: return null
        return display.getValue(best.key) to best.value
    }

    private fun words(subject: String): List<String> = subject
        .split(Regex("[^\\p{L}\\p{N}-]+"))
        .map { it.trim('-') }
        .filter { it.length >= MIN_WORD_LENGTH && it.any(Char::isLetter) && it.count(Char::isDigit) < it.length / 2 }
        .filter { it.lowercase(Locale.GERMANY) !in STOP_WORDS }

    private fun WorkflowAssignment.facts() = MailFacts(senderName, senderEmail, subject, attachmentNames = null, hasAttachments = true)

    private fun contains(text: String, part: String): Boolean = WorkflowMatcher.contains(text, part)

    private const val MIN_WORD_LENGTH = 4
    private const val MAX_SIMILAR = 3
    private val STOP_WORDS = setOf(
        "aw", "wg", "re", "fwd", "fw", "antwort", "für", "fuer", "von", "vom", "und", "oder", "mit", "bitte", "eine",
        "einen", "einer", "der", "die", "das", "dem", "den", "des", "ihre", "ihr", "dein", "deine", "unser", "unsere",
        "neue", "neuer", "neues", "anbei", "hallo", "info", "infos", "wichtig", "dringend", "with", "from", "your",
        "the", "and", "for", "this", "that",
    )
    private val COMMON_DOMAINS = setOf(
        "gmail.com", "googlemail.com", "gmx.de", "gmx.net", "web.de", "t-online.de", "outlook.com", "outlook.de",
        "hotmail.com", "hotmail.de", "yahoo.com", "yahoo.de", "icloud.com", "me.com", "posteo.de", "mailbox.org",
        "freenet.de", "aol.com", "live.de", "live.com", "arcor.de", "1und1.de", "online.de",
    )
}
