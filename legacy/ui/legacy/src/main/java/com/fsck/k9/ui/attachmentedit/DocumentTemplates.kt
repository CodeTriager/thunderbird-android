package com.fsck.k9.ui.attachmentedit

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * A learned document: how to recognize it (characteristic lines of its text) and where its fields go.
 *
 * Each field remembers the nearest piece of text (its "anchor", e.g. "Unterschrift Antragsteller") and its offset from
 * it. On a new copy of the document — another PDF, a scan or a photo — the anchor is searched again and the field is
 * placed relative to where it is found, so it still lands right when the layout shifts a little.
 */
@Serializable
data class DocumentTemplate(
    val id: String,
    val name: String,
    val createdAt: Long,
    /** Normalized characteristic lines of the document. */
    val fingerprint: List<String>,
    /** Width / height of each page when the template was made. */
    val pageAspects: List<Float>,
    val fields: List<TemplateField>,
)

@Serializable
data class TemplateField(
    val page: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val content: ElementContent,
    val anchor: TemplateAnchor?,
)

/** The text next to a field: normalized words, where they were, and the field's offset from them. */
@Serializable
data class TemplateAnchor(
    val text: String,
    val wordCount: Int,
    val box: TextBox,
    val dx: Float,
    val dy: Float,
)

/** A field placed on a document by [TemplateMatcher.apply]. */
data class PlacedField(
    val page: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val content: ElementContent,
    val anchored: Boolean,
    /** The value was read from the document but could not be read reliably (e.g. handwriting): ask the user. */
    val needsConfirm: Boolean = false,
)

/** Templates are kept in a private file of the app, on this device only. */
class TemplateStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "attachment_edit/templates.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(DocumentTemplate.serializer())

    @Synchronized
    fun all(): List<DocumentTemplate> {
        if (!file.exists()) return emptyList()
        return runCatching { json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(template: DocumentTemplate) {
        write(all().filterNot { it.id == template.id || it.name.equals(template.name, ignoreCase = true) } + template)
    }

    @Synchronized
    fun delete(id: String) {
        write(all().filterNot { it.id == id })
    }

    private fun write(templates: List<DocumentTemplate>) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(json.encodeToString(serializer, templates))
        temp.renameTo(file)
    }
}

/** Result of matching a document against the stored templates. */
data class TemplateMatch(val template: DocumentTemplate, val score: Float)

@Suppress("TooManyFunctions", "MagicNumber")
object TemplateMatcher {
    private const val FINGERPRINT_LINES = 40
    private const val MIN_FINGERPRINT_CHARS = 6
    private const val LINE_SIMILARITY = 0.8f
    private const val ANCHOR_SIMILARITY = 0.72f
    private const val MIN_SCORE = 0.4f
    private const val MAX_ANCHOR_WORDS = 4
    private const val OTHER_PAGE_PENALTY = 0.08f

    /** OCR words below this confidence (often handwriting or stamps) are not used to recognize a document. */
    private const val MIN_ANCHOR_CONFIDENCE = 60f

    /** A horizontal gap wider than this many line heights separates two columns. */
    private const val COLUMN_GAP = 2.5f

    // region creating

    fun createTemplate(
        name: String,
        elements: List<PageElement>,
        text: DocumentText,
        pageAspects: List<Float>,
    ): DocumentTemplate {
        // Values that change from copy to copy (what fields read from the document) must not become anchors.
        val sources = elements.mapNotNull { ((it.content as? ElementContent.Text)?.source) }
        fun isVariable(page: Int, word: TextWord) =
            word.confidence < MIN_ANCHOR_CONFIDENCE ||
                sources.any { it.page == page && overlaps(it.box, word.box) }
        val reliableLines = text.lines.map { line ->
            line.copy(words = line.words.filterNot { isVariable(line.page, it) })
        }.filter { it.words.isNotEmpty() }

        val fingerprint = reliableLines
            .map { normalize(it.text) }
            .filter { it.length >= MIN_FINGERPRINT_CHARS && it.any(Char::isLetter) }
            .distinct()
            .sortedByDescending { it.length.coerceAtMost(40) }
            .take(FINGERPRINT_LINES)
        val fields = elements.map { element ->
            val pageLines = reliableLines.filter { it.page == element.page }
            val box = TextBox(element.x, element.y, element.x + element.width, element.y + element.height)
            val content = element.content.let { c ->
                val source = (c as? ElementContent.Text)?.source
                if (c is ElementContent.Text && source != null) {
                    c.copy(source = source.copy(anchor = anchorFor(source.box, reliableLines.filter { it.page == source.page })))
                } else {
                    c
                }
            }
            TemplateField(
                page = element.page,
                x = element.x,
                y = element.y,
                width = element.width,
                height = element.height,
                content = content,
                anchor = anchorFor(box, pageLines),
            )
        }
        return DocumentTemplate(
            id = UUID.randomUUID().toString(),
            name = name,
            createdAt = System.currentTimeMillis(),
            fingerprint = fingerprint,
            pageAspects = pageAspects,
            fields = fields,
        )
    }

    /** The words closest to a box (labels are usually just below, above or left of a field). */
    private fun anchorFor(target: TextBox, lines: List<TextLine>): TemplateAnchor? {
        var best: Pair<List<TextWord>, Float>? = null
        for (segment in lines.flatMap { segments(it.words) }) {
            val windows = windowsOf(segment, MAX_ANCHOR_WORDS)
            for (window in windows) {
                val normalized = normalize(window.joinToString(" ") { it.text })
                if (normalized.count(Char::isLetter) < 3) continue
                val box = window.map { it.box }.reduce(TextBox::union)
                // Prefer longer, more distinctive anchors a little.
                val distance = gap(target, box) - normalized.length.coerceAtMost(24) * 0.0004f
                if (best == null || distance < best.second) best = window to distance
            }
        }
        val words = best?.first ?: return null
        val box = words.map { it.box }.reduce(TextBox::union)
        return TemplateAnchor(
            text = normalize(words.joinToString(" ") { it.text }),
            wordCount = words.size,
            box = box,
            dx = target.left - box.left,
            dy = target.top - box.top,
        )
    }

    private fun overlaps(a: TextBox, b: TextBox): Boolean =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    // endregion

    // region matching

    /** The best matching template, if the document looks like one of them. */
    fun findMatch(templates: List<DocumentTemplate>, text: DocumentText): TemplateMatch? {
        if (text.lines.isEmpty()) return null
        val candidates = text.lines.flatMap { line -> windowTexts(line) }
            .groupBy { it.count { c -> c == ' ' } + 1 }
            .mapValues { it.value.toSet() }
        return templates
            .map { TemplateMatch(it, score(it, candidates)) }
            .filter { it.score >= MIN_SCORE }
            .maxByOrNull { it.score }
    }

    private fun score(template: DocumentTemplate, candidates: Map<Int, Set<String>>): Float {
        if (template.fingerprint.isEmpty()) return 0f
        val found = template.fingerprint.count { line ->
            val words = line.count { it == ' ' } + 1
            (words - 1..words + 1).any { size ->
                val group = candidates[size].orEmpty()
                line in group || group.any { similarity(line, it) >= LINE_SIMILARITY }
            }
        }
        return found.toFloat() / template.fingerprint.size
    }

    /** Normalized text of the whole line and of its word windows (OCR often merges or splits lines). */
    private fun windowTexts(line: TextLine): List<String> {
        val words = line.words.map { normalize(it.text) }.filter { it.isNotEmpty() }
        val result = mutableListOf(words.joinToString(" "))
        if (words.size > 2) {
            for (size in 2 until words.size) {
                for (start in 0..words.size - size) result += words.subList(start, start + size).joinToString(" ")
            }
        }
        return result
    }

    // endregion

    // region applying

    /**
     * Places the template's fields on a document: next to their anchor text where it is found, otherwise at the
     * position they had in the template.
     */
    fun apply(
        template: DocumentTemplate,
        text: DocumentText,
        pageAspects: List<Float>,
        today: Date = Date(),
    ): List<PlacedField> {
        val dateFormat = SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY)
        return template.fields.mapNotNull { field ->
            var needsConfirm = false
            val content = when (val c = field.content) {
                is ElementContent.Text -> when {
                    c.source != null -> {
                        val source = c.source
                        val sourceBox = place(template, source.anchor, source.page, source.box, text, pageAspects)
                        if (sourceBox == null) {
                            needsConfirm = true
                            c.copy(text = placeholder(source.kind))
                        } else {
                            val reading = FieldSources.read(text, sourceBox.first, sourceBox.second, source.kind)
                            needsConfirm = reading.needsConfirm
                            c.copy(
                                text = reading.value ?: placeholder(source.kind),
                                source = source.copy(page = sourceBox.first, box = sourceBox.second),
                            )
                        }
                    }
                    c.isDate -> c.copy(text = dateFormat.format(today))
                    else -> c
                }
                else -> c
            }
            val fieldBox = TextBox(field.x, field.y, field.x + field.width, field.y + field.height)
            val placed = place(template, field.anchor, field.page, fieldBox, text, pageAspects)
            when {
                placed != null -> PlacedField(
                    page = placed.first,
                    x = placed.second.left,
                    y = placed.second.top,
                    width = placed.second.width,
                    height = placed.second.height,
                    content = content,
                    anchored = true,
                    needsConfirm = needsConfirm,
                )
                field.page < pageAspects.size -> PlacedField(
                    page = field.page,
                    x = field.x,
                    y = field.y,
                    width = field.width,
                    height = field.height,
                    content = content,
                    anchored = false,
                    needsConfirm = needsConfirm,
                )
                else -> null
            }
        }
    }

    fun placeholder(kind: SourceKind): String = if (kind == SourceKind.DATE) "__.__.____" else "…"

    /** Where a box of the template lands on the new document, following its anchor text. */
    @Suppress("LongParameterList")
    private fun place(
        template: DocumentTemplate,
        anchor: TemplateAnchor?,
        page: Int,
        box: TextBox,
        text: DocumentText,
        pageAspects: List<Float>,
    ): Pair<Int, TextBox>? {
        anchor ?: return null
        val (newPage, anchorBox) = locate(anchor, page, text) ?: return null
        val oldAspect = template.pageAspects.getOrElse(page) { 1f }
        val newAspect = pageAspects.getOrElse(newPage) { oldAspect }
        val scaleX = (anchorBox.width / anchor.box.width).coerceIn(0.5f, 2f)
        val scaleY = scaleX * newAspect / oldAspect
        val left = anchorBox.left + anchor.dx * scaleX
        val top = anchorBox.top + anchor.dy * scaleY
        return newPage to TextBox(left, top, left + box.width * scaleX, top + box.height * scaleY)
    }

    private fun locate(anchor: TemplateAnchor, preferredPage: Int, text: DocumentText): Pair<Int, TextBox>? {
        var best: Triple<Int, TextBox, Float>? = null
        for (line in text.lines) {
            val sizes = (anchor.wordCount - 1..anchor.wordCount + 1).filter { it >= 1 }
            for (size in sizes) {
                for (window in segments(line.words).flatMap { windowsOf(it, size, exactSize = true) }) {
                    val similarity = similarity(anchor.text, normalize(window.joinToString(" ") { it.text })) -
                        if (line.page == preferredPage) 0f else OTHER_PAGE_PENALTY
                    if (similarity >= ANCHOR_SIMILARITY && (best == null || similarity > best.third)) {
                        best = Triple(line.page, window.map { it.box }.reduce(TextBox::union), similarity)
                    }
                }
            }
        }
        return best?.let { it.first to it.second }
    }

    // endregion

    // region text helpers

    fun normalize(text: String): String = text
        .lowercase(Locale.GERMAN)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

    /** 1 for equal strings, 0 for completely different ones (normalized Levenshtein distance). */
    fun similarity(a: String, b: String): Float {
        if (a == b) return 1f
        if (a.isEmpty() || b.isEmpty()) return 0f
        val longer = maxOf(a.length, b.length)
        if (kotlin.math.abs(a.length - b.length).toFloat() / longer > 1f - LINE_SIMILARITY.coerceAtMost(ANCHOR_SIMILARITY)) {
            return 0f
        }
        return 1f - levenshtein(a, b).toFloat() / longer
    }

    private fun levenshtein(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    private fun windowsOf(words: List<TextWord>, maxSize: Int, exactSize: Boolean = false): List<List<TextWord>> {
        val result = mutableListOf<List<TextWord>>()
        val sizes = if (exactSize) listOf(maxSize) else (1..minOf(maxSize, words.size)).toList()
        for (size in sizes) {
            if (size > words.size) continue
            for (start in 0..words.size - size) result += words.subList(start, start + size)
        }
        return result
    }

    /**
     * Splits a line where words are far apart: OCR often joins labels of neighbouring columns ("Ort, Datum" and
     * "Unterschrift") into one line, but an anchor should not span both.
     */
    /** The column segment of [words] that contains [word]. */
    fun segmentOf(words: List<TextWord>, word: TextWord): List<TextWord> =
        segments(words).firstOrNull { word in it } ?: listOf(word)

    private fun segments(words: List<TextWord>): List<List<TextWord>> {
        if (words.size < 2) return listOf(words)
        val result = mutableListOf<List<TextWord>>()
        var current = mutableListOf(words.first())
        for (word in words.drop(1)) {
            val previous = current.last()
            val lineHeight = maxOf(previous.box.height, word.box.height)
            if (word.box.left - previous.box.right > lineHeight * COLUMN_GAP) {
                result += current
                current = mutableListOf()
            }
            current += word
        }
        result += current
        return result
    }

    /** Distance between two boxes (0 if they overlap); vertical gaps count a bit more than horizontal ones. */
    private fun gap(a: TextBox, b: TextBox): Float {
        val dx = maxOf(0f, maxOf(a.left, b.left) - minOf(a.right, b.right))
        val dy = maxOf(0f, maxOf(a.top, b.top) - minOf(a.bottom, b.bottom))
        return dx + dy * 1.5f
    }

    // endregion
}
