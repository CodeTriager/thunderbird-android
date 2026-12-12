package com.fsck.k9.ui.messagelist.accountfilter

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import androidx.core.graphics.ColorUtils
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.RelativeCornerSize
import com.google.android.material.shape.ShapeAppearanceModel
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Creates the pill-shaped account chips of the [AccountFilterBar]: a colored dot, the account name and the number of
 * unread messages in a small rounded badge. The selected chip is filled with the account color.
 */
internal class AccountChipFactory(private val context: Context) {
    /** The small colored marker in front of the label. */
    enum class Marker {
        /** No marker, e.g. for "All". */
        NONE,

        /** A round dot: a single account. */
        DOT,

        /** A rounded square: a group of several accounts. */
        GROUP,
    }

    private val density = context.resources.displayMetrics.density

    @Suppress("LongParameterList")
    fun create(
        label: String,
        unread: Int,
        accentColor: Int,
        marker: Marker,
        isSelected: Boolean,
    ): Chip {
        val showDot = marker != Marker.NONE
        val surfaceColor = MaterialColors.getColor(
            context,
            com.google.android.material.R.attr.colorSurface,
            Color.WHITE,
        )
        val onSurfaceColor = MaterialColors.getColor(
            context,
            com.google.android.material.R.attr.colorOnSurface,
            Color.BLACK,
        )
        val outlineColor = MaterialColors.getColor(
            context,
            com.google.android.material.R.attr.colorOutlineVariant,
            Color.LTGRAY,
        )
        val onAccentColor = if (ColorUtils.calculateLuminance(accentColor) > LIGHT_COLOR_LUMINANCE) {
            Color.BLACK
        } else {
            Color.WHITE
        }

        val textColor = if (isSelected) onAccentColor else onSurfaceColor
        val badgeBackground = if (isSelected) {
            ColorUtils.setAlphaComponent(onAccentColor, SELECTED_BADGE_ALPHA)
        } else {
            ColorUtils.blendARGB(surfaceColor, onSurfaceColor, UNSELECTED_BADGE_BLEND)
        }

        return Chip(context).apply {
            text = buildLabel(label, unread, badgeBackground, textColor)
            isCheckable = false
            isClickable = true
            contentDescription = if (unread > 0) "$label, $unread" else label

            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCornerSizes(RelativeCornerSize(HALF))
                .build()
            chipMinHeight = CHIP_HEIGHT_DP * density
            setEnsureMinTouchTargetSize(true)
            setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD))
            textSize = TEXT_SIZE_SP

            chipBackgroundColor = ColorStateList.valueOf(if (isSelected) accentColor else surfaceColor)
            setTextColor(textColor)
            chipStrokeWidth = density
            chipStrokeColor = ColorStateList.valueOf(if (isSelected) accentColor else outlineColor)
            rippleColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(accentColor, RIPPLE_ALPHA))

            chipStartPadding = HORIZONTAL_PADDING_DP * density
            chipEndPadding = HORIZONTAL_PADDING_DP * density
            textStartPadding = if (showDot) ICON_TEXT_GAP_DP * density else 0f
            textEndPadding = 0f

            if (showDot) {
                chipIcon = GradientDrawable().apply {
                    if (marker == Marker.GROUP) {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = GROUP_MARKER_RADIUS_DP * density
                    } else {
                        shape = GradientDrawable.OVAL
                    }
                    setColor(if (isSelected) onAccentColor else accentColor)
                }
                chipIconSize = (if (marker == Marker.GROUP) GROUP_MARKER_SIZE_DP else DOT_SIZE_DP) * density
                iconStartPadding = 0f
                iconEndPadding = 0f
                isChipIconVisible = true
            } else {
                isChipIconVisible = false
            }
        }
    }

    /**
     * The trailing "+ Group" chip that opens the dialog to create a new account group.
     */
    fun createAddChip(label: String): Chip {
        val onSurfaceVariant = MaterialColors.getColor(
            context,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            Color.DKGRAY,
        )
        val outlineColor = MaterialColors.getColor(
            context,
            com.google.android.material.R.attr.colorOutlineVariant,
            Color.LTGRAY,
        )
        return Chip(context).apply {
            text = "+  $label"
            isCheckable = false
            isClickable = true
            contentDescription = label
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCornerSizes(RelativeCornerSize(HALF))
                .build()
            chipMinHeight = CHIP_HEIGHT_DP * density
            setEnsureMinTouchTargetSize(true)
            textSize = TEXT_SIZE_SP
            setTextColor(onSurfaceVariant)
            chipBackgroundColor = ColorStateList.valueOf(Color.TRANSPARENT)
            chipStrokeWidth = density
            chipStrokeColor = ColorStateList.valueOf(outlineColor)
            chipStartPadding = HORIZONTAL_PADDING_DP * density
            chipEndPadding = HORIZONTAL_PADDING_DP * density
            textStartPadding = 0f
            textEndPadding = 0f
            isChipIconVisible = false
        }
    }

    private fun buildLabel(label: String, unread: Int, badgeColor: Int, textColor: Int): CharSequence {
        if (unread <= 0) return label
        val count = if (unread > MAX_COUNT) "$MAX_COUNT+" else unread.toString()
        return SpannableStringBuilder(label).append(" ").apply {
            val start = length
            append(count)
            setSpan(
                BadgeSpan(badgeColor, textColor, density),
                start,
                length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
    }

    /**
     * Draws the unread count as a small rounded badge next to the account name.
     */
    private class BadgeSpan(
        private val backgroundColor: Int,
        private val textColor: Int,
        private val density: Float,
    ) : ReplacementSpan() {
        private val horizontalPadding = BADGE_PADDING_DP * density
        private val minSize = BADGE_MIN_SIZE_DP * density
        private val gap = BADGE_GAP_DP * density

        private fun badgePaint(paint: Paint) = Paint(paint).apply {
            textSize = paint.textSize * BADGE_TEXT_SCALE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            val textWidth = badgePaint(paint).measureText(text, start, end)
            return (gap + max(minSize, textWidth + 2 * horizontalPadding)).roundToInt()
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
            val badgePaint = badgePaint(paint)
            val textWidth = badgePaint.measureText(text, start, end)
            val width = max(minSize, textWidth + 2 * horizontalPadding)
            val centerY = (top + bottom) / 2f
            val rect = RectF(x + gap, centerY - minSize / 2, x + gap + width, centerY + minSize / 2)

            val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = backgroundColor }
            canvas.drawRoundRect(rect, minSize / 2, minSize / 2, backgroundPaint)

            badgePaint.color = textColor
            badgePaint.isAntiAlias = true
            val textY = centerY - (badgePaint.descent() + badgePaint.ascent()) / 2
            canvas.drawText(text, start, end, rect.centerX() - textWidth / 2, textY, badgePaint)
        }
    }

    private companion object {
        const val CHIP_HEIGHT_DP = 36f
        const val TEXT_SIZE_SP = 14f
        const val HORIZONTAL_PADDING_DP = 12f
        const val ICON_TEXT_GAP_DP = 7f
        const val DOT_SIZE_DP = 8f
        const val GROUP_MARKER_SIZE_DP = 10f
        const val GROUP_MARKER_RADIUS_DP = 2.5f
        const val BADGE_PADDING_DP = 6f
        const val BADGE_MIN_SIZE_DP = 20f
        const val BADGE_GAP_DP = 4f
        const val BADGE_TEXT_SCALE = 0.85f
        const val MAX_COUNT = 99
        const val HALF = 0.5f
        const val LIGHT_COLOR_LUMINANCE = 0.5
        const val SELECTED_BADGE_ALPHA = 0x40
        const val UNSELECTED_BADGE_BLEND = 0.08f
        const val RIPPLE_ALPHA = 0x33
    }
}
