package com.fsck.k9.ui.attachmentedit

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Renders the pages of an attachment for the editor preview.
 */
internal interface DocumentRenderer : Closeable {
    val pageCount: Int

    /** Width divided by height of the displayed page. */
    fun aspectRatio(page: Int): Float

    /** Renders [page] at the given pixel width. */
    suspend fun render(page: Int, widthPx: Int): Bitmap

    companion object {
        fun open(file: File, kind: EditableAttachment.Kind): DocumentRenderer = when (kind) {
            EditableAttachment.Kind.PDF -> PdfDocumentRenderer(file)
            EditableAttachment.Kind.JPEG, EditableAttachment.Kind.PNG -> ImageDocumentRenderer(file)
        }
    }
}

/**
 * Uses the platform's [PdfRenderer] (fast, native). It only allows one open page at a time, hence the mutex.
 */
private class PdfDocumentRenderer(file: File) : DocumentRenderer {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(descriptor)
    private val mutex = Mutex()
    private val aspectRatios: FloatArray = FloatArray(renderer.pageCount) { index ->
        renderer.openPage(index).use { it.width.toFloat() / it.height.toFloat() }
    }

    override val pageCount: Int = renderer.pageCount

    override fun aspectRatio(page: Int): Float = aspectRatios[page]

    override suspend fun render(page: Int, widthPx: Int): Bitmap = mutex.withLock {
        renderer.openPage(page).use { pdfPage ->
            val heightPx = max(1, (widthPx / aspectRatios[page]).toInt())
            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            pdfPage.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        }
    }

    override fun close() {
        renderer.close()
        descriptor.close()
    }
}

/**
 * A JPEG or PNG is a document with a single page.
 */
private class ImageDocumentRenderer(private val file: File) : DocumentRenderer {
    private val orientedSize: Pair<Int, Int> = ImageLoader.orientedSize(file)

    override val pageCount: Int = 1

    override fun aspectRatio(page: Int): Float = orientedSize.first.toFloat() / orientedSize.second.toFloat()

    override suspend fun render(page: Int, widthPx: Int): Bitmap {
        val bitmap = ImageLoader.load(file, maxLongSide = max(widthPx, MIN_PREVIEW_SIZE))
        return Bitmap.createScaledBitmap(bitmap, widthPx, max(1, (widthPx / aspectRatio(0)).toInt()), true)
    }

    override fun close() = Unit

    private companion object {
        const val MIN_PREVIEW_SIZE = 1024
    }
}

/**
 * Decodes images with downsampling and applies the EXIF orientation, so photos taken in portrait show upright.
 */
internal object ImageLoader {
    fun orientedSize(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        val rotated = rotationDegrees(file) % 180 != 0
        return if (rotated) options.outHeight to options.outWidth else options.outWidth to options.outHeight
    }

    fun load(file: File, maxLongSide: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sampleSize = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sampleSize * 2) >= maxLongSide) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = requireNotNull(BitmapFactory.decodeFile(file.path, options)) { "Unsupported image" }
        val rotation = rotationDegrees(file)
        if (rotation == 0) return decoded.asMutable()

        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).asMutable()
    }

    private fun Bitmap.asMutable(): Bitmap {
        if (isMutable) return this
        val copy = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(copy).drawBitmap(this, 0f, 0f, null)
        return copy
    }

    private fun rotationDegrees(file: File): Int {
        return try {
            when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (_: Exception) {
            0
        }
    }
}
