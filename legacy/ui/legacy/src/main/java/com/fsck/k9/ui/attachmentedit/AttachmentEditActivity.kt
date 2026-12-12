package com.fsck.k9.ui.attachmentedit

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.text.InputType
import android.view.ViewGroup
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.fsck.k9.activity.MessageCompose
import com.fsck.k9.ui.R
import com.fsck.k9.ui.base.BaseActivity
import com.fsck.k9.ui.workflow.SendMode
import com.fsck.k9.ui.workflow.Workflow
import com.fsck.k9.ui.workflow.WorkflowActivity
import com.fsck.k9.ui.workflow.WorkflowFile
import com.fsck.k9.ui.workflow.WorkflowLauncher
import com.fsck.k9.ui.workflow.WorkflowOutput
import com.fsck.k9.ui.workflow.WorkflowRun
import com.fsck.k9.ui.workflow.WorkflowStore
import com.fsck.k9.ui.workflow.WorkflowViewModel
import com.fsck.k9.ui.workflow.workflowOutputLabel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.thunderbird.components.ui.bolt.atom.Surface
import net.thunderbird.core.ui.theme.api.FeatureThemeProvider
import org.koin.android.ext.android.inject

/**
 * Lets the user place text, dates, check marks and a (stored) signature on PDF and image attachments, then send the
 * edited copies as a reply, forward them or save them to the device. The original attachments are never changed.
 */
@Suppress("TooManyFunctions")
class AttachmentEditActivity : BaseActivity() {
    private val themeProvider: FeatureThemeProvider by inject()
    private val viewModel: AttachmentEditViewModel by viewModels()
    private val signatureStore by lazy { SignatureStore(this) }

    private var signatureTarget by mutableStateOf<InsertTarget?>(null)
    private val workflowStore by lazy { WorkflowStore(this) }
    private var workflowRun: WorkflowRun? = null
    private var workflow: Workflow? = null
    private var preparedOutputs by mutableStateOf<Set<String>>(emptySet())
    private var pendingSaveFiles: List<AttachmentExporter.ExportedFile> = emptyList()

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        val files = pendingSaveFiles
        pendingSaveFiles = emptyList()
        if (treeUri != null && files.isNotEmpty()) {
            lifecycleScope.launch { saveToTree(treeUri, files) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val attachments = IntentCompat.getParcelableArrayListExtra(
            intent,
            EXTRA_ATTACHMENTS,
            EditableAttachment::class.java,
        ).orEmpty()
        if (attachments.isEmpty()) {
            finish()
            return
        }
        viewModel.initialize(attachments, intent.getIntExtra(EXTRA_START_INDEX, -1))
        val canReply = intent.getStringExtra(EXTRA_MESSAGE_REFERENCE) != null
        workflowRun = IntentCompat.getParcelableExtra(intent, EXTRA_WORKFLOW_RUN, WorkflowRun::class.java)
        workflow = workflowRun?.let { workflowStore.get(it.workflowId) }
        workflowRun?.let { run ->
            preparedOutputs = workflowStore.doneFor(run.messageReference, run.workflowId)?.preparedOutputs.orEmpty().toSet()
        }

        setContent {
            themeProvider.WithTheme {
                BackHandler { handleBack() }
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                        when (viewModel.stage) {
                            AttachmentEditViewModel.Stage.SELECT -> SelectScreen(viewModel, onClose = ::confirmClose)
                            AttachmentEditViewModel.Stage.EDIT -> EditorScreen(
                                viewModel = viewModel,
                                onClose = ::confirmClose,
                                onToolSelected = ::onToolSelected,
                                onEditText = { element, _ -> editText(element) },
                            )
                            AttachmentEditViewModel.Stage.FINISH -> FinishScreen(
                                viewModel = viewModel,
                                canReply = canReply,
                                onReply = { export { files -> openCompose(files, MessageCompose.ACTION_REPLY) } },
                                onForward = { export { files -> openCompose(files, MessageCompose.ACTION_FORWARD) } },
                                onSave = { export(::save) },
                                onSaveTemplate = ::saveTemplate,
                                onManageTemplates = ::manageTemplates,
                                workflow = workflowFinish(),
                            )
                        }
    
                        viewModel.pendingConfirms.firstOrNull()?.let { confirm ->
                            SourceConfirmDialog(
                                confirm = confirm,
                                fileName = viewModel.attachments[confirm.attachmentIndex].displayName,
                                onConfirm = { value -> viewModel.confirmSource(confirm, value) },
                                onSkip = { viewModel.skipConfirm(confirm) },
                            )
                        }

                        signatureTarget?.let { target ->
                            SignatureSheet(
                                store = signatureStore,
                                onDismiss = { signatureTarget = null },
                                onInsert = { signature, color ->
                                    signatureTarget = null
                                    insertSignature(target, signature, color)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.reloadTemplates()
    }

    private fun workflowFinish(): WorkflowFinish? {
        val workflow = workflow ?: return null
        val run = workflowRun ?: return null
        val sender = run.senderName.ifBlank { run.senderEmail }
        return WorkflowFinish(
            name = workflow.name,
            outputs = workflow.outputs.map { it to workflowOutputLabel(this, it, sender) },
            prepared = preparedOutputs,
            onPrepare = ::prepareWorkflowEmail,
            onDone = ::finish,
        )
    }

    /** Exports the documents and opens the email the workflow prepares; the editor stays open for the next one. */
    private fun prepareWorkflowEmail(output: WorkflowOutput) {
        val workflow = workflow ?: return
        val run = workflowRun ?: return
        export { exported ->
            val forward = output.mode == SendMode.FORWARD
            val attached = if (forward) exported.filter { it.edited } else exported
            val files = attached.map { WorkflowFile(it.file.uri, it.file.mimeType, it.file.displayName) }
            val replaced = if (forward) {
                val sent = exported.filter { !it.edited }.map { it.attachmentIndex }.toSet()
                viewModel.editingOrder
                    .filter { index -> viewModel.isEdited(index) || index !in sent }
                    .map { index -> viewModel.attachments[index].uri }
            } else {
                emptyList()
            }
            workflowStore.markPrepared(run.messageReference, workflow.id, output.id, workflow.outputs.map { it.id })
            preparedOutputs = preparedOutputs + output.id
            startActivity(WorkflowLauncher.composeIntent(this, run, output, files, replaced))
        }
    }

    private fun handleBack() {
        when (viewModel.stage) {
            AttachmentEditViewModel.Stage.FINISH -> viewModel.backToEditing()
            AttachmentEditViewModel.Stage.EDIT -> {
                if (viewModel.attachments.size > 1 && !viewModel.hasChanges()) {
                    viewModel.backToSelection()
                } else {
                    confirmClose()
                }
            }
            AttachmentEditViewModel.Stage.SELECT -> finish()
        }
    }

    private fun confirmClose() {
        if (!viewModel.hasChanges()) {
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.attachment_edit_discard_title)
            .setMessage(R.string.attachment_edit_discard_message)
            .setPositiveButton(R.string.attachment_edit_discard_confirm) { _, _ -> finish() }
            .setNegativeButton(R.string.attachment_edit_discard_cancel, null)
            .show()
    }

    private fun onToolSelected(tool: EditTool, target: InsertTarget) {
        when (tool) {
            EditTool.TEXT -> askForField(current = null) { choice ->
                when (choice) {
                    is FieldChoice.Fixed -> insertText(target, choice.text)
                    FieldChoice.Today -> insertText(target, today(), isDate = true)
                    is FieldChoice.FromDocument -> {
                        insertText(target, TemplateMatcher.placeholder(choice.kind))
                        viewModel.selectedElementId?.let { viewModel.startSourcePick(it, choice.kind) }
                    }
                }
            }
            EditTool.DATE -> insertText(
                target,
                today(),
                isDate = true,
            )
            EditTool.SIGNATURE -> signatureTarget = target
            EditTool.CHECK -> insertMark(target, ElementContent.CheckMark(INK_COLOR))
            EditTool.CROSS -> insertMark(target, ElementContent.Cross(INK_COLOR))
        }
    }

    private fun insertText(target: InsertTarget, text: String, isDate: Boolean = false) {
        val height = TEXT_HEIGHT
        val width = textWidth(text, height, target.pageAspect)
        viewModel.addElement(
            page = target.page,
            centerX = target.centerX,
            centerY = target.centerY,
            width = width,
            height = height,
            content = ElementContent.Text(text, INK_COLOR, isDate),
        )
    }

    private fun insertMark(target: InsertTarget, content: ElementContent) {
        val width = MARK_WIDTH
        viewModel.addElement(target.page, target.centerX, target.centerY, width, width * target.pageAspect, content)
    }

    private fun insertSignature(target: InsertTarget, signature: StoredSignature, color: Int) {
        var width = SIGNATURE_WIDTH
        var height = width * target.pageAspect / signature.aspectRatio
        if (height > SIGNATURE_MAX_HEIGHT) {
            width *= SIGNATURE_MAX_HEIGHT / height
            height = SIGNATURE_MAX_HEIGHT
        }
        viewModel.addElement(
            page = target.page,
            centerX = target.centerX,
            centerY = target.centerY,
            width = width,
            height = height,
            content = ElementContent.Signature(signature.strokes, color),
        )
    }

    private fun editText(element: PageElement) {
        val content = element.content as? ElementContent.Text ?: return
        val pageAspect = viewModel.pageAspect(element.page)
        fun update(newContent: ElementContent.Text) = viewModel.replaceContent(
            id = element.id,
            content = newContent,
            width = textWidth(newContent.text, element.height, pageAspect),
        )
        askForField(current = content) { choice ->
            when (choice) {
                is FieldChoice.Fixed -> update(content.copy(text = choice.text, isDate = false, source = null))
                FieldChoice.Today -> update(content.copy(text = today(), isDate = true, source = null))
                is FieldChoice.FromDocument -> viewModel.startSourcePick(element.id, choice.kind)
            }
        }
    }

    private fun today(): String = SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY).format(Date())

    /** What a text field contains. */
    private sealed interface FieldChoice {
        data class Fixed(val text: String) : FieldChoice
        data object Today : FieldChoice
        data class FromDocument(val kind: SourceKind) : FieldChoice
    }

    /** Text dialog with the field type: fixed text, today's date, or a date/text taken from the document. */
    @Suppress("LongMethod")
    private fun askForField(current: ElementContent.Text?, onResult: (FieldChoice) -> Unit) {
        val density = resources.displayMetrics.density
        val padding = (density * DIALOG_PADDING_DP).toInt()
        val input = TextInputEditText(this).apply {
            setText(if (current?.source == null && current?.isDate != true) current?.text.orEmpty() else "")
            setSelection(text?.length ?: 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val inputLayout = TextInputLayout(this).apply {
            hint = getString(R.string.attachment_edit_text_hint)
            addView(input)
        }
        val options = listOf(
            R.string.attachment_edit_field_fixed,
            R.string.attachment_edit_field_today,
            R.string.attachment_edit_field_doc_date,
            R.string.attachment_edit_field_doc_text,
        )
        val group = RadioGroup(this)
        val buttons = options.map { label ->
            RadioButton(this).apply {
                id = View.generateViewId()
                text = getString(label)
                group.addView(this)
            }
        }
        val initial = when {
            current?.source?.kind == SourceKind.DATE -> 2
            current?.source?.kind == SourceKind.TEXT -> 3
            current?.isDate == true -> 1
            else -> 0
        }
        group.setOnCheckedChangeListener { _, checkedId -> inputLayout.isEnabled = checkedId == buttons[0].id }
        group.check(buttons[initial].id)
        inputLayout.isEnabled = initial == 0
        val hint = TextView(this).apply {
            text = getString(R.string.attachment_edit_field_doc_info)
            setPadding(0, padding / 3, 0, 0)
            alpha = 0.7f
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
            addView(inputLayout, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(group)
            addView(hint)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.attachment_edit_text_title)
            .setView(ScrollView(this).apply { addView(container) })
            .setPositiveButton(R.string.attachment_edit_text_ok) { _, _ ->
                when (buttons.indexOfFirst { it.id == group.checkedRadioButtonId }) {
                    0 -> input.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { onResult(FieldChoice.Fixed(it)) }
                    1 -> onResult(FieldChoice.Today)
                    2 -> onResult(FieldChoice.FromDocument(SourceKind.DATE))
                    3 -> onResult(FieldChoice.FromDocument(SourceKind.TEXT))
                }
            }
            .setNegativeButton(R.string.attachment_edit_discard_cancel, null)
            .show()
        if (initial == 0) input.requestFocus()
    }

    /** Width relative to the page so the text keeps its natural proportions at the given relative height. */
    private fun textWidth(text: String, height: Float, pageAspect: Float): Float {
        return (height * ElementPainter.textAspectRatio(text) / pageAspect).coerceIn(MIN_TEXT_WIDTH, 1f)
    }

    private fun saveTemplate(index: Int) {
        val suggestion = viewModel.appliedTemplates[index]?.name
            ?: viewModel.attachments[index].displayName.substringBeforeLast('.').replace('_', ' ')
        askForText(
            initial = suggestion,
            titleRes = R.string.attachment_edit_template_name_title,
            hintRes = R.string.attachment_edit_template_name_hint,
        ) { name ->
            val existing = viewModel.templates.firstOrNull { it.name.equals(name, ignoreCase = true) }
            if (existing == null) {
                storeTemplate(index, name)
            } else {
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.attachment_edit_template_replace_title, existing.name))
                    .setMessage(R.string.attachment_edit_template_replace_message)
                    .setPositiveButton(R.string.attachment_edit_template_replace) { _, _ -> storeTemplate(index, name) }
                    .setNeutralButton(R.string.attachment_edit_template_other_name) { _, _ -> saveTemplate(index) }
                    .setNegativeButton(R.string.attachment_edit_discard_cancel, null)
                    .show()
            }
        }
    }

    private fun storeTemplate(index: Int, name: String) {
        lifecycleScope.launch {
            val result = runCatching { viewModel.saveTemplate(index, name) }.getOrNull()
            val message = when {
                result == null -> getString(R.string.attachment_edit_template_save_failed)
                !result.hasText -> getString(R.string.attachment_edit_template_saved_no_text, result.name)
                else -> resources.getQuantityString(
                    R.plurals.attachment_edit_template_saved,
                    result.anchoredCount,
                    result.name,
                    result.anchoredCount,
                    result.fieldCount,
                )
            }
            Toast.makeText(this@AttachmentEditActivity, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun manageTemplates() {
        startActivity(WorkflowActivity.createIntent(this, WorkflowViewModel.Tab.TEMPLATES))
    }

    private fun askForText(
        initial: String,
        titleRes: Int = R.string.attachment_edit_text_title,
        hintRes: Int = R.string.attachment_edit_text_hint,
        onResult: (String) -> Unit,
    ) {
        val input = TextInputEditText(this).apply {
            setText(initial)
            setSelection(initial.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val layout = TextInputLayout(this).apply {
            hint = getString(hintRes)
            addView(input)
        }
        val padding = (resources.displayMetrics.density * DIALOG_PADDING_DP).toInt()
        val container = FrameLayout(this).apply {
            setPadding(padding, padding / 2, padding, 0)
            addView(layout, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setView(container)
            .setPositiveButton(R.string.attachment_edit_text_ok) { _, _ ->
                val text = input.text?.toString()?.trim().orEmpty()
                if (text.isNotEmpty()) onResult(text)
            }
            .setNegativeButton(R.string.attachment_edit_discard_cancel, null)
            .show()
        input.requestFocus()
    }

    private fun export(onExported: (List<AttachmentViewModelResult>) -> Unit) {
        if (viewModel.isExporting) return
        lifecycleScope.launch {
            val result = runCatching {
                viewModel.exportAll(getString(R.string.attachment_edit_file_suffix), includeUneditedFiles = true)
            }
            result.onSuccess { exported ->
                if (exported.isEmpty()) {
                    Toast.makeText(this@AttachmentEditActivity, R.string.attachment_edit_nothing, Toast.LENGTH_SHORT)
                        .show()
                } else {
                    onExported(exported)
                }
            }.onFailure {
                Toast.makeText(this@AttachmentEditActivity, R.string.attachment_edit_export_failed, Toast.LENGTH_LONG)
                    .show()
            }
        }
    }

    private fun openCompose(exported: List<AttachmentViewModelResult>, action: String) {
        val reference = intent.getStringExtra(EXTRA_MESSAGE_REFERENCE) ?: return
        val intent = Intent(this, MessageCompose::class.java).apply {
            this.action = action
            putExtra(MessageCompose.EXTRA_MESSAGE_REFERENCE, reference)
            if (action == MessageCompose.ACTION_FORWARD) {
                // The forward already contains every original attachment; only add the edited copies and drop the
                // originals they replace (and the ones the user chose not to send).
                val added = exported.filter { it.edited }
                putParcelableArrayListExtra(MessageCompose.EXTRA_ADDITIONAL_ATTACHMENTS, ArrayList(added.map { it.file.uri }))
                putStringArrayListExtra(
                    MessageCompose.EXTRA_ADDITIONAL_ATTACHMENT_TYPES,
                    ArrayList(added.map { it.file.mimeType }),
                )
                val sent = exported.filter { !it.edited }.map { it.attachmentIndex }.toSet()
                val excluded = viewModel.editingOrder
                    .filter { index -> viewModel.isEdited(index) || index !in sent }
                    .map { index -> viewModel.attachments[index].uri }
                putParcelableArrayListExtra(MessageCompose.EXTRA_EXCLUDED_SOURCE_ATTACHMENTS, ArrayList(excluded))
            } else {
                putParcelableArrayListExtra(
                    MessageCompose.EXTRA_ADDITIONAL_ATTACHMENTS,
                    ArrayList(exported.map { it.file.uri }),
                )
                putStringArrayListExtra(
                    MessageCompose.EXTRA_ADDITIONAL_ATTACHMENT_TYPES,
                    ArrayList(exported.map { it.file.mimeType }),
                )
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
        finish()
    }

    private fun save(exported: List<AttachmentViewModelResult>) {
        val files = exported.map { it.file }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            lifecycleScope.launch {
                val saved = withContext(Dispatchers.IO) { files.count { saveToDownloads(it) } }
                reportSaved(saved, files.size)
            }
        } else {
            pendingSaveFiles = files
            pickFolder.launch(null)
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToDownloads(file: AttachmentExporter.ExportedFile): Boolean = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.displayName)
            put(MediaStore.Downloads.MIME_TYPE, file.mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = requireNotNull(contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        requireNotNull(contentResolver.openOutputStream(uri)).use { output ->
            file.file.inputStream().use { it.copyTo(output) }
        }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        contentResolver.update(uri, values, null, null)
        true
    }.getOrDefault(false)

    private suspend fun saveToTree(treeUri: Uri, files: List<AttachmentExporter.ExportedFile>) {
        val saved = withContext(Dispatchers.IO) {
            val folder = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
            files.count { file ->
                runCatching {
                    val target = requireNotNull(
                        DocumentsContract.createDocument(contentResolver, folder, file.mimeType, file.displayName),
                    )
                    requireNotNull(contentResolver.openOutputStream(target)).use { output ->
                        file.file.inputStream().use { it.copyTo(output) }
                    }
                    true
                }.getOrDefault(false)
            }
        }
        reportSaved(saved, files.size)
    }

    private fun reportSaved(saved: Int, total: Int) {
        val message = if (saved == total) {
            resources.getQuantityString(R.plurals.attachment_edit_saved, saved, saved)
        } else {
            getString(R.string.attachment_edit_save_failed)
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val EXTRA_ATTACHMENTS = "attachments"
        private const val EXTRA_START_INDEX = "start_index"
        private const val EXTRA_MESSAGE_REFERENCE = "message_reference"
        private const val EXTRA_WORKFLOW_RUN = "workflow_run"

        private const val INK_COLOR = 0xFF1B1D22.toInt()
        private const val TEXT_HEIGHT = 0.022f
        private const val MIN_TEXT_WIDTH = 0.03f
        private const val MARK_WIDTH = 0.045f
        private const val SIGNATURE_WIDTH = 0.35f
        private const val SIGNATURE_MAX_HEIGHT = 0.2f
        private const val DIALOG_PADDING_DP = 24

        /**
         * @param messageReference identity string of the message the attachments belong to; enables reply/forward.
         * @param startIndex open this attachment directly in the editor, or -1 to start with the selection.
         */
        fun createIntent(
            context: Context,
            attachments: List<EditableAttachment>,
            messageReference: String?,
            startIndex: Int = -1,
            workflowRun: WorkflowRun? = null,
        ): Intent {
            return Intent(context, AttachmentEditActivity::class.java).apply {
                putParcelableArrayListExtra(EXTRA_ATTACHMENTS, ArrayList(attachments))
                putExtra(EXTRA_MESSAGE_REFERENCE, messageReference)
                putExtra(EXTRA_START_INDEX, startIndex)
                workflowRun?.let { putExtra(EXTRA_WORKFLOW_RUN, it) }
            }
        }
    }
}

private typealias AttachmentViewModelResult = AttachmentEditViewModel.Exported
