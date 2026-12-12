package com.fsck.k9.ui.attachmentedit

import android.app.Application
import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import app.k9mail.core.ui.compose.testing.ComposeTest
import app.k9mail.core.ui.compose.testing.setContentWithTheme
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import com.fsck.k9.ui.R
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlin.test.Test
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Before
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Exercises the attachment editor without a device: renders its screens to PNG files (set SCREENSHOT_DIR) and checks
 * that edited PDFs and images are written correctly.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "de-rDE-w390dp-h844dp-xxhdpi")
internal class AttachmentEditScreenshotTest : ComposeTest() {

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val outputDir: File get() = File(System.getenv("SCREENSHOT_DIR") ?: "build/screenshots").apply { mkdirs() }

    @Before
    fun runOnTestThread() {
        // Robolectric's native graphics only work on the test thread.
        EditDispatchers.io = Dispatchers.Unconfined
        EditDispatchers.render = Dispatchers.Unconfined
    }

    @After
    fun restoreDispatchers() {
        EditDispatchers.io = Dispatchers.IO
        EditDispatchers.render = Dispatchers.Default
    }

    @Before
    fun registerFileProvider() {
        // FileProvider caches its roots statically, but Robolectric uses a new cache directory for every test.
        androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }
            .let { (it.get(null) as MutableMap<*, *>).clear() }
        val info = ProviderInfo().apply {
            authority = AttachmentExporter.authority(app)
            name = AttachmentEditFileProvider::class.java.name
            packageName = app.packageName
            grantUriPermissions = true
            metaData = Bundle().apply { putInt("android.support.FILE_PROVIDER_PATHS", R.xml.attachment_edit_paths) }
        }
        shadowOf(app.packageManager).addOrUpdateProvider(info)
    }

    @Test
    fun selectScreen() {
        val viewModel = viewModelWith(contractPage("Mietvertrag.png"), contractPage("Uebergabeprotokoll.png"), contractPage("Foto_Zaehler.png"))
        setContentWithTheme { SelectScreen(viewModel, onClose = {}) }
        save("attachment_edit_1_select.png")
    }

    @Test
    fun editorAndFinish() {
        val viewModel = viewModelWith(contractPage("Mietvertrag.png"), contractPage("Uebergabeprotokoll.png"))
        viewModel.startEditing(listOf(0, 1))
        composeTestRule.waitUntil(10_000) { viewModel.documents[0] is AttachmentEditViewModel.DocumentState.Ready }

        viewModel.addElement(0, 0.30f, 0.80f, 0.36f, 0.09f, ElementContent.Signature(sampleSignature(), INK_BLUE))
        viewModel.addElement(0, 0.25f, 0.72f, 0.30f, 0.025f, ElementContent.Text("Berlin, 12.12.2026", INK_BLACK))
        viewModel.addElement(0, 0.09f, 0.565f, 0.05f, 0.036f, ElementContent.CheckMark(INK_BLACK))
        viewModel.selectedElementId = viewModel.elementsOf(0).first().id

        setContentWithTheme {
            Box(Modifier.fillMaxSize()) {
                when (viewModel.stage) {
                    AttachmentEditViewModel.Stage.FINISH ->
                        FinishScreen(viewModel, canReply = true, onReply = {}, onForward = {}, onSave = {})
                    else -> EditorScreen(viewModel, onClose = {}, onToolSelected = { _, _ -> }, onEditText = { _, _ -> })
                }
            }
        }
        composeTestRule.waitForIdle()
        Thread.sleep(500)
        composeTestRule.waitForIdle()
        save("attachment_edit_2_editor.png")

        viewModel.next()
        viewModel.next()
        composeTestRule.waitForIdle()
        save("attachment_edit_4_finish.png")
    }

    @Test
    fun signatureSheet() {
        val store = SignatureStore(app)
        store.save(SignatureStore.Slot.SIGNATURE, StoredSignature(sampleSignature(), 3.2f))
        setContentWithTheme { SignatureSheet(store, onDismiss = {}, onInsert = { _, _ -> }) }
        composeTestRule.waitForIdle()
        val bitmap = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        write(bitmap, "attachment_edit_3_signature.png")
        store.deleteAll()
    }

    @Test
    fun exportPdf_keepsPagesAndAddsText() {
        PDFBoxResourceLoader.init(app)
        val source = File(app.cacheDir, "source.pdf")
        PDDocument().use { document ->
            repeat(2) { index ->
                val page = PDPage(PDRectangle.A4)
                document.addPage(page)
                PDPageContentStream(document, page).use { stream ->
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA_BOLD, 18f)
                    stream.newLineAtOffset(60f, 760f)
                    stream.showText("Mietvertrag Seite ${index + 1}")
                    stream.endText()
                    stream.moveTo(60f, 120f)
                    stream.lineTo(300f, 120f)
                    stream.stroke()
                }
            }
            document.save(source)
        }

        val elements = listOf(
            PageElement(1, 1, 0.1f, 0.80f, 0.35f, 0.025f, ElementContent.Text("Berlin, 12.12.2026", INK_BLACK)),
            PageElement(2, 1, 0.1f, 0.84f, 0.35f, 0.07f, ElementContent.Signature(sampleSignature(), INK_BLUE)),
            PageElement(3, 0, 0.05f, 0.5f, 0.04f, 0.03f, ElementContent.CheckMark(INK_BLACK)),
        )
        val result = AttachmentExporter(app).export(
            source = source,
            kind = EditableAttachment.Kind.PDF,
            elements = elements,
            outputDir = File(app.cacheDir, "attachment_edit/test"),
            outputName = "Mietvertrag_unterschrieben.pdf",
        )

        assertThat(result.file.exists()).isTrue()
        assertThat(result.uri.authority).isEqualTo(AttachmentExporter.authority(app))
        PDDocument.load(result.file).use { document ->
            assertThat(document.numberOfPages).isEqualTo(2)
            val text = PDFTextStripper().apply { startPage = 2; endPage = 2 }.getText(document)
            assertThat(text).contains("Mietvertrag Seite 2")
            assertThat(text).contains("Berlin, 12.12.2026")
        }
        result.file.copyTo(File(outputDir, "Mietvertrag_unterschrieben.pdf"), overwrite = true)
    }

    @Test
    fun exportImage_writesEditedCopy() {
        val viewModel = viewModelWith(contractPage("Mietvertrag.png"))
        composeTestRule.waitUntil(10_000) { viewModel.documents[0] is AttachmentEditViewModel.DocumentState.Ready }
        viewModel.addElement(0, 0.3f, 0.8f, 0.36f, 0.09f, ElementContent.Signature(sampleSignature(), INK_BLUE))

        val exported = kotlinx.coroutines.runBlocking { viewModel.exportAll("_unterschrieben", includeUneditedFiles = true) }

        assertThat(exported.size).isEqualTo(1)
        assertThat(exported[0].file.displayName).isEqualTo("Mietvertrag_unterschrieben.png")
        assertThat(exported[0].file.file.length() > 0).isTrue()
        exported[0].file.file.copyTo(File(outputDir, "Mietvertrag_unterschrieben.png"), overwrite = true)
    }

    private fun viewModelWith(vararg files: File): AttachmentEditViewModel {
        val attachments = files.map { EditableAttachment(Uri.fromFile(it), it.name, "image/png") }
        return AttachmentEditViewModel(app).apply { initialize(attachments, startIndex = -1) }
    }

    /** A plain "contract" page with a few lines of fake text and a signature line. */
    private fun contractPage(name: String): File {
        val width = 1240
        val height = 1754
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B1D22.toInt(); textSize = 52f; isFakeBoldText = true }
        canvas.drawText(name.substringBefore('.').replace('_', ' '), 110f, 180f, paint)
        paint.isFakeBoldText = false
        paint.color = 0xFFC9CDD6.toInt()
        var y = 300f
        repeat(14) { line ->
            canvas.drawRect(110f, y, if (line % 4 == 3) 700f else 1130f, y + 18f, paint)
            y += 52f
        }
        paint.color = 0xFF1B1D22.toInt()
        paint.textSize = 30f
        canvas.drawRect(120f, 980f, 150f, 1010f, Paint().apply { style = Paint.Style.STROKE; strokeWidth = 3f })
        canvas.drawText("Übergabe erfolgt vollständig", 175f, 1005f, paint)
        canvas.drawLine(110f, 1500f, 620f, 1500f, Paint().apply { strokeWidth = 3f })
        canvas.drawText("Ort, Datum, Unterschrift Mieter", 110f, 1545f, paint)
        val file = File(app.cacheDir, name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    private fun sampleSignature(): List<Stroke> {
        val main = buildList {
            var t = 0f
            while (t <= 1f) {
                add(0.04f + t * 0.62f)
                add(0.55f - 0.32f * kotlin.math.sin(t * 9.5f) * (1f - t * 0.4f))
                t += 0.02f
            }
        }
        val underline = listOf(0.1f, 0.88f, 0.5f, 0.84f, 0.96f, 0.8f)
        return listOf(Stroke(main), Stroke(underline))
    }

    private fun save(name: String) {
        write(composeTestRule.onRoot().captureToImage().asAndroidBitmap(), name)
    }

    private fun write(bitmap: Bitmap, name: String) {
        File(outputDir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val INK_BLACK = 0xFF1B1D22.toInt()
        const val INK_BLUE = 0xFF14306B.toInt()
    }
}
