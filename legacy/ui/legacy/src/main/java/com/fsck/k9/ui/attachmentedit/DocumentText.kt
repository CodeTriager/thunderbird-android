package com.fsck.k9.ui.attachmentedit

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import kotlinx.serialization.Serializable

/** A rectangle relative to the displayed page (0..1, origin top left), like [PageElement]. */
@Serializable
data class TextBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun union(other: TextBox) = TextBox(
        minOf(left, other.left),
        minOf(top, other.top),
        maxOf(right, other.right),
        maxOf(bottom, other.bottom),
    )
}

@Serializable
data class TextWord(
    val text: String,
    val box: TextBox,
    /** OCR confidence 0..100; text from a PDF's text layer is certain. */
    val confidence: Float = 100f,
)

/** One line of text on a page, word by word, with positions. */
@Serializable
data class TextLine(val page: Int, val words: List<TextWord>) {
    val text: String get() = words.joinToString(" ") { it.text }
    val box: TextBox get() = words.map { it.box }.reduce(TextBox::union)
}

/** The text of a document with positions, read from the PDF itself or recognized (OCR) on scans and photos. */
data class DocumentText(val lines: List<TextLine>, val usedOcr: Boolean)

/** Recognizes text on a rendered page. Tesseract on the device; replaceable in tests (native code can't run there). */
internal fun interface TextRecognizer {
    fun recognize(bitmap: Bitmap, page: Int): List<TextLine>
}

internal object DocumentTextReader {
    /** Pages with less text than this in the PDF are treated as scans and recognized with OCR. */
    private const val MIN_PDF_CHARS = 25
    private const val OCR_WIDTH = 2000
    private const val OCR_MAX_PAGES = 6

    var recognizerFactory: (Context) -> TextRecognizer = { TesseractRecognizer(it) }

    suspend fun read(
        context: Context,
        file: File,
        kind: EditableAttachment.Kind,
        renderer: DocumentRenderer,
    ): DocumentText {
        val lines = mutableListOf<TextLine>()
        var usedOcr = false
        val pdfLines = if (kind == EditableAttachment.Kind.PDF) readPdf(context, file) else emptyList()
        val recognizer by lazy { recognizerFactory(context) }
        for (page in 0 until renderer.pageCount) {
            val onPage = pdfLines.filter { it.page == page }
            if (onPage.sumOf { it.text.length } >= MIN_PDF_CHARS) {
                lines += onPage
            } else if (page < OCR_MAX_PAGES) {
                val bitmap = renderer.render(page, OCR_WIDTH)
                lines += recognizer.recognize(bitmap, page)
                usedOcr = true
            }
        }
        return DocumentText(lines, usedOcr)
    }

    private fun readPdf(context: Context, file: File): List<TextLine> = runCatching {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDDocument.load(file).use { document ->
            val stripper = PositionStripper()
            stripper.sortByPosition = true
            stripper.getText(document)
            stripper.lines
        }
    }.getOrDefault(emptyList())

    /** Collects every word with its position instead of producing plain text. */
    private class PositionStripper : PDFTextStripper() {
        val lines = mutableListOf<TextLine>()
        private val currentWords = mutableListOf<TextWord>()

        override fun writeString(text: String, textPositions: List<TextPosition>) {
            val first = textPositions.firstOrNull() ?: return
            val last = textPositions.last()
            val pageWidth = first.pageWidth.takeIf { it > 0 } ?: return
            val pageHeight = first.pageHeight.takeIf { it > 0 } ?: return
            val height = textPositions.maxOf { maxOf(it.heightDir, it.fontSizeInPt * CAP_HEIGHT) }
            val baseline = textPositions.maxOf { it.yDirAdj }
            val box = TextBox(
                left = first.xDirAdj / pageWidth,
                top = (baseline - height) / pageHeight,
                right = (last.xDirAdj + last.widthDirAdj) / pageWidth,
                bottom = baseline / pageHeight,
            )
            text.split(' ').filter { it.isNotBlank() }.let { parts ->
                if (parts.size <= 1) {
                    currentWords += TextWord(text.trim(), box)
                } else {
                    // Split evenly; good enough for anchors.
                    val step = box.width / parts.size
                    parts.forEachIndexed { i, part ->
                        currentWords += TextWord(part, box.copy(left = box.left + i * step, right = box.left + (i + 1) * step))
                    }
                }
            }
        }

        override fun writeLineSeparator() {
            flush()
        }

        override fun writePageEnd() {
            flush()
            super.writePageEnd()
        }

        private fun flush() {
            if (currentWords.isNotEmpty()) {
                lines += TextLine(currentPageNo - 1, currentWords.toList())
                currentWords.clear()
            }
        }

        private companion object {
            const val CAP_HEIGHT = 0.7f
        }
    }
}

/** On-device OCR with Tesseract (Apache 2.0); the German model ships with the app, nothing leaves the device. */
private class TesseractRecognizer(private val context: Context) : TextRecognizer {

    override fun recognize(bitmap: Bitmap, page: Int): List<TextLine> {
        val api = TessBaseAPI()
        try {
            if (!api.init(dataDir().absolutePath, LANGUAGE)) return emptyList()
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            api.setImage(bitmap)
            api.getUTF8Text() // runs the recognition
            val iterator = api.getResultIterator() ?: return emptyList()
            val lines = mutableListOf<TextLine>()
            var words = mutableListOf<TextWord>()
            val width = bitmap.width.toFloat()
            val height = bitmap.height.toFloat()
            try {
                iterator.begin()
                do {
                    if (iterator.isAtBeginningOf(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE) && words.isNotEmpty()) {
                        lines += TextLine(page, words)
                        words = mutableListOf()
                    }
                    val text = iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)?.trim().orEmpty()
                    val rect = iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                    if (text.isNotEmpty() && rect != null) {
                        words += TextWord(
                            text,
                            TextBox(rect.left / width, rect.top / height, rect.right / width, rect.bottom / height),
                            iterator.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD),
                        )
                    }
                } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
            } finally {
                iterator.delete()
            }
            if (words.isNotEmpty()) lines += TextLine(page, words)
            return lines
        } finally {
            api.recycle()
        }
    }

    /** Tesseract needs the model as a file: copy it from the assets once. */
    private fun dataDir(): File {
        val root = File(context.filesDir, "ocr")
        val model = File(root, "tessdata/$LANGUAGE.traineddata")
        if (!model.exists()) {
            model.parentFile?.mkdirs()
            val temp = File(model.parentFile, model.name + ".tmp")
            context.assets.open("tessdata/$LANGUAGE.traineddata").use { input ->
                temp.outputStream().use { input.copyTo(it) }
            }
            temp.renameTo(model)
        }
        return root
    }

    private companion object {
        const val LANGUAGE = "deu"
    }
}
