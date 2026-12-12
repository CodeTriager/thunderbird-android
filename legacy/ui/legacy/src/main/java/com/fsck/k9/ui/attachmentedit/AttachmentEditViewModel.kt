package com.fsck.k9.ui.attachmentedit

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Holds the editing session: which attachments are edited, the elements placed on each of them and the undo history.
 *
 * Nothing is written until [exportAll] runs; the originals are never changed.
 */
@Suppress("TooManyFunctions")
internal class AttachmentEditViewModel(application: Application) : AndroidViewModel(application) {

    enum class Stage { SELECT, EDIT, FINISH }

    sealed interface DocumentState {
        data object Loading : DocumentState
        data class Ready(val renderer: DocumentRenderer) : DocumentState
        data class Failed(val message: String?) : DocumentState
    }

    /** A template that was recognized and applied to a document, so it can be shown and removed again. */
    data class AppliedTemplate(val name: String, val elementIds: Set<Long>, val anchoredCount: Int)

    /** What saving a template achieved: how many fields were tied to nearby text, and whether text was found. */
    data class SavedTemplate(val name: String, val fieldCount: Int, val anchoredCount: Int, val hasText: Boolean)

    data class Exported(val attachmentIndex: Int, val file: AttachmentExporter.ExportedFile, val edited: Boolean)

    private val sessionDir = File(application.cacheDir, "attachment_edit/" + UUID.randomUUID().toString())
    private val exporter = AttachmentExporter(application)
    private var nextElementId = 1L
    private var initialized = false

    var attachments: List<EditableAttachment> = emptyList()
        private set

    var stage by mutableStateOf(Stage.SELECT)
        private set

    /** Attachments chosen on the selection screen (indices into [attachments]). */
    val selected = mutableStateListOf<Int>()

    /** The attachments being edited, in order. */
    var editingOrder by mutableStateOf(emptyList<Int>())
        private set

    var currentPosition by mutableStateOf(0)
        private set

    val elements = mutableStateMapOf<Int, List<PageElement>>()
    val documents = mutableStateMapOf<Int, DocumentState>()
    private val undoStacks = mutableMapOf<Int, ArrayDeque<List<PageElement>>>()
    var canUndo by mutableStateOf(false)
        private set

    var selectedElementId by mutableStateOf<Long?>(null)

    /** Unedited attachments to include when replying/forwarding. */
    val includeUnedited = mutableStateListOf<Int>()

    var isExporting by mutableStateOf(false)
        private set

    private val templateStore = TemplateStore(application)
    var templates by mutableStateOf(templateStore.all())
        private set

    /** Documents whose text is being read (OCR can take a few seconds). */
    val readingText = mutableStateMapOf<Int, Boolean>()
    val appliedTemplates = mutableStateMapOf<Int, AppliedTemplate>()
    val savedTemplates = mutableStateMapOf<Int, String>()
    var isSavingTemplate by mutableStateOf(false)
        private set
    private val textJobs = mutableMapOf<Int, Deferred<DocumentText>>()

    val currentAttachmentIndex: Int
        get() = editingOrder.getOrElse(currentPosition) { 0 }

    fun initialize(attachments: List<EditableAttachment>, startIndex: Int) {
        if (initialized) return
        initialized = true
        this.attachments = attachments
        selected.addAll(attachments.indices)
        if (startIndex in attachments.indices) {
            startEditing(listOf(startIndex))
        } else if (attachments.size == 1) {
            startEditing(listOf(0))
        } else {
            stage = Stage.SELECT
        }
    }

    fun toggleSelected(index: Int) {
        if (index in selected) selected.remove(index) else selected.add(index)
    }

    fun selectAll(all: Boolean) {
        selected.clear()
        if (all) selected.addAll(attachments.indices)
    }

    fun startEditing(indices: List<Int>) {
        if (indices.isEmpty()) return
        editingOrder = indices.sorted()
        currentPosition = 0
        includeUnedited.clear()
        includeUnedited.addAll(editingOrder)
        stage = Stage.EDIT
        editingOrder.forEach(::ensureLoaded)
    }

    fun showDocument(position: Int) {
        if (position in editingOrder.indices) {
            currentPosition = position
            selectedElementId = null
            updateCanUndo()
        }
    }

    /** "Weiter": next document, or the finish screen after the last one. */
    fun next() {
        selectedElementId = null
        if (currentPosition < editingOrder.lastIndex) {
            showDocument(currentPosition + 1)
        } else {
            stage = Stage.FINISH
        }
    }

    fun backToEditing() {
        stage = Stage.EDIT
    }

    fun backToSelection() {
        selectedElementId = null
        stage = Stage.SELECT
    }

    /** Width divided by height of [page] of the current document (1 if it is not loaded). */
    fun pageAspect(page: Int): Float {
        val state = documents[currentAttachmentIndex] as? DocumentState.Ready ?: return 1f
        return state.renderer.aspectRatio(page)
    }

    fun hasChanges(): Boolean = elements.values.any { it.isNotEmpty() }

    fun isEdited(index: Int): Boolean = !elements[index].isNullOrEmpty()

    fun toggleIncludeUnedited(index: Int) {
        if (index in includeUnedited) includeUnedited.remove(index) else includeUnedited.add(index)
    }

    // region elements

    fun elementsOf(index: Int): List<PageElement> = elements[index].orEmpty()

    @Suppress("LongParameterList")
    fun addElement(page: Int, centerX: Float, centerY: Float, width: Float, height: Float, content: ElementContent) {
        val index = currentAttachmentIndex
        pushUndo(index)
        val element = PageElement(
            id = nextElementId++,
            page = page,
            x = (centerX - width / 2).coerceIn(0f, (1f - width).coerceAtLeast(0f)),
            y = (centerY - height / 2).coerceIn(0f, (1f - height).coerceAtLeast(0f)),
            width = width,
            height = height,
            content = content,
        )
        elements[index] = elementsOf(index) + element
        selectedElementId = element.id
    }

    /** Call once when a drag/resize starts, so the whole gesture is one undo step. */
    fun beginChange() {
        pushUndo(currentAttachmentIndex)
    }

    /** Updates an element without creating an undo step (during a gesture). */
    fun updateElement(id: Long, transform: (PageElement) -> PageElement) {
        val index = currentAttachmentIndex
        elements[index] = elementsOf(index).map { if (it.id == id) transform(it) else it }
    }

    fun replaceContent(id: Long, content: ElementContent, width: Float) {
        pushUndo(currentAttachmentIndex)
        updateElement(id) { it.copy(content = content, width = width.coerceAtMost(1f)) }
    }

    fun deleteElement(id: Long) {
        val index = currentAttachmentIndex
        pushUndo(index)
        elements[index] = elementsOf(index).filterNot { it.id == id }
        if (selectedElementId == id) selectedElementId = null
    }

    fun undo() {
        val index = currentAttachmentIndex
        val stack = undoStacks[index] ?: return
        val previous = stack.removeLastOrNull() ?: return
        elements[index] = previous
        selectedElementId = null
        updateCanUndo()
    }

    private fun pushUndo(index: Int) {
        val stack = undoStacks.getOrPut(index) { ArrayDeque() }
        stack.addLast(elementsOf(index))
        if (stack.size > MAX_UNDO) stack.removeFirst()
        updateCanUndo()
    }

    private fun updateCanUndo() {
        canUndo = undoStacks[currentAttachmentIndex]?.isNotEmpty() == true
    }

    // endregion

    private fun ensureLoaded(index: Int) {
        if (documents[index] != null) return
        documents[index] = DocumentState.Loading
        viewModelScope.launch {
            documents[index] = try {
                val file = withContext(EditDispatchers.io) { copySource(index) }
                val renderer = withContext(EditDispatchers.io) { DocumentRenderer.open(file, attachments[index].kind) }
                DocumentState.Ready(renderer)
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                DocumentState.Failed(e.message)
            }
            if (documents[index] is DocumentState.Ready) applyMatchingTemplateLater(index)
        }
    }

    // region templates

    private fun applyMatchingTemplateLater(index: Int) {
        if (templates.isEmpty()) return
        viewModelScope.launch {
            val text = runCatching { documentText(index).await() }.getOrNull() ?: return@launch
            val renderer = readyRenderer(index) ?: return@launch
            val currentTemplates = templates
            val placed = withContext(EditDispatchers.render) {
                val match = TemplateMatcher.findMatch(currentTemplates, text) ?: return@withContext null
                match.template to TemplateMatcher.apply(match.template, text, pageAspects(renderer))
            } ?: return@launch
            val (template, fields) = placed
            // Never overwrite what the user already placed by hand.
            if (fields.isEmpty() || elementsOf(index).isNotEmpty()) return@launch
            pushUndo(index)
            val newElements = fields.map { field ->
                val width = field.width.coerceIn(0.01f, 1f)
                val height = field.height.coerceIn(0.005f, 1f)
                PageElement(
                    id = nextElementId++,
                    page = field.page.coerceIn(0, renderer.pageCount - 1),
                    x = field.x.coerceIn(0f, 1f - width),
                    y = field.y.coerceIn(0f, 1f - height),
                    width = width,
                    height = height,
                    content = field.content,
                )
            }
            elements[index] = elementsOf(index) + newElements
            appliedTemplates[index] = AppliedTemplate(
                name = template.name,
                elementIds = newElements.map { it.id }.toSet(),
                anchoredCount = fields.count { it.anchored },
            )
        }
    }

    /** Removes the fields a recognized template inserted. */
    fun removeAppliedTemplate(index: Int) {
        val applied = appliedTemplates.remove(index) ?: return
        pushUndo(index)
        elements[index] = elementsOf(index).filterNot { it.id in applied.elementIds }
        selectedElementId = null
    }

    fun dismissAppliedTemplate(index: Int) {
        appliedTemplates.remove(index)
    }

    /** Remembers the current document and its fields as a template for the next time it arrives. */
    suspend fun saveTemplate(index: Int, name: String): SavedTemplate? {
        val renderer = readyRenderer(index) ?: return null
        isSavingTemplate = true
        try {
            val text = runCatching { documentText(index).await() }.getOrElse { DocumentText(emptyList(), false) }
            val template = withContext(EditDispatchers.render) {
                TemplateMatcher.createTemplate(name, elementsOf(index), text, pageAspects(renderer))
            }
            withContext(EditDispatchers.io) { templateStore.save(template) }
            templates = templateStore.all()
            savedTemplates[index] = name
            return SavedTemplate(
                name = name,
                fieldCount = template.fields.size,
                anchoredCount = template.fields.count { it.anchor != null },
                hasText = template.fingerprint.isNotEmpty(),
            )
        } finally {
            isSavingTemplate = false
        }
    }

    fun deleteTemplate(id: String) {
        templateStore.delete(id)
        templates = templateStore.all()
    }

    private fun documentText(index: Int): Deferred<DocumentText> = textJobs.getOrPut(index) {
        viewModelScope.async {
            val renderer = requireNotNull(readyRenderer(index)) { "Document not loaded" }
            readingText[index] = true
            try {
                withContext(EditDispatchers.render) {
                    DocumentTextReader.read(getApplication(), sourceFile(index), attachments[index].kind, renderer)
                }
            } finally {
                readingText[index] = false
            }
        }
    }

    private fun readyRenderer(index: Int): DocumentRenderer? =
        (documents[index] as? DocumentState.Ready)?.renderer

    private fun pageAspects(renderer: DocumentRenderer): List<Float> =
        (0 until renderer.pageCount).map { renderer.aspectRatio(it) }

    // endregion

    private fun sourceFile(index: Int): File {
        val extension = when (attachments[index].kind) {
            EditableAttachment.Kind.PDF -> "pdf"
            EditableAttachment.Kind.JPEG -> "jpg"
            EditableAttachment.Kind.PNG -> "png"
        }
        return File(sessionDir, "source/$index.$extension")
    }

    private fun copySource(index: Int): File {
        val target = sourceFile(index)
        if (target.exists()) return target
        target.parentFile?.mkdirs()
        val resolver = getApplication<Application>().contentResolver
        val input = requireNotNull(resolver.openInputStream(attachments[index].uri)) { "Attachment not available" }
        input.use { stream -> target.outputStream().use { stream.copyTo(it) } }
        return target
    }

    /**
     * Writes the edited copies (and, if [includeUneditedFiles], copies of the unedited attachments the user kept).
     */
    suspend fun exportAll(suffix: String, includeUneditedFiles: Boolean): List<Exported> {
        isExporting = true
        try {
            return withContext(EditDispatchers.io) {
                val outputDir = File(sessionDir, "out/" + System.currentTimeMillis())
                val result = mutableListOf<Exported>()
                for (index in editingOrder) {
                    val attachment = attachments[index]
                    val edited = isEdited(index)
                    if (edited) {
                        val file = exporter.export(
                            source = copySource(index),
                            kind = attachment.kind,
                            elements = elementsOf(index),
                            outputDir = outputDir,
                            outputName = editedName(attachment.displayName, suffix),
                        )
                        result += Exported(index, file, edited = true)
                    } else if (includeUneditedFiles && index in includeUnedited) {
                        outputDir.mkdirs()
                        val target = File(outputDir, attachment.displayName.sanitizeFileName())
                        copySource(index).copyTo(target, overwrite = true)
                        val uri = AttachmentExporter.uriFor(getApplication(), target)
                        val file = AttachmentExporter.ExportedFile(target, uri, attachment.mimeType, target.name)
                        result += Exported(index, file, edited = false)
                    }
                }
                result
            }
        } finally {
            isExporting = false
        }
    }

    override fun onCleared() {
        documents.values.filterIsInstance<DocumentState.Ready>().forEach { runCatching { it.renderer.close() } }
        // Keep exported files around for the compose screen; the cache is cleaned up by the system.
        File(sessionDir, "source").deleteRecursively()
    }

    private fun editedName(displayName: String, suffix: String): String {
        val name = displayName.sanitizeFileName()
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) + suffix + name.substring(dot) else name + suffix
    }

    private fun String.sanitizeFileName(): String {
        return replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_").ifBlank { "attachment" }
    }

    private companion object {
        const val MAX_UNDO = 50
    }
}
