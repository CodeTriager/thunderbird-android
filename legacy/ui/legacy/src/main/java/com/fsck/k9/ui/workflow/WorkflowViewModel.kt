package com.fsck.k9.ui.workflow

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.k9mail.legacy.mailstore.MessageListRepository
import com.fsck.k9.ui.attachmentedit.DocumentTemplate
import com.fsck.k9.ui.attachmentedit.EditDispatchers
import com.fsck.k9.ui.attachmentedit.TemplateStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.thunderbird.core.android.account.LegacyAccountManager
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class WorkflowViewModel(application: Application) : AndroidViewModel(application), KoinComponent {
    enum class Tab { TASKS, WORKFLOWS, TEMPLATES }

    private val accountManager: LegacyAccountManager by inject()
    private val messageListRepository: MessageListRepository by inject()

    val workflowStore = WorkflowStore(application)
    private val templateStore = TemplateStore(application)

    var tab by mutableStateOf(Tab.TASKS)
    var tasks by mutableStateOf<List<WorkflowTask>>(emptyList())
        internal set
    var isLoadingTasks by mutableStateOf(false)
        private set
    var showDone by mutableStateOf(false)
    var workflows by mutableStateOf<List<Workflow>>(emptyList())
        internal set
    var templates by mutableStateOf<List<DocumentTemplate>>(emptyList())
        internal set
    var suggestions by mutableStateOf<List<WorkflowSuggestion>>(emptyList())
        internal set

    /** The workflow being edited, or null when the lists are shown. */
    var editing by mutableStateOf<Workflow?>(null)
        private set
    var editingIsNew by mutableStateOf(false)
        private set

    fun refresh() {
        workflows = workflowStore.all()
        templates = templateStore.all().sortedBy { it.name.lowercase() }
        loadTasks()
    }

    private fun loadTasks() {
        isLoadingTasks = true
        viewModelScope.launch {
            val hasTemplates = templates.isNotEmpty()
            val overview = runCatching {
                withContext(EditDispatchers.io) {
                    WorkflowTaskFinder(accountManager, messageListRepository, workflowStore).scan(hasTemplates = hasTemplates)
                }
            }.getOrDefault(WorkflowOverview(emptyList(), emptyList()))
            tasks = overview.tasks
            suggestions = overview.suggestions
            isLoadingTasks = false
        }
    }

    // region Tasks
    fun markDone(task: WorkflowTask) {
        workflowStore.markDone(task.messageReference, task.workflow.id)
        loadTasks()
    }

    fun dismiss(task: WorkflowTask) {
        workflowStore.markDone(task.messageReference, task.workflow.id, dismissed = true)
        loadTasks()
    }

    fun reopen(task: WorkflowTask) {
        workflowStore.reopen(task.messageReference, task.workflow.id)
        loadTasks()
    }
    // endregion

    // region Suggestions
    fun suggestionsFor(workflowId: String): List<WorkflowSuggestion> = suggestions.filter { it.workflowId == workflowId }

    /** Adds a suggested sender or subject word to the workflow. */
    fun applySuggestion(suggestion: WorkflowSuggestion) {
        val workflow = workflowStore.get(suggestion.workflowId) ?: return
        workflowStore.save(WorkflowAdvisor.apply(workflow, suggestion))
        refresh()
    }

    /** Processes a similar email with the workflow: it becomes a task. */
    fun assignSimilar(suggestion: WorkflowSuggestion.SimilarMail) {
        val mail = suggestion.mail
        workflowStore.assign(
            WorkflowAssignment(
                messageReference = mail.messageReference,
                workflowId = suggestion.workflowId,
                senderName = mail.senderName,
                senderEmail = mail.senderEmail,
                subject = mail.subject,
                assignedAt = System.currentTimeMillis(),
            ),
        )
        loadTasks()
    }

    fun dismissSuggestion(suggestion: WorkflowSuggestion) {
        workflowStore.dismissSuggestion(suggestion.key)
        suggestions = suggestions - suggestion
    }
    // endregion

    // region Workflows
    fun newWorkflow(name: String, senders: List<String> = emptyList(), subjectKeywords: List<String> = emptyList()) {
        editing = Workflow(name = name, senders = senders, subjectKeywords = subjectKeywords)
        editingIsNew = true
    }

    fun edit(workflow: Workflow) {
        editing = workflow
        editingIsNew = false
    }

    fun update(workflow: Workflow) {
        editing = workflow
    }

    fun saveEditing() {
        val workflow = editing ?: return
        workflowStore.save(workflow.copy(name = workflow.name.trim().ifEmpty { "Workflow" }))
        editing = null
        refresh()
    }

    fun cancelEditing() {
        editing = null
    }

    fun delete(workflow: Workflow) {
        workflowStore.delete(workflow.id)
        if (editing?.id == workflow.id) editing = null
        refresh()
    }
    // endregion

    // region Templates
    fun renameTemplate(template: DocumentTemplate, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        if (templates.any { it.id != template.id && it.name.equals(trimmed, ignoreCase = true) }) return false
        templateStore.save(template.copy(name = trimmed))
        templates = templateStore.all().sortedBy { it.name.lowercase() }
        return true
    }

    fun deleteTemplate(template: DocumentTemplate) {
        templateStore.delete(template.id)
        templates = templateStore.all().sortedBy { it.name.lowercase() }
    }
    // endregion
}
