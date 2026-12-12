package com.fsck.k9.ui.workflow

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.activity.MessageHomeActivity
import com.fsck.k9.ui.R
import com.fsck.k9.ui.attachmentedit.DocumentTemplate
import com.fsck.k9.ui.base.BaseActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import net.thunderbird.components.ui.bolt.atom.Surface
import net.thunderbird.core.ui.theme.api.FeatureThemeProvider
import org.koin.android.ext.android.inject

/**
 * Tasks (emails a workflow applies to), the workflows themselves and the document templates. Everything shown here is
 * stored and evaluated on this device.
 */
class WorkflowActivity : BaseActivity(), WorkflowActions {
    private val themeProvider: FeatureThemeProvider by inject()
    private val viewModel: WorkflowViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            intent.getStringExtra(EXTRA_TAB)?.let { tab ->
                WorkflowViewModel.Tab.entries.firstOrNull { it.name == tab }?.let { viewModel.tab = it }
            }
            if (intent.getBooleanExtra(EXTRA_NEW_WORKFLOW, false)) {
                viewModel.tab = WorkflowViewModel.Tab.WORKFLOWS
                viewModel.newWorkflow(
                    name = intent.getStringExtra(EXTRA_NEW_NAME).orEmpty(),
                    senders = listOfNotNull(intent.getStringExtra(EXTRA_NEW_SENDER)?.takeIf { it.isNotBlank() }),
                    subjectKeywords = listOfNotNull(intent.getStringExtra(EXTRA_NEW_SUBJECT)?.takeIf { it.isNotBlank() }),
                )
            }
        }

        setContent {
            themeProvider.WithTheme {
                BackHandler {
                    if (viewModel.editing != null) viewModel.cancelEditing() else finish()
                }
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                        WorkflowHome(viewModel, this@WorkflowActivity)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    override fun close() = finish()

    override fun startTask(task: WorkflowTask) {
        val reference = MessageReference.parse(task.messageReference) ?: return
        WorkflowAutoStart.request(task.messageReference, task.workflow.id)
        startActivity(MessageHomeActivity.actionDisplayMessageIntent(this, reference, messageViewOnly = true))
    }

    override fun openMail(messageReference: String) {
        val reference = MessageReference.parse(messageReference) ?: return
        startActivity(MessageHomeActivity.actionDisplayMessageIntent(this, reference, messageViewOnly = true))
    }

    override fun showMails() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun createWorkflow() {
        askForText(
            initial = "",
            title = getString(R.string.workflow_new),
            hint = getString(R.string.workflow_field_name_hint),
        ) { name ->
            viewModel.tab = WorkflowViewModel.Tab.WORKFLOWS
            viewModel.newWorkflow(name)
        }
    }

    override fun confirmDeleteWorkflow(workflow: Workflow) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.workflow_delete_title, workflow.name))
            .setMessage(R.string.workflow_delete_message)
            .setPositiveButton(R.string.workflow_delete) { _, _ -> viewModel.delete(workflow) }
            .setNegativeButton(R.string.attachment_edit_discard_cancel, null)
            .show()
    }

    override fun renameTemplate(template: DocumentTemplate) {
        askForText(
            initial = template.name,
            title = getString(R.string.workflow_template_rename),
            hint = getString(R.string.attachment_edit_template_name_hint),
        ) { name ->
            if (!viewModel.renameTemplate(template, name)) {
                Toast.makeText(this, getString(R.string.workflow_template_name_taken, name), Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun confirmDeleteTemplate(template: DocumentTemplate) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.attachment_edit_template_delete_title, template.name))
            .setMessage(R.string.attachment_edit_template_delete_message)
            .setPositiveButton(R.string.attachment_edit_template_delete) { _, _ -> viewModel.deleteTemplate(template) }
            .setNegativeButton(R.string.attachment_edit_discard_cancel, null)
            .show()
    }

    private fun askForText(initial: String, title: String, hint: String, onResult: (String) -> Unit) {
        val input = TextInputEditText(this).apply {
            setText(initial)
            setSelection(initial.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val layout = TextInputLayout(this).apply {
            this.hint = hint
            addView(input)
        }
        val padding = (resources.displayMetrics.density * DIALOG_PADDING_DP).toInt()
        val container = FrameLayout(this).apply {
            setPadding(padding, padding / 2, padding, 0)
            addView(layout, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(container)
            .setPositiveButton(R.string.attachment_edit_text_ok) { _, _ ->
                val text = input.text?.toString()?.trim().orEmpty()
                if (text.isNotEmpty()) onResult(text)
            }
            .setNegativeButton(R.string.attachment_edit_discard_cancel, null)
            .show()
        input.requestFocus()
    }

    companion object {
        private const val EXTRA_TAB = "tab"
        private const val EXTRA_NEW_WORKFLOW = "new_workflow"
        private const val EXTRA_NEW_NAME = "new_name"
        private const val EXTRA_NEW_SENDER = "new_sender"
        private const val EXTRA_NEW_SUBJECT = "new_subject"
        private const val DIALOG_PADDING_DP = 24

        fun createIntent(context: Context, tab: WorkflowViewModel.Tab? = null): Intent =
            Intent(context, WorkflowActivity::class.java).apply {
                tab?.let { putExtra(EXTRA_TAB, it.name) }
            }

        /** Opens the editor for a new workflow, prefilled from an email. */
        fun createNewWorkflowIntent(context: Context, name: String, sender: String, subjectWord: String?): Intent =
            Intent(context, WorkflowActivity::class.java).apply {
                putExtra(EXTRA_NEW_WORKFLOW, true)
                putExtra(EXTRA_NEW_NAME, name)
                putExtra(EXTRA_NEW_SENDER, sender)
                putExtra(EXTRA_NEW_SUBJECT, subjectWord)
            }
    }
}

/**
 * A workflow the user started from the task list: the message view starts it as soon as the email and its
 * attachments are shown.
 */
object WorkflowAutoStart {
    private var pending: Pair<String, String>? = null
    private var requestedAt = 0L

    @Synchronized
    fun request(messageReference: String, workflowId: String) {
        pending = messageReference to workflowId
        requestedAt = System.currentTimeMillis()
    }

    /** Returns the workflow to start for this message, once. */
    @Synchronized
    fun consume(messageReference: String): String? {
        val (reference, workflowId) = pending ?: return null
        if (reference != messageReference) return null
        pending = null
        return workflowId.takeIf { System.currentTimeMillis() - requestedAt < MAX_AGE_MILLIS }
    }

    private const val MAX_AGE_MILLIS = 60_000L
}
