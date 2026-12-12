package com.fsck.k9.ui.attachmentedit

import android.net.Uri
import android.os.Parcelable
import java.util.Locale
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

/**
 * An attachment handed to the editor: where to read it, its name and its type.
 */
@Parcelize
data class EditableAttachment(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
) : Parcelable {
    val kind: Kind
        get() = kindOf(mimeType, displayName) ?: Kind.PDF

    enum class Kind { PDF, JPEG, PNG }

    companion object {
        /**
         * Returns the kind of an attachment the editor can handle, or `null` if it can't edit it.
         */
        fun kindOf(mimeType: String?, displayName: String?): Kind? {
            val type = mimeType?.lowercase(Locale.ROOT).orEmpty()
            val extension = displayName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
            return when {
                type == "application/pdf" || extension == "pdf" -> Kind.PDF
                type == "image/jpeg" || type == "image/jpg" || extension == "jpg" || extension == "jpeg" -> Kind.JPEG
                type == "image/png" || extension == "png" -> Kind.PNG
                else -> null
            }
        }

        fun isEditable(mimeType: String?, displayName: String?): Boolean = kindOf(mimeType, displayName) != null
    }
}

/**
 * Something placed on a page.
 *
 * Position and size are stored relative to the displayed page (0..1 of its width and height, origin top left), so
 * an element keeps its place independent of screen size or render resolution. This is also the format that saved
 * templates ("put the signature here on this kind of PDF") can reuse later.
 */
@Serializable
data class PageElement(
    val id: Long,
    val page: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val content: ElementContent,
)

@Serializable
sealed interface ElementContent {
    /** Text; the font size follows the element height. */
    @Serializable
    data class Text(
        val text: String,
        val color: Int,
        /** Inserted with the date tool: templates fill in the current date. */
        val isDate: Boolean = false,
        /** Filled from another place of the document (e.g. a date written next to "Datum, Ort"). */
        val source: TextSource? = null,
    ) : ElementContent

    /** Handwritten strokes, points relative to the element box (0..1). */
    @Serializable
    data class Signature(val strokes: List<Stroke>, val color: Int) : ElementContent

    @Serializable
    data class CheckMark(val color: Int) : ElementContent

    @Serializable
    data class Cross(val color: Int) : ElementContent
}

/** What a field copies from its source. */
@Serializable
enum class SourceKind {
    /** A date in any common notation, inserted as dd.MM.yyyy. */
    DATE,

    /** The text as it is. */
    TEXT,
}

/**
 * Where a field's value comes from: a region of the document. In a template the region is tied to nearby text
 * ([anchor], e.g. "Datum, Ort"), so it is found again on the next copy of the document.
 */
@Serializable
data class TextSource(
    val page: Int,
    val box: TextBox,
    val kind: SourceKind,
    val anchor: TemplateAnchor? = null,
)

/** One continuous stroke: x and y values alternate (x0, y0, x1, y1, …). */
@Serializable
data class Stroke(val points: List<Float>)

/**
 * A drawn signature as stored by [SignatureStore]: strokes relative to their bounding box plus its aspect ratio.
 */
@Serializable
data class StoredSignature(
    val strokes: List<Stroke>,
    val aspectRatio: Float,
)

/** Shared geometry so preview, image export and PDF export draw identically. */
internal object ElementGeometry {
    /** Font size as a fraction of the element height. */
    const val TEXT_SIZE_FACTOR = 0.75f

    /** Baseline position as a fraction of the element height, from the top. */
    const val TEXT_BASELINE_FACTOR = 0.78f

    /** Signature stroke width as a fraction of the element height. */
    const val SIGNATURE_STROKE_FACTOR = 0.045f

    /** Check mark / cross stroke width as a fraction of the element height. */
    const val MARK_STROKE_FACTOR = 0.12f

    /** Check mark polyline in the unit box. */
    val CHECK_POINTS = floatArrayOf(0.12f, 0.55f, 0.4f, 0.85f, 0.88f, 0.15f)

    /** The two lines of the cross in the unit box. */
    val CROSS_LINES = arrayOf(
        floatArrayOf(0.15f, 0.15f, 0.85f, 0.85f),
        floatArrayOf(0.85f, 0.15f, 0.15f, 0.85f),
    )
}
