package com.fsck.k9.ui.messagelist.item

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.style.ReplacementSpan
import kotlin.math.roundToInt

/**
 * Draws the account name as a small outlined label in the account color, e.g. "[Arbeit]".
 *
 * Used at the start of the second line of a message list item when messages of several accounts are shown together,
 * so the account of each message is recognizable at a glance.
 */
internal class AccountTagSpan(
    private val color: Int,
    private val density: Float,
) : ReplacementSpan() {
    private val horizontalPadding = PADDING_DP * density
    private val trailingGap = GAP_DP * density
    private val strokeWidth = STROKE_DP * density
    private val cornerRadius = RADIUS_DP * density

    private fun tagPaint(paint: Paint) = Paint(paint).apply {
        textSize = paint.textSize * TEXT_SCALE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        isAntiAlias = true
    }

    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val textWidth = tagPaint(paint).measureText(text, start, end)
        return (textWidth + 2 * horizontalPadding + trailingGap).roundToInt()
    }

    @Suppress("LongParameterList")
    override fun draw(
        canvas: Canvas,
        text: CharSequence,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint,
    ) {
        val tagPaint = tagPaint(paint)
        val textWidth = tagPaint.measureText(text, start, end)
        val metrics = tagPaint.fontMetrics
        val textHeight = metrics.descent - metrics.ascent
        val verticalPadding = VERTICAL_PADDING_DP * density

        // Center the label on the text of the line (not the whole line height, which includes line spacing).
        val baselineCenter = y + (paint.fontMetrics.ascent + paint.fontMetrics.descent) / 2
        val rect = RectF(
            x + strokeWidth / 2,
            baselineCenter - textHeight / 2 - verticalPadding,
            x + textWidth + 2 * horizontalPadding - strokeWidth / 2,
            baselineCenter + textHeight / 2 + verticalPadding,
        )

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = this@AccountTagSpan.color
            strokeWidth = this@AccountTagSpan.strokeWidth
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, strokePaint)

        tagPaint.color = color
        val textY = baselineCenter - (metrics.ascent + metrics.descent) / 2
        canvas.drawText(text, start, end, x + horizontalPadding, textY, tagPaint)
    }

    private companion object {
        const val TEXT_SCALE = 0.8f
        const val PADDING_DP = 6f
        const val VERTICAL_PADDING_DP = 1.5f
        const val GAP_DP = 6f
        const val STROKE_DP = 1f
        const val RADIUS_DP = 6f
    }
}
