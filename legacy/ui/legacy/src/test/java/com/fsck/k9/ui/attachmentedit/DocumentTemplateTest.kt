package com.fsck.k9.ui.attachmentedit

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import app.k9mail.core.ui.compose.testing.ComposeTest
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * End-to-end check of document templates with real OCR: a form is learned once (from an image or from a PDF), then a
 * shifted and shrunken "scan" of it is recognized and the fields must land at the right spots. A different form must
 * not be recognized.
 *
 * OCR runs through the Tesseract command line with the same German model the app ships (the Android library can't run
 * on the JVM); the tests are skipped where `tesseract` isn't installed.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "de-rDE-w390dp-h844dp-xxhdpi")
internal class DocumentTemplateTest : ComposeTest() {

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val outputDir: File get() = File(System.getenv("SCREENSHOT_DIR") ?: "build/screenshots").apply { mkdirs() }

    @Before
    fun setUp() {
        assumeTrue("tesseract not installed", tesseractAvailable())
        EditDispatchers.io = Dispatchers.Unconfined
        EditDispatchers.render = Dispatchers.Unconfined
        DocumentTextReader.recognizerFactory = { CliRecognizer() }
        TemplateStore(app).all().forEach { TemplateStore(app).delete(it.id) }
    }

    @After
    fun tearDown() {
        EditDispatchers.io = Dispatchers.IO
        EditDispatchers.render = Dispatchers.Default
    }

    @Test
    fun templateFromImage_placesFieldsOnShiftedScan() {
        val original = readImage(drawForm(ORIGINAL))
        val template = TemplateMatcher.createTemplate("Aufnahmeantrag", fieldsFor(ORIGINAL), original, listOf(ASPECT))
        assertThat(template.fields.all { it.anchor != null }).isTrue()

        val scan = readImage(drawForm(SCAN, noisy = true))
        val match = TemplateMatcher.findMatch(listOf(template), scan)
        assertThat(match).isNotNull()

        assertPlacedLike(TemplateMatcher.apply(match!!.template, scan, listOf(ASPECT)), fieldsFor(SCAN))
    }

    @Test
    fun templateFromPdf_placesFieldsOnScan() {
        val pdf = createFormPdf()
        val text = runBlocking { DocumentTextReader.read(app, pdf, EditableAttachment.Kind.PDF, FakeRenderer(1)) }
        assertThat(text.usedOcr).isEqualTo(false)
        val template = TemplateMatcher.createTemplate("Aufnahmeantrag", fieldsFor(ORIGINAL), text, listOf(ASPECT))

        val scan = readImage(drawForm(SCAN, noisy = true))
        val match = TemplateMatcher.findMatch(listOf(template), scan)
        assertThat(match).isNotNull()

        assertPlacedLike(TemplateMatcher.apply(match!!.template, scan, listOf(ASPECT)), fieldsFor(SCAN))
    }

    @Test
    fun dateFromDocument_isCopiedToOtherField() {
        val original = readImage(drawForm(ORIGINAL, signedDate = "17.09.2026"))
        val template = TemplateMatcher.createTemplate(
            "Aufnahmeantrag",
            listOf(copiedDateField(ORIGINAL, "17.09.2026")),
            original,
            listOf(ASPECT),
        )
        assertThat(template.fields.single().content.source()?.anchor?.text).isEqualTo("ort datum")

        val scan = readImage(drawForm(SCAN, noisy = true, signedDate = "3.10.26"))
        val match = TemplateMatcher.findMatch(listOf(template), scan)
        assertThat(match).isNotNull()
        val placed = TemplateMatcher.apply(match!!.template, scan, listOf(ASPECT)).single()

        assertThat((placed.content as ElementContent.Text).text).isEqualTo("03.10.2026")
        assertThat(placed.needsConfirm).isEqualTo(false)
        assertPlacedLike(listOf(placed), listOf(copiedDateField(SCAN, "")), checkWidth = false)
    }

    @Test
    fun unreadableDate_asksTheUser() {
        val original = readImage(drawForm(ORIGINAL, signedDate = "17.09.2026"))
        val template = TemplateMatcher.createTemplate(
            "Aufnahmeantrag",
            listOf(copiedDateField(ORIGINAL, "17.09.2026")),
            original,
            listOf(ASPECT),
        )

        val scan = readImage(drawForm(SCAN, noisy = true, scribbledDate = true))
        val placed = TemplateMatcher.apply(template, scan, listOf(ASPECT)).single()

        assertThat(placed.needsConfirm).isTrue()
        assertThat((placed.content as ElementContent.Text).text).isEqualTo("__.__.____")
    }

    @Test
    fun otherForm_isNotRecognized() {
        val original = readImage(drawForm(ORIGINAL))
        val template = TemplateMatcher.createTemplate("Aufnahmeantrag", fieldsFor(ORIGINAL), original, listOf(ASPECT))

        val other = readImage(drawOtherForm())

        assertThat(TemplateMatcher.findMatch(listOf(template), other)).isNull()
    }

    @Test
    fun editorShowsRecognizedTemplate() {
        val learned = readImage(drawForm(ORIGINAL))
        TemplateStore(app).save(
            TemplateMatcher.createTemplate("Aufnahmeantrag Verein", fieldsFor(ORIGINAL), learned, listOf(ASPECT)),
        )
        val scanFile = File(app.cacheDir, "Scan_Aufnahmeantrag.png").apply { writePng(drawForm(SCAN, noisy = true)) }
        val viewModel = AttachmentEditViewModel(app).apply {
            initialize(listOf(EditableAttachment(Uri.fromFile(scanFile), scanFile.name, "image/png")), startIndex = 0)
        }
        composeTestRule.waitUntil(30_000) { viewModel.appliedTemplates[0] != null }
        assertThat(viewModel.elementsOf(0).size).isEqualTo(4)

        composeTestRule.setContent {
            ThunderbirdBoltTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    EditorScreen(viewModel, onClose = {}, onToolSelected = { _, _ -> }, onEditText = { _, _ -> })
                }
            }
        }
        composeTestRule.waitForIdle()
        write(composeTestRule.onRoot().captureToImage().asAndroidBitmap(), "attachment_edit_5_template.png")
    }

    @Test
    fun unreadableDate_showsConfirmDialog() {
        val learned = readImage(drawForm(ORIGINAL, signedDate = "17.09.2026"))
        TemplateStore(app).save(
            TemplateMatcher.createTemplate(
                "Aufnahmeantrag",
                fieldsFor(ORIGINAL).drop(1).take(1) + copiedDateField(ORIGINAL, "17.09.2026"),
                learned,
                listOf(ASPECT),
            ),
        )
        val scanFile = File(app.cacheDir, "Scan_handschrift.png")
            .apply { writePng(drawForm(SCAN, noisy = true, scribbledDate = true)) }
        val viewModel = AttachmentEditViewModel(app).apply {
            initialize(listOf(EditableAttachment(Uri.fromFile(scanFile), scanFile.name, "image/png")), startIndex = 0)
        }
        composeTestRule.waitUntil(30_000) { viewModel.pendingConfirms.isNotEmpty() }
        val confirm = viewModel.pendingConfirms.first()
        assertThat(confirm.crop).isNotNull()

        composeTestRule.setContent {
            ThunderbirdBoltTheme(darkTheme = false) {
                SourceConfirmDialog(confirm, scanFile.name, onConfirm = {}, onSkip = {})
            }
        }
        composeTestRule.waitForIdle()
        write(composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap(), "attachment_edit_6_confirm.png")

        viewModel.confirmSource(confirm, "17.9.26")
        val field = viewModel.elementsOf(0).first { (it.content as? ElementContent.Text)?.source != null }
        assertThat((field.content as ElementContent.Text).text).isEqualTo("17.09.2026")
    }

    @Test
    fun signatureSheet_darkMode() {
        val store = SignatureStore(app)
        store.save(SignatureStore.Slot.SIGNATURE, StoredSignature(sampleSignature(), 3.2f))
        composeTestRule.setContent {
            ThunderbirdBoltTheme(darkTheme = true) { SignatureSheet(store, onDismiss = {}, onInsert = { _, _ -> }) }
        }
        composeTestRule.waitForIdle()
        write(composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap(), "attachment_edit_3_signature_dark.png")
        store.deleteAll()
    }

    // region forms

    /** Where the form is drawn on the page: offset in pixels and scale (a scan is shifted and a bit smaller). */
    private data class Layout(val dx: Float, val dy: Float, val scale: Float)

    private fun drawForm(
        layout: Layout,
        noisy: Boolean = false,
        signedDate: String? = null,
        scribbledDate: Boolean = false,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(PAGE_W, PAGE_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(if (noisy) 0xFFF3F0E8.toInt() else Color.WHITE)
        canvas.translate(layout.dx, layout.dy)
        canvas.scale(layout.scale, layout.scale)
        val title = paint(56f, bold = true)
        val body = paint(30f)
        val line = Paint().apply { color = 0xFF222222.toInt(); strokeWidth = 2.5f }
        val box = Paint().apply { color = 0xFF222222.toInt(); strokeWidth = 2.5f; style = Paint.Style.STROKE }
        canvas.drawText("Aufnahmeantrag", 110f, 170f, title)
        canvas.drawText("Beispielverband für Kultur und Sport e. V.", 110f, 225f, body)
        canvas.drawText("Hiermit beantrage ich die Aufnahme als ordentliches Mitglied.", 110f, 320f, body)
        for ((label, y) in FORM_LINES) {
            canvas.drawLine(110f, y, 1130f, y, line)
            canvas.drawText(label, 110f, y + 36f, paint(24f))
        }
        canvas.drawRect(110f, 1010f, 146f, 1046f, box)
        canvas.drawText("Ich erkenne die Satzung des Vereins an.", 170f, 1040f, body)
        canvas.drawRect(110f, 1080f, 146f, 1116f, box)
        canvas.drawText("Ich bin mit der Speicherung meiner Daten einverstanden.", 170f, 1110f, body)
        canvas.drawLine(110f, 1420f, 520f, 1420f, line)
        canvas.drawText("Ort, Datum", 110f, 1456f, paint(24f))
        canvas.drawLine(620f, 1420f, 1130f, 1420f, line)
        canvas.drawText("Unterschrift Antragsteller/in", 620f, 1456f, paint(24f))
        if (signedDate != null) canvas.drawText(signedDate, 135f, 1405f, paint(34f))
        if (scribbledDate) {
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 4f; style = Paint.Style.STROKE; color = 0xFF333333.toInt() }
            val path = android.graphics.Path().apply {
                moveTo(140f, 1405f); cubicTo(160f, 1350f, 175f, 1410f, 190f, 1370f); cubicTo(210f, 1330f, 230f, 1415f, 250f, 1380f)
                moveTo(270f, 1405f); cubicTo(300f, 1360f, 320f, 1400f, 340f, 1365f)
            }
            canvas.drawPath(path, pen)
        }
        canvas.drawText("Bearbeitungsvermerk des Verbands", 110f, 1560f, paint(30f, bold = true))
        canvas.drawLine(110f, 1640f, 520f, 1640f, line)
        canvas.drawText("Datum", 110f, 1676f, paint(24f))
        canvas.drawLine(620f, 1640f, 1130f, 1640f, line)
        canvas.drawText("Unterschrift Verband", 620f, 1676f, paint(24f))
        return bitmap
    }

    private fun drawOtherForm(): Bitmap {
        val bitmap = Bitmap.createBitmap(PAGE_W, PAGE_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val body = paint(30f)
        canvas.drawText("Kündigung der Mitgliedschaft", 110f, 170f, paint(52f, bold = true))
        canvas.drawText("Hiermit kündige ich meine Mitgliedschaft fristgerecht", 110f, 320f, body)
        canvas.drawText("zum nächstmöglichen Zeitpunkt.", 110f, 365f, body)
        canvas.drawText("Bitte bestätigen Sie mir den Eingang schriftlich.", 110f, 440f, body)
        canvas.drawLine(110f, 640f, 1130f, 640f, Paint().apply { strokeWidth = 2.5f })
        canvas.drawText("Name, Vorname", 110f, 676f, paint(24f))
        canvas.drawLine(110f, 1420f, 520f, 1420f, Paint().apply { strokeWidth = 2.5f })
        canvas.drawText("Ort, Datum", 110f, 1456f, paint(24f))
        canvas.drawText("Unterschrift", 620f, 1456f, paint(24f))
        return bitmap
    }

    /** The same form as a real PDF with a text layer (A4, Helvetica). */
    private fun createFormPdf(): File {
        PDFBoxResourceLoader.init(app)
        val file = File(app.cacheDir, "Aufnahmeantrag.pdf")
        val k = PDRectangle.A4.width / PAGE_W
        PDDocument().use { document ->
            val page = PDPage(PDRectangle.A4)
            document.addPage(page)
            PDPageContentStream(document, page).use { s ->
                fun text(value: String, x: Float, baseline: Float, size: Float, bold: Boolean = false) {
                    s.beginText()
                    s.setFont(if (bold) PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA, size * k)
                    s.newLineAtOffset(x * k, PDRectangle.A4.height - baseline * k)
                    s.showText(value)
                    s.endText()
                }
                fun line(x1: Float, x2: Float, y: Float) {
                    s.moveTo(x1 * k, PDRectangle.A4.height - y * k)
                    s.lineTo(x2 * k, PDRectangle.A4.height - y * k)
                    s.stroke()
                }
                text("Aufnahmeantrag", 110f, 170f, 56f, bold = true)
                text("Beispielverband für Kultur und Sport e. V.", 110f, 225f, 30f)
                text("Hiermit beantrage ich die Aufnahme als ordentliches Mitglied.", 110f, 320f, 30f)
                for ((label, y) in FORM_LINES) {
                    line(110f, 1130f, y)
                    text(label, 110f, y + 36f, 24f)
                }
                text("Ich erkenne die Satzung des Vereins an.", 170f, 1040f, 30f)
                text("Ich bin mit der Speicherung meiner Daten einverstanden.", 170f, 1110f, 30f)
                line(110f, 520f, 1420f)
                text("Ort, Datum", 110f, 1456f, 24f)
                line(620f, 1130f, 1420f)
                text("Unterschrift Antragsteller/in", 620f, 1456f, 24f)
            }
            document.save(file)
        }
        return file
    }

    /** The four fields a user would place on this form, in page coordinates of the given layout. */
    private fun fieldsFor(layout: Layout): List<PageElement> {
        fun rel(x: Float, y: Float, w: Float, h: Float, id: Long, content: ElementContent) = PageElement(
            id = id,
            page = 0,
            x = (layout.dx + x * layout.scale) / PAGE_W,
            y = (layout.dy + y * layout.scale) / PAGE_H,
            width = w * layout.scale / PAGE_W,
            height = h * layout.scale / PAGE_H,
            content = content,
        )
        return listOf(
            rel(120f, 382f, 380f, 40f, 1, ElementContent.Text("Max Mustermann", INK)),
            rel(112f, 1008f, 40f, 40f, 2, ElementContent.CheckMark(INK)),
            rel(120f, 1376f, 300f, 38f, 3, ElementContent.Text("12.12.2026", INK, isDate = true)),
            rel(640f, 1300f, 420f, 110f, 4, ElementContent.Signature(sampleSignature(), INK)),
        )
    }

    /** A field at "Datum" in the lower section that copies the date written at "Ort, Datum". */
    private fun copiedDateField(layout: Layout, value: String): PageElement {
        fun x(v: Float) = (layout.dx + v * layout.scale) / PAGE_W
        fun y(v: Float) = (layout.dy + v * layout.scale) / PAGE_H
        return PageElement(
            id = 10,
            page = 0,
            x = x(120f),
            y = y(1596f),
            width = 300f * layout.scale / PAGE_W,
            height = 38f * layout.scale / PAGE_H,
            content = ElementContent.Text(
                value,
                INK,
                source = TextSource(0, TextBox(x(130f), y(1372f), x(330f), y(1412f)), SourceKind.DATE),
            ),
        )
    }

    private fun ElementContent.source() = (this as? ElementContent.Text)?.source

    private fun assertPlacedLike(placed: List<PlacedField>, expected: List<PageElement>, checkWidth: Boolean = true) {
        assertThat(placed.size).isEqualTo(expected.size)
        placed.zip(expected).forEach { (actual, want) ->
            val message = "field ${want.id}: placed at (${actual.x}, ${actual.y}), expected (${want.x}, ${want.y})"
            assertThat(actual.anchored, message).isTrue()
            assertThat(abs(actual.x - want.x) < TOLERANCE && abs(actual.y - want.y) < TOLERANCE, message).isTrue()
            if (checkWidth) assertThat(abs(actual.width - want.width) < want.width * 0.15f, message).isTrue()
        }
    }

    // endregion

    // region OCR via command line

    private fun readImage(bitmap: Bitmap): DocumentText {
        return DocumentText(CliRecognizer().recognize(bitmap, 0), usedOcr = true)
    }

    private class CliRecognizer : TextRecognizer {
        override fun recognize(bitmap: Bitmap, page: Int): List<TextLine> {
            val image = File.createTempFile("ocr", ".png")
            try {
                image.writePng(bitmap)
                val process = ProcessBuilder(
                    "tesseract", image.absolutePath, "stdout",
                    "--tessdata-dir", File("src/main/assets/tessdata").absolutePath,
                    "-l", "deu", "--psm", "3", "-c", "tessedit_create_tsv=1",
                ).redirectErrorStream(false).start()
                val tsv = process.inputStream.bufferedReader().readText()
                process.waitFor()
                return parseTsv(tsv, bitmap.width.toFloat(), bitmap.height.toFloat(), page)
            } finally {
                image.delete()
            }
        }

        private fun parseTsv(tsv: String, width: Float, height: Float, page: Int): List<TextLine> {
            val words = linkedMapOf<String, MutableList<TextWord>>()
            tsv.lineSequence().drop(1).map { it.split('\t') }.filter { it.size >= 12 && it[0] == "5" }.forEach { c ->
                val text = c[11].trim()
                if (text.isEmpty()) return@forEach
                val left = c[6].toFloat()
                val top = c[7].toFloat()
                val box = TextBox(left / width, top / height, (left + c[8].toFloat()) / width, (top + c[9].toFloat()) / height)
                words.getOrPut("${c[2]}-${c[3]}-${c[4]}") { mutableListOf() } += TextWord(text, box, c[10].toFloat())
            }
            return words.values.map { TextLine(page, it) }
        }
    }

    private fun tesseractAvailable(): Boolean =
        runCatching { ProcessBuilder("tesseract", "--version").start().waitFor() == 0 }.getOrDefault(false)

    // endregion

    /** Pretends to be a loaded PDF; only the page count and shape are needed when the PDF has a text layer. */
    private class FakeRenderer(override val pageCount: Int) : DocumentRenderer {
        override fun aspectRatio(page: Int) = ASPECT
        override suspend fun render(page: Int, widthPx: Int): Bitmap = error("not needed")
        override fun close() = Unit
    }

    private fun paint(size: Float, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF111111.toInt()
        textSize = size
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun write(bitmap: Bitmap, name: String) = File(outputDir, name).writePng(bitmap)

    private fun sampleSignature(): List<Stroke> {
        val main = buildList {
            var t = 0f
            while (t <= 1f) {
                add(0.04f + t * 0.62f)
                add(0.55f - 0.32f * kotlin.math.sin(t * 9.5f) * (1f - t * 0.4f))
                t += 0.02f
            }
        }
        return listOf(Stroke(main), Stroke(listOf(0.1f, 0.88f, 0.5f, 0.84f, 0.96f, 0.8f)))
    }

    private companion object {
        const val PAGE_W = 1240
        const val PAGE_H = 1754
        const val ASPECT = PAGE_W.toFloat() / PAGE_H
        const val INK = 0xFF1B1D22.toInt()
        const val TOLERANCE = 0.025f

        val ORIGINAL = Layout(dx = 0f, dy = 0f, scale = 1f)
        val SCAN = Layout(dx = 70f, dy = 120f, scale = 0.9f)

        val FORM_LINES = listOf(
            "Name, Vorname" to 430f,
            "Straße, Hausnummer" to 540f,
            "PLZ, Wohnort" to 650f,
            "Geburtsdatum" to 760f,
            "E-Mail-Adresse" to 870f,
        )
    }
}

private fun File.writePng(bitmap: Bitmap) {
    outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
