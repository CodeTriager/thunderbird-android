package com.fsck.k9.ui.attachmentedit

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface

/**
 * Draws [PageElement]s onto an Android [Canvas] whose size is the page size in pixels.
 *
 * Used for the on-screen preview and for exporting images, so both look the same.
 */
internal object ElementPainter {

    fun draw(canvas: Canvas, element: PageElement, pageWidth: Float, pageHeight: Float) {
        val left = element.x * pageWidth
        val top = element.y * pageHeight
        val width = element.width * pageWidth
        val height = element.height * pageHeight
        drawInBox(canvas, element.content, left, top, width, height)
    }

    @Suppress("LongParameterList")
    fun drawInBox(canvas: Canvas, content: ElementContent, left: Float, top: Float, width: Float, height: Float) {
        when (content) {
            is ElementContent.Text -> {
                val paint = textPaint(content.color, height)
                canvas.drawText(content.text, left, top + height * ElementGeometry.TEXT_BASELINE_FACTOR, paint)
            }

            is ElementContent.Signature -> {
                val paint = strokePaint(content.color, height * ElementGeometry.SIGNATURE_STROKE_FACTOR)
                for (stroke in content.strokes) {
                    canvas.drawPath(stroke.toPath(left, top, width, height), paint)
                }
            }

            is ElementContent.CheckMark -> {
                val paint = strokePaint(content.color, height * ElementGeometry.MARK_STROKE_FACTOR)
                val points = ElementGeometry.CHECK_POINTS
                canvas.drawPath(polyline(points, left, top, width, height), paint)
            }

            is ElementContent.Cross -> {
                val paint = strokePaint(content.color, height * ElementGeometry.MARK_STROKE_FACTOR)
                for (line in ElementGeometry.CROSS_LINES) {
                    canvas.drawPath(polyline(line, left, top, width, height), paint)
                }
            }
        }
    }

    /** Width of [text] relative to its height, used to size new text elements. */
    fun textAspectRatio(text: String): Float {
        val referenceHeight = 100f
        val paint = textPaint(0, referenceHeight)
        val width = paint.measureText(text.ifEmpty { " " }) + referenceHeight * 0.1f
        return width / referenceHeight
    }

    fun textPaint(color: Int, elementHeight: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = elementHeight * ElementGeometry.TEXT_SIZE_FACTOR
        typeface = Typeface.SANS_SERIF
    }

    private fun strokePaint(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun Stroke.toPath(left: Float, top: Float, width: Float, height: Float): Path {
        val path = Path()
        if (points.size < 2) return path
        path.moveTo(left + points[0] * width, top + points[1] * height)
        if (points.size == 2) {
            // A single tap: draw a dot.
            path.lineTo(left + points[0] * width + 0.1f, top + points[1] * height)
        }
        var index = 2
        while (index + 1 < points.size) {
            path.lineTo(left + points[index] * width, top + points[index + 1] * height)
            index += 2
        }
        return path
    }

    @Suppress("LongParameterList")
    private fun polyline(points: FloatArray, left: Float, top: Float, width: Float, height: Float): Path {
        val path = Path()
        path.moveTo(left + points[0] * width, top + points[1] * height)
        var index = 2
        while (index + 1 < points.size) {
            path.lineTo(left + points[index] * width, top + points[index + 1] * height)
            index += 2
        }
        return path
    }
}
