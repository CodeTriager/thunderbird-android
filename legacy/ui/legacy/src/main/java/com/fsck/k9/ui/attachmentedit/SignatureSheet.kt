package com.fsck.k9.ui.attachmentedit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fsck.k9.ui.R
import kotlin.math.max
import net.thunderbird.components.ui.bolt.atom.Switch
import net.thunderbird.components.ui.bolt.atom.button.ButtonFilled
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyMedium
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.atom.text.TextLabelLarge
import net.thunderbird.components.ui.bolt.atom.text.TextLabelMedium
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.components.ui.bolt.atom.Surface
import net.thunderbird.components.ui.bolt.theme.BoltTheme

internal val INK_BLACK = Color(0xFF1B1D22)
internal val INK_BLUE = Color(0xFF14306B)
private const val DARK_LUMINANCE = 0.4f

/** How [ink] is shown on the signature sheet; on a dark sheet dark ink is drawn light (it is still inserted dark). */
internal fun displayInk(ink: Color, darkSheet: Boolean): Color = when {
    !darkSheet -> ink
    ink == INK_BLUE -> Color(0xFF9DB8F2)
    else -> Color(0xFFF1F2F4)
}

/**
 * Bottom sheet to pick the saved signature/initials or draw a new one.
 */
@Suppress("LongMethod")
@Composable
internal fun SignatureSheet(
    store: SignatureStore,
    onDismiss: () -> Unit,
    onInsert: (StoredSignature, Int) -> Unit,
) {
    var savedSignature by remember { mutableStateOf(store.load(SignatureStore.Slot.SIGNATURE)) }
    var savedInitials by remember { mutableStateOf(store.load(SignatureStore.Slot.INITIALS)) }
    var slot by remember { mutableStateOf(SignatureStore.Slot.SIGNATURE) }
    var color by remember { mutableStateOf(INK_BLACK) }
    var keepSignature by remember { mutableStateOf(true) }
    // On a dark sheet black ink would be invisible: show it light while drawing, insert the real color.
    val darkSheet = BoltTheme.colors.surface.luminance() < DARK_LUMINANCE
    val inkOnSheet = displayInk(color, darkSheet)
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    val currentStroke = remember { mutableStateListOf<Offset>() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            // Surface sets the text color for light and dark theme.
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 20.dp),
                ) {
                    TextTitleLarge(text = stringResource(R.string.attachment_edit_signature_title))
    
                    if (savedSignature != null || savedInitials != null) {
                        TextLabelMedium(
                            text = stringResource(R.string.attachment_edit_signature_saved),
                            color = BoltTheme.colors.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SavedSignatureCard(
                                signature = savedSignature,
                                label = stringResource(R.string.attachment_edit_signature_slot_signature),
                                color = inkOnSheet,
                                modifier = Modifier.weight(1f),
                                onClick = { savedSignature?.let { onInsert(it, color.toArgb()) } },
                            )
                            SavedSignatureCard(
                                signature = savedInitials,
                                label = stringResource(R.string.attachment_edit_signature_slot_initials),
                                color = inkOnSheet,
                                modifier = Modifier.weight(1f),
                                onClick = { savedInitials?.let { onInsert(it, color.toArgb()) } },
                            )
                        }
                    }
    
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextLabelMedium(
                            text = stringResource(R.string.attachment_edit_signature_draw),
                            color = BoltTheme.colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        SegmentButton(
                            text = stringResource(R.string.attachment_edit_signature_slot_signature),
                            selected = slot == SignatureStore.Slot.SIGNATURE,
                            onClick = { slot = SignatureStore.Slot.SIGNATURE },
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        SegmentButton(
                            text = stringResource(R.string.attachment_edit_signature_slot_initials),
                            selected = slot == SignatureStore.Slot.INITIALS,
                            onClick = { slot = SignatureStore.Slot.INITIALS },
                        )
                    }
    
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(BoltTheme.colors.surfaceContainerLow)
                            .border(1.dp, BoltTheme.colors.outline, RoundedCornerShape(16.dp)),
                    ) {
                        if (strokes.isEmpty() && currentStroke.isEmpty()) {
                            TextBodySmall(
                                text = stringResource(R.string.attachment_edit_signature_pad_hint),
                                color = BoltTheme.colors.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                            )
                        }
                        val padLabel = stringResource(R.string.attachment_edit_signature_draw)
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .semantics {
                                    contentDescription = padLabel
                                }
                                .pointerInput(Unit) {
                                    detectTapGestures { offset -> strokes.add(listOf(offset)) }
                                }
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            currentStroke.clear()
                                            currentStroke.add(offset)
                                        },
                                        onDragEnd = {
                                            strokes.add(currentStroke.toList())
                                            currentStroke.clear()
                                        },
                                        onDragCancel = {
                                            strokes.add(currentStroke.toList())
                                            currentStroke.clear()
                                        },
                                    ) { change, _ ->
                                        change.consume()
                                        currentStroke.add(change.position)
                                    }
                                },
                        ) {
                            val baseline = size.height - 44.dp.toPx()
                            drawLine(
                                color = Color(0xFFAAB0BC),
                                start = Offset(20.dp.toPx(), baseline),
                                end = Offset(size.width - 20.dp.toPx(), baseline),
                                strokeWidth = 1.dp.toPx(),
                            )
                            val style = DrawStroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            for (stroke in strokes + listOf(currentStroke.toList())) {
                                if (stroke.isEmpty()) continue
                                if (stroke.size == 1) {
                                    drawCircle(inkOnSheet, radius = 1.5.dp.toPx(), center = stroke[0])
                                    continue
                                }
                                val path = Path().apply {
                                    moveTo(stroke[0].x, stroke[0].y)
                                    for (point in stroke.drop(1)) lineTo(point.x, point.y)
                                }
                                drawPath(path, inkOnSheet, style = style)
                            }
                        }
                    }
    
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextBodyMedium(text = stringResource(R.string.attachment_edit_signature_color))
                        Spacer(modifier = Modifier.width(10.dp))
                        ColorDot(INK_BLACK, selected = color == INK_BLACK, description = stringResource(R.string.attachment_edit_color_black)) { color = INK_BLACK }
                        Spacer(modifier = Modifier.width(8.dp))
                        ColorDot(INK_BLUE, selected = color == INK_BLUE, description = stringResource(R.string.attachment_edit_color_blue)) { color = INK_BLUE }
                        Spacer(modifier = Modifier.weight(1f))
                        ButtonText(
                            text = stringResource(R.string.attachment_edit_signature_clear),
                            onClick = {
                                strokes.clear()
                                currentStroke.clear()
                            },
                        )
                    }
    
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 56.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            TextBodyMedium(text = stringResource(R.string.attachment_edit_signature_remember))
                            TextBodySmall(
                                text = stringResource(R.string.attachment_edit_signature_remember_info),
                                color = BoltTheme.colors.onSurfaceVariant,
                            )
                        }
                        Switch(checked = keepSignature, onCheckedChange = { keepSignature = it })
                    }
    
                    if (savedSignature != null || savedInitials != null) {
                        ButtonText(
                            text = stringResource(R.string.attachment_edit_signature_delete_saved),
                            onClick = {
                                store.deleteAll()
                                savedSignature = null
                                savedInitials = null
                            },
                        )
                    }
    
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Spacer(modifier = Modifier.weight(1f))
                        ButtonText(text = stringResource(android.R.string.cancel), onClick = onDismiss)
                        ButtonFilled(
                            text = stringResource(R.string.attachment_edit_signature_insert),
                            enabled = strokes.isNotEmpty(),
                            onClick = {
                                val signature = normalize(strokes.toList()) ?: return@ButtonFilled
                                if (keepSignature) store.save(slot, signature)
                                onInsert(signature, color.toArgb())
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Moves the strokes into their bounding box (0..1) and records its aspect ratio. */
private fun normalize(strokes: List<List<Offset>>): StoredSignature? {
    val points = strokes.flatten()
    if (points.isEmpty()) return null
    var minX = points.minOf { it.x }
    var maxX = points.maxOf { it.x }
    var minY = points.minOf { it.y }
    var maxY = points.maxOf { it.y }
    // A little margin so the stroke width isn't cut off, and a minimum height for very flat signatures.
    val margin = max(maxX - minX, maxY - minY) * 0.04f + 4f
    minX -= margin
    maxX += margin
    minY -= margin
    maxY += margin
    val minHeight = (maxX - minX) * 0.2f
    if (maxY - minY < minHeight) {
        val extra = (minHeight - (maxY - minY)) / 2
        minY -= extra
        maxY += extra
    }
    val width = maxX - minX
    val height = maxY - minY
    return StoredSignature(
        strokes = strokes.filter { it.isNotEmpty() }.map { stroke ->
            Stroke(stroke.flatMap { listOf((it.x - minX) / width, (it.y - minY) / height) })
        },
        aspectRatio = width / height,
    )
}

@Composable
private fun SavedSignatureCard(
    signature: StoredSignature?,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(72.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, BoltTheme.colors.outlineVariant, RoundedCornerShape(14.dp))
            .clickable(enabled = signature != null, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        if (signature == null) {
            TextBodySmall(text = label, color = BoltTheme.colors.onSurfaceVariant)
        } else {
            Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                val boxHeight = size.height
                val boxWidth = minOf(size.width, boxHeight * signature.aspectRatio)
                val finalHeight = boxWidth / signature.aspectRatio
                drawIntoCanvas {
                    ElementPainter.drawInBox(
                        it.nativeCanvas,
                        ElementContent.Signature(signature.strokes, color.toArgb()),
                        (size.width - boxWidth) / 2,
                        (size.height - finalHeight) / 2,
                        boxWidth,
                        finalHeight,
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentButton(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) BoltTheme.colors.secondaryContainer else Color.Transparent)
            .border(
                1.dp,
                if (selected) BoltTheme.colors.primary else BoltTheme.colors.outlineVariant,
                RoundedCornerShape(18.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        TextLabelLarge(text = text)
    }
}

@Composable
private fun ColorDot(color: Color, selected: Boolean, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .border(2.dp, if (selected) BoltTheme.colors.primary else Color.Transparent, CircleShape)
            .padding(5.dp)
            .clip(CircleShape)
            .background(color)
            .border(1.dp, BoltTheme.colors.outlineVariant, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
    )
}
