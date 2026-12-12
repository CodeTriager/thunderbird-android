package com.fsck.k9.ui.workflow

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fsck.k9.ui.R
import com.fsck.k9.ui.attachmentedit.DocumentTemplate
import com.fsck.k9.ui.attachmentedit.ElementContent
import com.fsck.k9.ui.attachmentedit.EditIcons
import java.text.DateFormat
import java.util.Date
import net.thunderbird.components.ui.bolt.atom.CircularProgressIndicator
import net.thunderbird.components.ui.bolt.atom.Switch
import net.thunderbird.components.ui.bolt.atom.button.ButtonFilled
import net.thunderbird.components.ui.bolt.atom.button.ButtonOutlined
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.icon.Icon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.text.TextBodyMedium
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.atom.text.TextLabelLarge
import net.thunderbird.components.ui.bolt.atom.text.TextLabelMedium
import net.thunderbird.components.ui.bolt.atom.text.TextTitleMedium
import net.thunderbird.components.ui.bolt.atom.text.TextTitleSmall
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.components.ui.bolt.theme.BoltTheme

/** Actions the screens hand to the activity (dialogs, navigation). */
internal interface WorkflowActions {
    fun close()
    fun startTask(task: WorkflowTask)
    fun openMail(messageReference: String)
    fun showMails()
    fun createWorkflow()
    fun confirmDeleteWorkflow(workflow: Workflow)
    fun renameTemplate(template: DocumentTemplate)
    fun confirmDeleteTemplate(template: DocumentTemplate)
}

@Composable
internal fun WorkflowHome(viewModel: WorkflowViewModel, actions: WorkflowActions) {
    val editing = viewModel.editing
    if (editing != null) {
        WorkflowEditor(
            workflow = editing,
            isNew = viewModel.editingIsNew,
            onSave = { viewModel.update(it); viewModel.saveEditing() },
            onCancel = viewModel::cancelEditing,
            onDelete = { actions.confirmDeleteWorkflow(editing) },
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().background(BoltTheme.colors.surfaceContainerLow)) {
        Column(modifier = Modifier.fillMaxWidth().background(BoltTheme.colors.surface)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
                HeaderIcon(Icons.Outlined.ArrowBack, stringResource(R.string.attachment_edit_back), actions::close)
                TextTitleMedium(text = stringResource(R.string.workflow_title), modifier = Modifier.weight(1f))
            }
            val openCount = viewModel.tasks.count { it.isOpen }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp),
            ) {
                TabChip(
                    text = if (openCount > 0) {
                        stringResource(R.string.workflow_tab_tasks_count, openCount)
                    } else {
                        stringResource(R.string.workflow_tab_tasks)
                    },
                    selected = viewModel.tab == WorkflowViewModel.Tab.TASKS,
                    onClick = { viewModel.tab = WorkflowViewModel.Tab.TASKS },
                    modifier = Modifier.weight(1f),
                )
                TabChip(
                    text = stringResource(R.string.workflow_tab_workflows),
                    selected = viewModel.tab == WorkflowViewModel.Tab.WORKFLOWS,
                    onClick = { viewModel.tab = WorkflowViewModel.Tab.WORKFLOWS },
                    modifier = Modifier.weight(1f),
                )
                TabChip(
                    text = stringResource(R.string.workflow_tab_templates),
                    selected = viewModel.tab == WorkflowViewModel.Tab.TEMPLATES,
                    onClick = { viewModel.tab = WorkflowViewModel.Tab.TEMPLATES },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (viewModel.tab) {
                WorkflowViewModel.Tab.TASKS -> TasksTab(viewModel, actions)
                WorkflowViewModel.Tab.WORKFLOWS -> WorkflowsTab(viewModel, actions)
                WorkflowViewModel.Tab.TEMPLATES -> TemplatesTab(viewModel, actions)
            }
        }
        if (viewModel.workflows.isNotEmpty()) {
            MailWorkflowBottomBar(
                selected = BottomTab.WORKFLOWS,
                openTasks = viewModel.tasks.count { it.isOpen },
                onMails = actions::showMails,
                onWorkflows = {},
            )
        }
    }
}

// region Tasks

@Composable
private fun TasksTab(viewModel: WorkflowViewModel, actions: WorkflowActions) {
    val open = viewModel.tasks.filter { it.isOpen }
    val done = viewModel.tasks.filter { !it.isOpen }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    ) {
        item { Box(modifier = Modifier.padding(top = 6.dp)) }
        when {
            viewModel.workflows.isEmpty() -> item {
                EmptyState(
                    title = stringResource(R.string.workflow_tasks_no_workflows_title),
                    text = stringResource(R.string.workflow_tasks_no_workflows_text),
                    button = stringResource(R.string.workflow_new),
                    onClick = actions::createWorkflow,
                )
            }
            viewModel.isLoadingTasks && viewModel.tasks.isEmpty() -> item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    TextBodyMedium(text = stringResource(R.string.workflow_tasks_loading))
                }
            }
            open.isEmpty() -> item {
                EmptyState(
                    title = stringResource(R.string.workflow_tasks_empty_title),
                    text = stringResource(R.string.workflow_tasks_empty_text, WorkflowTaskFinder.DEFAULT_DAYS),
                )
            }
        }
        items(open, key = { it.messageReference + it.workflow.id }) { task ->
            TaskCard(
                task = task,
                onOpenMail = { actions.openMail(task.messageReference) },
                onStart = { actions.startTask(task) },
                onDone = { viewModel.markDone(task) },
                onDismiss = { viewModel.dismiss(task) },
            )
        }
        if (done.isNotEmpty()) {
            item {
                ButtonText(
                    text = if (viewModel.showDone) {
                        stringResource(R.string.workflow_tasks_hide_done)
                    } else {
                        pluralStringResource(R.plurals.workflow_tasks_show_done, done.size, done.size)
                    },
                    onClick = { viewModel.showDone = !viewModel.showDone },
                )
            }
            if (viewModel.showDone) {
                items(done, key = { "done" + it.messageReference + it.workflow.id }) { task ->
                    DoneTaskRow(
                        task = task,
                        onOpenMail = { actions.openMail(task.messageReference) },
                        onReopen = { viewModel.reopen(task) },
                    )
                }
            }
        }
        item {
            TextBodySmall(
                text = stringResource(R.string.workflow_privacy_info),
                color = BoltTheme.colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, bottom = 20.dp),
            )
        }
    }
}

@Composable
private fun TaskCard(
    task: WorkflowTask,
    onOpenMail: () -> Unit,
    onStart: () -> Unit,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(onClick = onOpenMail) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(text = task.workflow.name)
            TextBodySmall(
                text = formatDate(task.date) +
                    if (task.assigned) " · " + stringResource(R.string.workflow_task_assigned) else "",
                color = BoltTheme.colors.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            TextLabelLarge(text = stringResource(R.string.workflow_open_mail), color = BoltTheme.colors.primary)
        }
        TextTitleSmall(
            text = task.subject.ifBlank { stringResource(R.string.workflow_no_subject) },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        TextBodySmall(
            text = listOf(task.senderName.ifBlank { task.senderEmail }, task.accountName)
                .filter { it.isNotBlank() }.joinToString(" · "),
            color = BoltTheme.colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            if (task.workflow.editAttachments) {
                StepRow(text = stringResource(R.string.workflow_step_edit), done = task.preparedOutputs.isNotEmpty())
            }
            task.workflow.outputs.forEach { output ->
                StepRow(text = outputLabel(output, task.senderName.ifBlank { task.senderEmail }), done = output.id in task.preparedOutputs)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ButtonFilled(
                text = stringResource(
                    if (task.preparedOutputs.isEmpty()) R.string.workflow_task_start else R.string.workflow_task_continue,
                ),
                onClick = onStart,
            )
            Box(modifier = Modifier.weight(1f))
            ButtonText(text = stringResource(R.string.workflow_task_done), onClick = onDone)
            ButtonText(text = stringResource(R.string.workflow_task_dismiss), onClick = onDismiss)
        }
    }
}

@Composable
private fun DoneTaskRow(task: WorkflowTask, onOpenMail: () -> Unit, onReopen: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(BoltTheme.colors.surface)
            .clickable(onClick = onOpenMail)
            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
    ) {
        Icon(imageVector = EditIcons.Check, tint = BoltTheme.colors.success, modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            TextBodyMedium(text = task.subject.ifBlank { stringResource(R.string.workflow_no_subject) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextBodySmall(
                text = task.workflow.name + " · " + formatDate(task.date) +
                    if (task.done?.dismissed == true) " · " + stringResource(R.string.workflow_task_dismissed) else "",
                color = BoltTheme.colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
        ButtonText(text = stringResource(R.string.workflow_task_reopen), onClick = onReopen)
    }
}

@Composable
private fun StepRow(text: String, done: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (done) {
            Icon(imageVector = EditIcons.Check, tint = BoltTheme.colors.success, modifier = Modifier.size(16.dp))
        } else {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .border(1.5.dp, BoltTheme.colors.outline, RoundedCornerShape(50)),
            )
        }
        TextBodySmall(text = text, color = if (done) BoltTheme.colors.onSurfaceVariant else BoltTheme.colors.onSurface)
    }
}

// endregion

// region Workflows

@Composable
private fun WorkflowsTab(viewModel: WorkflowViewModel, actions: WorkflowActions) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    ) {
        item {
            TextBodyMedium(
                text = stringResource(R.string.workflow_list_info),
                color = BoltTheme.colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        if (viewModel.suggestions.isNotEmpty()) {
            item {
                TextLabelLarge(
                    text = pluralStringResource(
                        R.plurals.workflow_suggestions_title,
                        viewModel.suggestions.size,
                        viewModel.suggestions.size,
                    ),
                    color = BoltTheme.colors.primary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            items(viewModel.suggestions, key = { it.key }) { suggestion ->
                SuggestionCard(suggestion, viewModel, actions)
            }
        }
        items(viewModel.workflows, key = { it.id }) { workflow ->
            val open = viewModel.tasks.filter { it.workflow.id == workflow.id && it.isOpen }
            Card(onClick = { viewModel.edit(workflow) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextTitleSmall(text = workflow.name, modifier = Modifier.weight(1f))
                    if (!workflow.hasTrigger) {
                        TextLabelMedium(text = stringResource(R.string.workflow_no_trigger_short), color = BoltTheme.colors.error)
                    } else {
                        TextLabelMedium(
                            text = pluralStringResource(R.plurals.workflow_open_count, open.size, open.size),
                            color = if (open.isEmpty()) BoltTheme.colors.onSurfaceVariant else BoltTheme.colors.primary,
                        )
                    }
                }
                TextBodySmall(text = triggerSummary(workflow), color = BoltTheme.colors.onSurfaceVariant)
                if (workflow.editAttachments) {
                    StepRow(text = stringResource(R.string.workflow_step_edit), done = false)
                }
                workflow.outputs.forEach { StepRow(text = outputLabel(it, stringResource(R.string.workflow_sender)), done = false) }
                if (open.isNotEmpty()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        open.take(MAX_MAILS_PER_WORKFLOW).forEach { task ->
                            MailRow(task = task, onClick = { actions.openMail(task.messageReference) })
                        }
                        if (open.size > MAX_MAILS_PER_WORKFLOW) {
                            TextBodySmall(
                                text = stringResource(R.string.workflow_more_mails, open.size - MAX_MAILS_PER_WORKFLOW),
                                color = BoltTheme.colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        item {
            ButtonOutlined(
                text = stringResource(R.string.workflow_new),
                icon = Icons.Outlined.Add,
                onClick = actions::createWorkflow,
                modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
            )
        }
    }
}

private const val MAX_MAILS_PER_WORKFLOW = 3

/** An email of a workflow; tapping it opens the email. */
@Composable
private fun MailRow(task: WorkflowTask, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(BoltTheme.colors.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            TextBodyMedium(
                text = task.subject.ifBlank { stringResource(R.string.workflow_no_subject) },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextBodySmall(
                text = task.senderName.ifBlank { task.senderEmail } + " · " + formatDate(task.date),
                color = BoltTheme.colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
        TextLabelLarge(text = "›", color = BoltTheme.colors.primary)
    }
}

@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
private fun SuggestionCard(suggestion: WorkflowSuggestion, viewModel: WorkflowViewModel, actions: WorkflowActions) {
    val workflow = viewModel.workflows.firstOrNull { it.id == suggestion.workflowId } ?: return
    val name = workflow.name
    fun output(id: String) = workflow.outputs.firstOrNull { it.id == id }
    val sender = stringResource(R.string.workflow_sender)
    val text = when (suggestion) {
        is WorkflowSuggestion.AddSender -> pluralStringResource(
            R.plurals.workflow_suggestion_sender, suggestion.count, name, suggestion.count, suggestion.sender,
        )
        is WorkflowSuggestion.AddSubjectWord -> pluralStringResource(
            R.plurals.workflow_suggestion_subject, suggestion.count, name, suggestion.word, suggestion.count,
        )
        is WorkflowSuggestion.SimilarMail -> stringResource(
            R.string.workflow_suggestion_similar,
            name,
            suggestion.mail.subject.ifBlank { stringResource(R.string.workflow_no_subject) },
            suggestion.mail.senderName.ifBlank { suggestion.mail.senderEmail },
            formatDate(suggestion.mail.date),
        )
        is WorkflowSuggestion.MissingText -> stringResource(
            R.string.workflow_suggestion_text, name, output(suggestion.outputId)?.let { outputLabel(it, sender) }.orEmpty(),
        )
        is WorkflowSuggestion.MissingRecipient -> stringResource(
            R.string.workflow_suggestion_recipient, name, output(suggestion.outputId)?.let { outputLabel(it, sender) }.orEmpty(),
        )
        is WorkflowSuggestion.NoTrigger -> stringResource(R.string.workflow_suggestion_trigger, name)
        is WorkflowSuggestion.CreateTemplate -> stringResource(R.string.workflow_suggestion_template, name)
        is WorkflowSuggestion.Overlap -> pluralStringResource(
            R.plurals.workflow_suggestion_overlap,
            suggestion.count,
            name,
            viewModel.workflows.firstOrNull { it.id == suggestion.otherWorkflowId }?.name.orEmpty(),
            suggestion.count,
        )
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BoltTheme.colors.surface)
            .border(1.dp, BoltTheme.colors.outlineVariant, RoundedCornerShape(16.dp))
            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(
                imageVector = EditIcons.Idea,
                tint = BoltTheme.colors.tertiary,
                modifier = Modifier.size(20.dp).padding(top = 2.dp),
            )
            TextBodyMedium(text = text, color = BoltTheme.colors.onSurface, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.align(Alignment.End)) {
            val color = BoltTheme.colors.primary
            ButtonText(
                text = stringResource(R.string.workflow_suggestion_ignore),
                color = color,
                onClick = { viewModel.dismissSuggestion(suggestion) },
            )
            when (suggestion) {
                is WorkflowSuggestion.AddSender, is WorkflowSuggestion.AddSubjectWord -> ButtonText(
                    text = stringResource(R.string.workflow_suggestion_apply),
                    color = color,
                    onClick = { viewModel.applySuggestion(suggestion) },
                )
                is WorkflowSuggestion.SimilarMail -> {
                    ButtonText(
                        text = stringResource(R.string.workflow_open_mail),
                        color = color,
                        onClick = { actions.openMail(suggestion.mail.messageReference) },
                    )
                    ButtonText(
                        text = stringResource(R.string.workflow_suggestion_assign),
                        color = color,
                        onClick = { viewModel.assignSimilar(suggestion) },
                    )
                }
                is WorkflowSuggestion.CreateTemplate -> Unit
                else -> ButtonText(
                    text = stringResource(R.string.workflow_suggestion_edit),
                    color = color,
                    onClick = { viewModel.edit(workflow) },
                )
            }
        }
    }
}

@Composable
private fun triggerSummary(workflow: Workflow): String {
    val parts = buildList {
        if (workflow.senders.isNotEmpty()) {
            add(stringResource(R.string.workflow_summary_sender, workflow.senders.joinToString(", ")))
        }
        if (workflow.subjectKeywords.isNotEmpty()) {
            add(stringResource(R.string.workflow_summary_subject, workflow.subjectKeywords.joinToString(", ")))
        }
        if (workflow.attachmentKeywords.isNotEmpty()) {
            add(stringResource(R.string.workflow_summary_attachment, workflow.attachmentKeywords.joinToString(", ")))
        }
    }
    return if (parts.isEmpty()) stringResource(R.string.workflow_no_trigger) else parts.joinToString(" · ")
}

@Composable
internal fun outputLabel(output: WorkflowOutput, sender: String): String =
    workflowOutputLabel(LocalContext.current, output, sender)

/** Editable text of a workflow; lists are kept as typed ("a, b") until saved. */
private class WorkflowDraft(workflow: Workflow) {
    val id = workflow.id
    val createdAt = workflow.createdAt
    var name by mutableStateOf(workflow.name)
    var senders by mutableStateOf(workflow.senders.joinToString(", "))
    var subjectKeywords by mutableStateOf(workflow.subjectKeywords.joinToString(", "))
    var attachmentKeywords by mutableStateOf(workflow.attachmentKeywords.joinToString(", "))
    var editAttachments by mutableStateOf(workflow.editAttachments)
    val outputs = mutableStateListOf<OutputDraft>().apply { addAll(workflow.outputs.map(::OutputDraft)) }

    fun toWorkflow() = Workflow(
        id = id,
        name = name.trim(),
        senders = split(senders),
        subjectKeywords = split(subjectKeywords),
        attachmentKeywords = split(attachmentKeywords),
        editAttachments = editAttachments,
        outputs = outputs.map { it.toOutput() },
        createdAt = createdAt,
    )
}

private class OutputDraft(output: WorkflowOutput) {
    val id = output.id
    var mode by mutableStateOf(output.mode)
    var to by mutableStateOf(output.to.joinToString(", "))
    var cc by mutableStateOf(output.cc.joinToString(", "))
    var subject by mutableStateOf(output.subject)
    var body by mutableStateOf(output.body)

    fun toOutput() = WorkflowOutput(id, mode, split(to), split(cc), subject.trim(), body.trimEnd())
}

private fun split(text: String): List<String> =
    text.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

@Suppress("LongMethod")
@Composable
internal fun WorkflowEditor(
    workflow: Workflow,
    isNew: Boolean,
    onSave: (Workflow) -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val draft = remember(workflow.id) { WorkflowDraft(workflow) }
    Column(modifier = Modifier.fillMaxSize().background(BoltTheme.colors.surfaceContainerLow)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().background(BoltTheme.colors.surface).padding(4.dp),
        ) {
            HeaderIcon(Icons.Outlined.Close, stringResource(R.string.attachment_edit_discard_cancel), onCancel)
            TextTitleMedium(
                text = stringResource(if (isNew) R.string.workflow_new else R.string.workflow_edit),
                modifier = Modifier.weight(1f),
            )
            if (!isNew) {
                HeaderIcon(Icons.Outlined.Delete, stringResource(R.string.workflow_delete), onDelete)
            }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            TextFieldOutlined(
                value = draft.name,
                onValueChange = { draft.name = it },
                label = stringResource(R.string.workflow_field_name),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )

            Section(title = stringResource(R.string.workflow_section_trigger)) {
                TextBodySmall(text = stringResource(R.string.workflow_trigger_info), color = BoltTheme.colors.onSurfaceVariant)
                TextFieldOutlined(
                    value = draft.senders,
                    onValueChange = { draft.senders = it },
                    label = stringResource(R.string.workflow_field_senders),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextFieldOutlined(
                    value = draft.subjectKeywords,
                    onValueChange = { draft.subjectKeywords = it },
                    label = stringResource(R.string.workflow_field_subject_keywords),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextFieldOutlined(
                    value = draft.attachmentKeywords,
                    onValueChange = { draft.attachmentKeywords = it },
                    label = stringResource(R.string.workflow_field_attachment_keywords),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (split(draft.senders).isEmpty() && split(draft.subjectKeywords).isEmpty()) {
                    TextBodySmall(text = stringResource(R.string.workflow_no_trigger_warning), color = BoltTheme.colors.error)
                }
            }

            Section(title = stringResource(R.string.workflow_section_steps)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        TextBodyMedium(text = stringResource(R.string.workflow_field_edit))
                        TextBodySmall(
                            text = stringResource(R.string.workflow_field_edit_info),
                            color = BoltTheme.colors.onSurfaceVariant,
                        )
                    }
                    Switch(checked = draft.editAttachments, onCheckedChange = { draft.editAttachments = it })
                }
            }

            draft.outputs.forEachIndexed { index, output ->
                OutputEditor(
                    number = index + 1,
                    output = output,
                    canRemove = draft.outputs.size > 1,
                    onRemove = { draft.outputs.remove(output) },
                )
            }
            ButtonOutlined(
                text = stringResource(R.string.workflow_add_output),
                icon = Icons.Outlined.Add,
                onClick = { draft.outputs.add(OutputDraft(WorkflowOutput(mode = SendMode.NEW))) },
                modifier = Modifier.fillMaxWidth(),
            )
            TextBodySmall(
                text = stringResource(R.string.workflow_privacy_info),
                color = BoltTheme.colors.onSurfaceVariant,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth().background(BoltTheme.colors.surface).padding(16.dp),
        ) {
            ButtonOutlined(
                text = stringResource(R.string.attachment_edit_discard_cancel),
                onClick = onCancel,
                modifier = Modifier.weight(1f),
            )
            ButtonFilled(
                text = stringResource(R.string.workflow_save),
                onClick = { onSave(draft.toWorkflow()) },
                enabled = draft.name.isNotBlank() && draft.outputs.isNotEmpty(),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun OutputEditor(number: Int, output: OutputDraft, canRemove: Boolean, onRemove: () -> Unit) {
    Section(
        title = stringResource(R.string.workflow_section_output, number),
        trailing = if (canRemove) {
            { ButtonText(text = stringResource(R.string.workflow_remove_output), onClick = onRemove) }
        } else {
            null
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SendMode.entries.forEach { mode ->
                TabChip(
                    text = stringResource(
                        when (mode) {
                            SendMode.REPLY -> R.string.workflow_mode_reply
                            SendMode.FORWARD -> R.string.workflow_mode_forward
                            SendMode.NEW -> R.string.workflow_mode_new
                        },
                    ),
                    selected = output.mode == mode,
                    onClick = { output.mode = mode },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        TextBodySmall(
            text = stringResource(
                when (output.mode) {
                    SendMode.REPLY -> R.string.workflow_mode_reply_info
                    SendMode.FORWARD -> R.string.workflow_mode_forward_info
                    SendMode.NEW -> R.string.workflow_mode_new_info
                },
            ),
            color = BoltTheme.colors.onSurfaceVariant,
        )
        val needsRecipient = output.mode != SendMode.REPLY && split(output.to).isEmpty()
        TextFieldOutlined(
            value = output.to,
            onValueChange = { output.to = it },
            label = stringResource(
                if (output.mode == SendMode.REPLY) R.string.workflow_field_to_extra else R.string.workflow_field_to,
            ),
            hasError = needsRecipient,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth(),
        )
        TextFieldOutlined(
            value = output.cc,
            onValueChange = { output.cc = it },
            label = stringResource(R.string.workflow_field_cc),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth(),
        )
        TextFieldOutlined(
            value = output.subject,
            onValueChange = { output.subject = it },
            label = stringResource(
                if (output.mode == SendMode.NEW) R.string.workflow_field_subject_new else R.string.workflow_field_subject,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        TextFieldOutlined(
            value = output.body,
            onValueChange = { output.body = it },
            label = stringResource(R.string.workflow_field_body),
            isSingleLine = false,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
        )
        TextBodySmall(
            text = stringResource(R.string.workflow_placeholders, WorkflowContext.NAMES.joinToString("  ")),
            color = BoltTheme.colors.onSurfaceVariant,
        )
    }
}

// endregion

// region Templates

@Composable
private fun TemplatesTab(viewModel: WorkflowViewModel, actions: WorkflowActions) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    ) {
        item { Box(modifier = Modifier.padding(top = 6.dp)) }
        if (viewModel.templates.isEmpty()) {
            item {
                EmptyState(
                    title = stringResource(R.string.workflow_templates_empty_title),
                    text = stringResource(R.string.workflow_templates_empty_text),
                )
            }
        }
        items(viewModel.templates, key = { it.id }) { template ->
            Card {
                TextTitleSmall(text = template.name)
                TextBodySmall(
                    text = templateSummary(template),
                    color = BoltTheme.colors.onSurfaceVariant,
                )
                if (template.fingerprint.isEmpty()) {
                    TextBodySmall(text = stringResource(R.string.workflow_template_no_text), color = BoltTheme.colors.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ButtonText(text = stringResource(R.string.workflow_template_rename), onClick = { actions.renameTemplate(template) })
                    ButtonText(
                        text = stringResource(R.string.attachment_edit_template_delete),
                        onClick = { actions.confirmDeleteTemplate(template) },
                    )
                }
            }
        }
        item {
            TextBodySmall(
                text = stringResource(R.string.workflow_templates_info),
                color = BoltTheme.colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 20.dp),
            )
        }
    }
}

@Composable
private fun templateSummary(template: DocumentTemplate): String {
    val kinds = template.fields.groupingBy { field ->
        when (val content = field.content) {
            is ElementContent.Text -> when {
                content.source != null -> R.string.workflow_field_kind_source
                content.isDate -> R.string.workflow_field_kind_date
                else -> R.string.workflow_field_kind_text
            }
            is ElementContent.Signature -> R.string.workflow_field_kind_signature
            else -> R.string.workflow_field_kind_mark
        }
    }.eachCount()
    val context = LocalContext.current
    val fields = kinds.entries.joinToString(", ") { (res, count) ->
        if (count > 1) "$count× " + context.getString(res) else context.getString(res)
    }
    val pages = template.pageAspects.size
    return listOf(
        pluralStringResource(R.plurals.workflow_template_fields, template.fields.size, template.fields.size) +
            if (fields.isNotEmpty()) " ($fields)" else "",
        pluralStringResource(R.plurals.workflow_template_pages, pages, pages),
        stringResource(R.string.workflow_template_created, formatDate(template.createdAt)),
    ).joinToString(" · ")
}

// endregion

// region Building blocks

@Composable
private fun Card(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BoltTheme.colors.surface)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp),
    ) {
        content()
    }
}

@Composable
private fun Section(title: String, trailing: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BoltTheme.colors.surface)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextLabelLarge(text = title, color = BoltTheme.colors.primary, modifier = Modifier.weight(1f))
            trailing?.invoke()
        }
        content()
    }
}

@Composable
private fun TabChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(shape)
            .background(if (selected) BoltTheme.colors.primaryContainer else BoltTheme.colors.surface)
            .border(1.dp, if (selected) BoltTheme.colors.primaryContainer else BoltTheme.colors.outlineVariant, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        TextLabelLarge(
            text = text,
            color = if (selected) BoltTheme.colors.onPrimaryContainer else BoltTheme.colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun Pill(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(BoltTheme.colors.secondaryContainer)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        TextLabelMedium(text = text, color = BoltTheme.colors.onSecondaryContainer, maxLines = 1)
    }
}

@Composable
private fun EmptyState(title: String, text: String, button: String? = null, onClick: () -> Unit = {}) {
    Card {
        TextTitleSmall(text = title)
        TextBodyMedium(text = text, color = BoltTheme.colors.onSurfaceVariant)
        if (button != null) {
            ButtonFilled(text = button, icon = Icons.Outlined.Add, onClick = onClick, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun HeaderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClick),
    ) {
        Icon(imageVector = icon, contentDescription = description, modifier = Modifier.size(24.dp))
    }
}

private fun formatDate(millis: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))

// endregion
