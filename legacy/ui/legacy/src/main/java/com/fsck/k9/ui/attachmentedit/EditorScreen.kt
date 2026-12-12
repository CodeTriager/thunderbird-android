package com.fsck.k9.ui.attachmentedit

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import com.fsck.k9.ui.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext
import net.thunderbird.components.ui.bolt.atom.CircularProgressIndicator
import net.thunderbird.components.ui.bolt.atom.icon.Icon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.text.TextBodyMedium
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.atom.text.TextLabelMedium
import net.thunderbird.components.ui.bolt.atom.text.TextLabelSmall
import net.thunderbird.components.ui.bolt.atom.text.TextTitleSmall
import net.thunderbird.components.ui.bolt.theme.BoltTheme

internal enum class EditTool { TEXT, SIGNATURE, DATE, CHECK, CROSS }

/** Where a new element goes: the page most visible on screen and the middle of its visible part. */
internal data class InsertTarget(val page: Int, val centerX: Float, val centerY: Float, val pageAspect: Float)

@Suppress("LongMethod", "LongParameterList")
@Composable
internal fun EditorScreen(
    viewModel: AttachmentEditViewModel,
    onClose: () -> Unit,
    onToolSelected: (EditTool, InsertTarget) -> Unit,
    onEditText: (PageElement, Float) -> Unit,
) {
    val index = viewModel.currentAttachmentIndex
    val attachment = viewModel.attachments[index]
    val document = viewModel.documents[index]
    val listState = key(index) { rememberLazyListState() }
    val pageCount = (document as? AttachmentEditViewModel.DocumentState.Ready)?.renderer?.pageCount ?: 0
    val currentPage by remember(listState) { derivedStateOf { mostVisiblePage(listState) } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BoltTheme.colors.surfaceContainerHigh),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(BoltTheme.colors.surface)
                .padding(start = 4.dp, end = 8.dp, top = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(Icons.Outlined.Close, stringResource(R.string.attachment_edit_close), onClose)
                Column(modifier = Modifier.weight(1f)) {
                    TextTitleSmall(text = attachment.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextBodySmall(
                        text = buildString {
                            if (viewModel.editingOrder.size > 1) {
                                append(
                                    stringResource(
                                        R.string.attachment_edit_file_position,
                                        viewModel.currentPosition + 1,
                                        viewModel.editingOrder.size,
                                    ),
                                )
                                append(" · ")
                            }
                            if (pageCount > 0) {
                                append(stringResource(R.string.attachment_edit_page_position, currentPage + 1, pageCount))
                            }
                        },
                        color = BoltTheme.colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                IconAction(
                    icon = EditIcons.Undo,
                    description = stringResource(R.string.attachment_edit_undo),
                    onClick = { viewModel.undo() },
                    enabled = viewModel.canUndo,
                )
                PillButton(
                    text = stringResource(
                        if (viewModel.currentPosition < viewModel.editingOrder.lastIndex) {
                            R.string.attachment_edit_next
                        } else {
                            R.string.attachment_edit_done
                        },
                    ),
                    onClick = { viewModel.next() },
                )
            }

            if (viewModel.editingOrder.size > 1) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                ) {
                    itemsIndexed(viewModel.editingOrder) { position, attachmentIndex ->
                        FileTab(
                            label = "${position + 1} · ${viewModel.attachments[attachmentIndex].displayName}",
                            isSelected = position == viewModel.currentPosition,
                            isDone = viewModel.isEdited(attachmentIndex),
                            onClick = { viewModel.showDocument(position) },
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        TemplateBanner(viewModel, index)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (document) {
                null, AttachmentEditViewModel.DocumentState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                is AttachmentEditViewModel.DocumentState.Failed -> {
                    TextBodyMedium(
                        text = stringResource(R.string.attachment_edit_open_failed),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                    )
                }

                is AttachmentEditViewModel.DocumentState.Ready -> {
                    val renderer = document.renderer
                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(16.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(count = renderer.pageCount, key = { "${index}_$it" }) { page ->
                            PageView(
                                viewModel = viewModel,
                                attachmentIndex = index,
                                page = page,
                                renderer = renderer,
                                onEditText = { element -> onEditText(element, renderer.aspectRatio(page)) },
                            )
                        }
                        item(key = "hint") {
                            TextBodySmall(
                                text = stringResource(R.string.attachment_edit_hint),
                                color = BoltTheme.colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BoltTheme.colors.surface)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            val ready = document as? AttachmentEditViewModel.DocumentState.Ready
            val tools = listOf(
                Triple(EditTool.TEXT, EditIcons.Text, R.string.attachment_edit_tool_text),
                Triple(EditTool.SIGNATURE, EditIcons.Signature, R.string.attachment_edit_tool_signature),
                Triple(EditTool.DATE, EditIcons.Date, R.string.attachment_edit_tool_date),
                Triple(EditTool.CHECK, EditIcons.Check, R.string.attachment_edit_tool_check),
                Triple(EditTool.CROSS, EditIcons.Cross, R.string.attachment_edit_tool_cross),
            )
            for ((tool, icon, label) in tools) {
                ToolButton(
                    icon = icon,
                    label = stringResource(label),
                    enabled = ready != null,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (ready != null) onToolSelected(tool, insertTarget(listState, ready.renderer))
                    },
                )
            }
        }
    }
}

private fun mostVisiblePage(listState: LazyListState): Int {
    val info = listState.layoutInfo
    val viewportStart = info.viewportStartOffset
    val viewportEnd = info.viewportEndOffset
    val best = info.visibleItemsInfo
        .filter { it.key is String && (it.key as String) != "hint" }
        .maxByOrNull { min(it.offset + it.size, viewportEnd) - max(it.offset, viewportStart) }
    return best?.index ?: 0
}

private fun insertTarget(listState: LazyListState, renderer: DocumentRenderer): InsertTarget {
    val info = listState.layoutInfo
    val page = mostVisiblePage(listState).coerceIn(0, renderer.pageCount - 1)
    val item = info.visibleItemsInfo.firstOrNull { it.index == page }
    val centerY = if (item != null && item.size > 0) {
        val visibleTop = max(item.offset, info.viewportStartOffset)
        val visibleBottom = min(item.offset + item.size, info.viewportEndOffset)
        (((visibleTop + visibleBottom) / 2f - item.offset) / item.size).coerceIn(0.1f, 0.9f)
    } else {
        0.5f
    }
    return InsertTarget(page, centerX = 0.5f, centerY = centerY, pageAspect = renderer.aspectRatio(page))
}

@Suppress("LongMethod")
@Composable
private fun PageView(
    viewModel: AttachmentEditViewModel,
    attachmentIndex: Int,
    page: Int,
    renderer: DocumentRenderer,
    onEditText: (PageElement) -> Unit,
) {
    val aspect = renderer.aspectRatio(page)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .shadow(2.dp)
            .background(Color.White)
            .pointerInput(Unit) { detectTapGestures { viewModel.selectedElementId = null } },
    ) {
        val pageWidth = constraints.maxWidth.toFloat()
        val pageHeight = constraints.maxHeight.toFloat()
        var bitmap by remember(renderer, page) { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(renderer, page, constraints.maxWidth) {
            val width = min(constraints.maxWidth, MAX_RENDER_WIDTH).coerceAtLeast(1)
            bitmap = withContext(EditDispatchers.render) { renderer.render(page, width) }
        }
        bitmap?.let { Image(bitmap = it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize()) }

        val selected = viewModel.elementsOf(attachmentIndex).firstOrNull { it.id == viewModel.selectedElementId }
        val source = (selected?.content as? ElementContent.Text)?.source
        if (source != null && source.page == page && viewModel.sourcePick == null) {
            SourceHighlight(source.box)
        }

        val pageElements = viewModel.elementsOf(attachmentIndex).filter { it.page == page }
        for (element in pageElements) {
            key(element.id) {
                ElementView(
                    element = element,
                    pageWidth = pageWidth,
                    pageHeight = pageHeight,
                    isSelected = viewModel.selectedElementId == element.id,
                    viewModel = viewModel,
                    onEditText = onEditText,
                )
            }
        }

        if (viewModel.sourcePick != null) {
            PickOverlay(viewModel, page, pageWidth, pageHeight)
        }
    }
}

/** Marks where the selected field takes its value from. */
@Composable
private fun SourceHighlight(box: TextBox) {
    val color = BoltTheme.colors.tertiary
    Canvas(modifier = Modifier.fillMaxSize()) {
        val topLeft = Offset(box.left * size.width, box.top * size.height)
        val boxSize = Size(box.width * size.width, box.height * size.height)
        drawRect(color.copy(alpha = 0.15f), topLeft, boxSize)
        drawRect(
            color,
            topLeft,
            boxSize,
            style = Stroke(
                width = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
            ),
        )
    }
}

/** While choosing a field's source: tap on the value, or drag a frame around it (e.g. handwriting). */
@Composable
private fun PickOverlay(viewModel: AttachmentEditViewModel, page: Int, pageWidth: Float, pageHeight: Float) {
    var start by remember { mutableStateOf<Offset?>(null) }
    var end by remember { mutableStateOf<Offset?>(null) }
    val color = BoltTheme.colors.primary
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .background(color.copy(alpha = 0.05f))
            .pointerInput(page, pageWidth, pageHeight) {
                detectTapGestures { offset ->
                    viewModel.pickSource(page, offset.x / pageWidth, offset.y / pageHeight, area = null)
                }
            }
            .pointerInput(page, pageWidth, pageHeight) {
                detectDragGestures(
                    onDragStart = { start = it; end = it },
                    onDrag = { change, _ -> end = change.position },
                    onDragCancel = { start = null; end = null },
                    onDragEnd = {
                        val a = start
                        val b = end
                        start = null
                        end = null
                        if (a != null && b != null) {
                            val area = TextBox(
                                (min(a.x, b.x) / pageWidth).coerceIn(0f, 1f),
                                (min(a.y, b.y) / pageHeight).coerceIn(0f, 1f),
                                (max(a.x, b.x) / pageWidth).coerceIn(0f, 1f),
                                (max(a.y, b.y) / pageHeight).coerceIn(0f, 1f),
                            )
                            viewModel.pickSource(page, area.left, area.top, area)
                        }
                    },
                )
            },
    ) {
        val a = start
        val b = end
        if (a != null && b != null) {
            val topLeft = Offset(min(a.x, b.x), min(a.y, b.y))
            val frame = Size(kotlin.math.abs(a.x - b.x), kotlin.math.abs(a.y - b.y))
            drawRect(color.copy(alpha = 0.18f), topLeft, frame)
            drawRect(color, topLeft, frame, style = Stroke(width = 2.dp.toPx()))
        }
    }
}

@Suppress("LongMethod", "LongParameterList")
@Composable
private fun ElementView(
    element: PageElement,
    pageWidth: Float,
    pageHeight: Float,
    isSelected: Boolean,
    viewModel: AttachmentEditViewModel,
    onEditText: (PageElement) -> Unit,
) {
    val density = LocalDensity.current
    val current by rememberUpdatedState(element)
    val left = element.x * pageWidth
    val top = element.y * pageHeight
    val width = element.width * pageWidth
    val height = element.height * pageHeight
    val primary = BoltTheme.colors.primary
    val handleSize = 28.dp
    val handlePx = with(density) { handleSize.toPx() }

    Box(
        modifier = Modifier
            .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
            .size(with(density) { width.toDp() }, with(density) { height.toDp() })
            .pointerInput(element.id) {
                detectTapGestures(
                    onTap = { viewModel.selectedElementId = current.id },
                    onDoubleTap = { if (current.content is ElementContent.Text) onEditText(current) },
                )
            }
            .pointerInput(element.id, pageWidth, pageHeight) {
                detectDragGestures(
                    onDragStart = {
                        viewModel.selectedElementId = current.id
                        viewModel.beginChange()
                    },
                ) { change, drag ->
                    change.consume()
                    viewModel.updateElement(current.id) {
                        it.copy(
                            x = (it.x + drag.x / pageWidth).coerceIn(0f, (1f - it.width).coerceAtLeast(0f)),
                            y = (it.y + drag.y / pageHeight).coerceIn(0f, (1f - it.height).coerceAtLeast(0f)),
                        )
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawIntoCanvas {
                ElementPainter.drawInBox(it.nativeCanvas, element.content, 0f, 0f, size.width, size.height)
            }
            if (isSelected) {
                drawRect(
                    color = primary,
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                    ),
                )
            }
        }
    }

    if (isSelected) {
        val deleteLabel = stringResource(R.string.attachment_edit_delete_element)
        // Delete, top right.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset { IntOffset((left + width - handlePx / 2).roundToInt(), (top - handlePx / 2).roundToInt()) }
                .size(handleSize)
                .clip(CircleShape)
                .background(BoltTheme.colors.inverseSurface)
                .semantics { contentDescription = deleteLabel }
                .clickable { viewModel.deleteElement(element.id) },
        ) {
            Icon(imageVector = EditIcons.Cross, tint = BoltTheme.colors.inverseOnSurface, modifier = Modifier.size(14.dp))
        }

        // Resize, bottom right: keeps the aspect ratio so text and signatures don't get distorted.
        Box(
            modifier = Modifier
                .offset {
                    IntOffset((left + width - handlePx / 2).roundToInt(), (top + height - handlePx / 2).roundToInt())
                }
                .size(handleSize)
                .padding(6.dp)
                .clip(CircleShape)
                .background(Color.White)
                .border(2.dp, primary, CircleShape)
                .pointerInput(element.id, pageWidth, pageHeight) {
                    detectDragGestures(onDragStart = { viewModel.beginChange() }) { change, drag ->
                        change.consume()
                        viewModel.updateElement(current.id) {
                            val ratio = (it.height * pageHeight) / (it.width * pageWidth)
                            val minWidth = MIN_ELEMENT_SIZE_PX / pageWidth
                            val maxWidth = min(1f - it.x, (1f - it.y) * pageHeight / (ratio * pageWidth))
                            val newWidth = (it.width + drag.x / pageWidth).coerceIn(minWidth, max(minWidth, maxWidth))
                            it.copy(width = newWidth, height = newWidth * pageWidth * ratio / pageHeight)
                        }
                    }
                },
        )
    }
}

@Composable
internal fun IconAction(icon: ImageVector, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        Icon(
            imageVector = icon,
            tint = if (enabled) BoltTheme.colors.onSurface else BoltTheme.colors.outlineVariant,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
internal fun PillButton(text: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(BoltTheme.colors.primary)
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
    ) {
        TextLabelMedium(text = text, color = BoltTheme.colors.onPrimary)
        Icon(imageVector = EditIcons.ChevronRight, tint = BoltTheme.colors.onPrimary, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun FileTab(label: String, isSelected: Boolean, isDone: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .heightIn(min = 36.dp)
            .width(160.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (isSelected) BoltTheme.colors.secondaryContainer else BoltTheme.colors.surface)
            .border(
                width = 1.dp,
                color = if (isSelected) BoltTheme.colors.primary else BoltTheme.colors.outlineVariant,
                shape = RoundedCornerShape(18.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (isDone) BoltTheme.colors.success else BoltTheme.colors.outlineVariant),
        )
        TextLabelMedium(
            text = label,
            color = if (isSelected) BoltTheme.colors.onSecondaryContainer else BoltTheme.colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ToolButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 52.dp, height = 32.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(BoltTheme.colors.secondaryContainer),
        ) {
            Icon(imageVector = icon, tint = BoltTheme.colors.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        TextLabelSmall(text = label, maxLines = 1)
    }
}

private const val MAX_RENDER_WIDTH = 2000
private const val MIN_ELEMENT_SIZE_PX = 24f
