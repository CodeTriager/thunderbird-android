package com.fsck.k9.ui.attachmentedit

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Line icons for the attachment editor (24×24, 2px stroke), drawn to match the mockup.
 */
internal object EditIcons {
    private fun icon(name: String, block: PathBuilder.() -> Unit): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        ).build()
    }

    val Text = icon("Text") {
        moveTo(5f, 6f); lineTo(5f, 4f); lineTo(19f, 4f); lineTo(19f, 6f)
        moveTo(12f, 4f); lineTo(12f, 20f)
        moveTo(9f, 20f); lineTo(15f, 20f)
    }

    val Signature = icon("Signature") {
        moveTo(3f, 17f)
        curveTo(6f, 16f, 7f, 11f, 9f, 11f)
        reflectiveCurveTo(10f, 16f, 12f, 16f)
        reflectiveCurveTo(15f, 12f, 17f, 12f)
        reflectiveCurveTo(19f, 15f, 21f, 15f)
        moveTo(3f, 21f); lineTo(21f, 21f)
    }

    val Date = icon("Date") {
        moveTo(6f, 5f); lineTo(18f, 5f)
        quadTo(20f, 5f, 20f, 7f); lineTo(20f, 18f)
        quadTo(20f, 20f, 18f, 20f); lineTo(6f, 20f)
        quadTo(4f, 20f, 4f, 18f); lineTo(4f, 7f)
        quadTo(4f, 5f, 6f, 5f); close()
        moveTo(4f, 10f); lineTo(20f, 10f)
        moveTo(9f, 3f); lineTo(9f, 7f)
        moveTo(15f, 3f); lineTo(15f, 7f)
    }

    val Check = icon("Check") {
        moveTo(5f, 12.5f); lineTo(9.5f, 17f); lineTo(19f, 7f)
    }

    val Cross = icon("Cross") {
        moveTo(6f, 6f); lineTo(18f, 18f)
        moveTo(18f, 6f); lineTo(6f, 18f)
    }

    val Undo = icon("Undo") {
        moveTo(9f, 14f); lineTo(4f, 9f); lineTo(9f, 4f)
        moveTo(4f, 9f); lineTo(15f, 9f)
        arcToRelative(5f, 5f, 0f, false, true, 0f, 10f)
        lineTo(12f, 19f)
    }

    val ChevronRight = icon("ChevronRight") {
        moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f)
    }

    val Pen = icon("Pen") {
        moveTo(12f, 20f); lineTo(21f, 20f)
        moveTo(16.5f, 3.5f)
        arcToRelative(2.1f, 2.1f, 0f, false, true, 3f, 3f)
        lineTo(7f, 19f); lineTo(3f, 20f); lineTo(4f, 16f); close()
    }

    val Forward = icon("Forward") {
        moveTo(15f, 14f); lineTo(20f, 9f); lineTo(15f, 4f)
        moveTo(20f, 9f); lineTo(10f, 9f)
        arcToRelative(6f, 6f, 0f, false, false, -6f, 6f)
        lineTo(4f, 19f)
    }

    val Reply = icon("Reply") {
        moveTo(9f, 14f); lineTo(4f, 9f); lineTo(9f, 4f)
        moveTo(4f, 9f); lineTo(14f, 9f)
        arcToRelative(6f, 6f, 0f, false, true, 6f, 6f)
        lineTo(20f, 19f)
    }

    val Download = icon("Download") {
        moveTo(12f, 4f); lineTo(12f, 15f)
        moveTo(7f, 10f); lineTo(12f, 15f); lineTo(17f, 10f)
        moveTo(5f, 20f); lineTo(19f, 20f)
    }

    /** A page with a placed field: used for document templates. */
    val Template = icon("Template") {
        moveTo(14f, 3f); lineTo(6f, 3f)
        arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
        lineTo(4f, 19f)
        arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
        lineTo(18f, 21f)
        arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
        lineTo(20f, 9f); close()
        moveTo(14f, 3f); lineTo(14f, 9f); lineTo(20f, 9f)
        moveTo(8f, 13f); lineTo(16f, 13f)
        moveTo(8f, 17f); lineTo(12f, 17f)
    }

    /** Three steps connected by a line: a workflow. */
    val Workflow = icon("Workflow") {
        moveTo(5f, 4f); lineTo(9f, 4f); lineTo(9f, 8f); lineTo(5f, 8f); close()
        moveTo(15f, 10f); lineTo(19f, 10f); lineTo(19f, 14f); lineTo(15f, 14f); close()
        moveTo(5f, 16f); lineTo(9f, 16f); lineTo(9f, 20f); lineTo(5f, 20f); close()
        moveTo(9f, 6f); lineTo(12f, 6f); lineTo(12f, 18f); lineTo(9f, 18f)
        moveTo(12f, 12f); lineTo(15f, 12f)
    }

    /** A light bulb: a suggestion. */
    val Idea = icon("Idea") {
        moveTo(9f, 18f); lineTo(15f, 18f)
        moveTo(10f, 21f); lineTo(14f, 21f)
        moveTo(9f, 15f)
        curveTo(9f, 13f, 6f, 12f, 6f, 9f)
        arcToRelative(6f, 6f, 0f, false, true, 12f, 0f)
        curveTo(18f, 12f, 15f, 13f, 15f, 15f)
        close()
    }
}
