package com.fsck.k9.ui.attachmentedit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.core.content.FileProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import kotlin.math.ceil
import kotlin.math.max

/**
 * Writes edited copies of attachments. The originals are never modified.
 *
 * PDFs keep their content; text is added as real PDF text and signatures/marks as vector lines, so the file stays
 * small and sharp. Images are re-encoded in their original format.
 */
internal class AttachmentExporter(private val context: Context) {

    data class ExportedFile(val file: File, val uri: Uri, val mimeType: String, val displayName: String)

    fun export(
        source: File,
        kind: EditableAttachment.Kind,
        elements: List<PageElement>,
        outputDir: File,
        outputName: String,
    ): ExportedFile {
        outputDir.mkdirs()
        val target = File(outputDir, outputName)
        when (kind) {
            EditableAttachment.Kind.PDF -> exportPdf(source, elements, target)
            EditableAttachment.Kind.JPEG -> exportImage(source, elements, target, Bitmap.CompressFormat.JPEG)
            EditableAttachment.Kind.PNG -> exportImage(source, elements, target, Bitmap.CompressFormat.PNG)
        }
        return ExportedFile(
            file = target,
            uri = uriFor(context, target),
            mimeType = mimeTypeOf(kind),
            displayName = outputName,
        )
    }

    private fun exportImage(source: File, elements: List<PageElement>, target: File, format: Bitmap.CompressFormat) {
        val bitmap = ImageLoader.load(source, maxLongSide = MAX_IMAGE_SIZE)
        val canvas = Canvas(bitmap)
        for (element in elements) {
            ElementPainter.draw(canvas, element, bitmap.width.toFloat(), bitmap.height.toFloat())
        }
        target.outputStream().use { bitmap.compress(format, JPEG_QUALITY, it) }
        bitmap.recycle()
    }

    private fun exportPdf(source: File, elements: List<PageElement>, target: File) {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDDocument.load(source).use { document ->
            if (document.isEncrypted) {
                // Documents that only restrict editing can be saved once the restriction is removed.
                document.isAllSecurityToBeRemoved = true
            }

            for ((pageIndex, pageElements) in elements.groupBy { it.page }) {
                if (pageIndex !in 0 until document.numberOfPages) continue
                val page = document.getPage(pageIndex)
                val box = page.cropBox
                val rotation = ((page.rotation % FULL_TURN) + FULL_TURN) % FULL_TURN
                val sideways = rotation == 90 || rotation == 270
                val displayWidth = if (sideways) box.height else box.width
                val displayHeight = if (sideways) box.width else box.height

                PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                    stream.saveGraphicsState()
                    // Draw in "display space" (as the page is shown, y pointing up); the matrix maps it onto the page
                    // so rotated pages work too.
                    stream.transform(displayToPage(rotation, box.lowerLeftX, box.lowerLeftY, box.width, box.height))
                    for (element in pageElements) {
                        drawElement(document, stream, element, displayWidth, displayHeight)
                    }
                    stream.restoreGraphicsState()
                }
            }
            document.save(target)
        }
    }

    @Suppress("LongMethod")
    private fun drawElement(
        document: PDDocument,
        stream: PDPageContentStream,
        element: PageElement,
        pageWidth: Float,
        pageHeight: Float,
    ) {
        val left = element.x * pageWidth
        val top = element.y * pageHeight
        val width = element.width * pageWidth
        val height = element.height * pageHeight
        fun px(relativeX: Float) = left + relativeX * width
        fun py(relativeY: Float) = pageHeight - (top + relativeY * height)

        when (val content = element.content) {
            is ElementContent.Text -> {
                val fontSize = height * ElementGeometry.TEXT_SIZE_FACTOR
                val canEncode = runCatching { PDType1Font.HELVETICA.encode(content.text) }.isSuccess
                if (canEncode) {
                    stream.setNonStrokingColor(red(content.color), green(content.color), blue(content.color))
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, fontSize)
                    stream.newLineAtOffset(left, py(ElementGeometry.TEXT_BASELINE_FACTOR))
                    stream.showText(content.text)
                    stream.endText()
                } else {
                    // Characters the standard PDF font can't show (e.g. emoji): embed the text as an image instead.
                    drawAsImage(document, stream, content, left, pageHeight - top - height, width, height)
                }
            }

            is ElementContent.Signature -> {
                setStroke(stream, content.color, height * ElementGeometry.SIGNATURE_STROKE_FACTOR)
                for (stroke in content.strokes) {
                    val points = stroke.points
                    if (points.size < 2) continue
                    stream.moveTo(px(points[0]), py(points[1]))
                    if (points.size == 2) stream.lineTo(px(points[0]) + DOT_LENGTH, py(points[1]))
                    var index = 2
                    while (index + 1 < points.size) {
                        stream.lineTo(px(points[index]), py(points[index + 1]))
                        index += 2
                    }
                    stream.stroke()
                }
            }

            is ElementContent.CheckMark -> {
                setStroke(stream, content.color, height * ElementGeometry.MARK_STROKE_FACTOR)
                val points = ElementGeometry.CHECK_POINTS
                stream.moveTo(px(points[0]), py(points[1]))
                stream.lineTo(px(points[2]), py(points[3]))
                stream.lineTo(px(points[4]), py(points[5]))
                stream.stroke()
            }

            is ElementContent.Cross -> {
                setStroke(stream, content.color, height * ElementGeometry.MARK_STROKE_FACTOR)
                for (line in ElementGeometry.CROSS_LINES) {
                    stream.moveTo(px(line[0]), py(line[1]))
                    stream.lineTo(px(line[2]), py(line[3]))
                    stream.stroke()
                }
            }
        }
    }

    @Suppress("LongParameterList")
    private fun drawAsImage(
        document: PDDocument,
        stream: PDPageContentStream,
        content: ElementContent.Text,
        left: Float,
        bottom: Float,
        width: Float,
        height: Float,
    ) {
        val scale = TEXT_IMAGE_SCALE
        val bitmapWidth = max(1, ceil(width * scale).toInt())
        val bitmapHeight = max(1, ceil(height * scale).toInt())
        val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.TRANSPARENT)
        ElementPainter.drawInBox(Canvas(bitmap), content, 0f, 0f, bitmapWidth.toFloat(), bitmapHeight.toFloat())
        val image = LosslessFactory.createFromImage(document, bitmap)
        stream.drawImage(image, left, bottom, width, height)
        bitmap.recycle()
    }

    private fun setStroke(stream: PDPageContentStream, color: Int, lineWidth: Float) {
        stream.setStrokingColor(red(color), green(color), blue(color))
        stream.setLineWidth(lineWidth)
        stream.setLineCapStyle(ROUND)
        stream.setLineJoinStyle(ROUND)
    }

    private fun red(color: Int) = Color.red(color) / COLOR_MAX
    private fun green(color: Int) = Color.green(color) / COLOR_MAX
    private fun blue(color: Int) = Color.blue(color) / COLOR_MAX

    companion object {
        private const val MAX_IMAGE_SIZE = 4096
        private const val JPEG_QUALITY = 92
        private const val FULL_TURN = 360
        private const val ROUND = 1
        private const val COLOR_MAX = 255f
        private const val DOT_LENGTH = 0.1f
        private const val TEXT_IMAGE_SCALE = 4f

        fun authority(context: Context) = context.packageName + ".attachmenteditprovider"

        fun uriFor(context: Context, file: File): Uri = FileProvider.getUriForFile(context, authority(context), file)

        fun mimeTypeOf(kind: EditableAttachment.Kind) = when (kind) {
            EditableAttachment.Kind.PDF -> "application/pdf"
            EditableAttachment.Kind.JPEG -> "image/jpeg"
            EditableAttachment.Kind.PNG -> "image/png"
        }

        /**
         * Maps the page as displayed (origin bottom left, y up, after applying the page's /Rotate) onto PDF user
         * space of a page whose crop box starts at ([x0], [y0]) and has the size [width] × [height].
         */
        @Suppress("MagicNumber")
        fun displayToPage(rotation: Int, x0: Float, y0: Float, width: Float, height: Float): Matrix = when (rotation) {
            90 -> Matrix(0f, 1f, -1f, 0f, x0 + width, y0)
            180 -> Matrix(-1f, 0f, 0f, -1f, x0 + width, y0 + height)
            270 -> Matrix(0f, -1f, 1f, 0f, x0, y0 + height)
            else -> Matrix(1f, 0f, 0f, 1f, x0, y0)
        }
    }
}

/** Exposes the edited copies (in the app's cache) to the compose screen and share targets. */
class AttachmentEditFileProvider : FileProvider()
