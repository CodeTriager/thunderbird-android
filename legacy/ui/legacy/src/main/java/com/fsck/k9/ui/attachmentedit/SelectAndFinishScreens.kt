package com.fsck.k9.ui.attachmentedit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fsck.k9.ui.R
import com.fsck.k9.ui.workflow.SendMode
import com.fsck.k9.ui.workflow.WorkflowOutput
import net.thunderbird.components.ui.bolt.atom.Checkbox
import net.thunderbird.components.ui.bolt.atom.CircularProgressIndicator
import net.thunderbird.components.ui.bolt.atom.button.ButtonFilled
import net.thunderbird.components.ui.bolt.atom.button.ButtonOutlined
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.icon.Icon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.text.TextBodyMedium
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.atom.text.TextLabelLarge
import net.thunderbird.components.ui.bolt.atom.text.TextLabelSmall
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.components.ui.bolt.atom.text.TextTitleMedium
import net.thunderbird.components.ui.bolt.atom.text.TextTitleSmall
import net.thunderbird.components.ui.bolt.theme.BoltTheme

private val PDF_COLOR = Color(0xFFC01C28)
private val IMAGE_COLOR = Color(0xFF0B7A6E)

@Composable
internal fun FileBadge(kind: EditableAttachment.Kind) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 36.dp, height = 44.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (kind == EditableAttachment.Kind.PDF) PDF_COLOR else IMAGE_COLOR),
    ) {
        TextLabelSmall(text = kind.name.replace("JPEG", "JPG"), color = Color.White)
    }
}

/**
 * Screen 1: pick the attachments to edit (several at once, or one via its pen button).
 */
@Suppress("LongMethod")
@Composable
internal fun SelectScreen(viewModel: AttachmentEditViewModel, onClose: () -> Unit) {
    val count = viewModel.selected.size
    val allSelected = count == viewModel.attachments.size
    Column(modifier = Modifier.fillMaxSize().background(BoltTheme.colors.surfaceContainerLow)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().background(BoltTheme.colors.surface).padding(4.dp),
        ) {
            IconAction(Icons.Outlined.Close, stringResource(R.string.attachment_edit_close), onClose)
            TextTitleMedium(text = stringResource(R.string.attachment_edit_select_title), modifier = Modifier.weight(1f))
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                    TextLabelLarge(
                        text = pluralStringResource(
                            R.plurals.attachment_edit_attachment_count,
                            viewModel.attachments.size,
                            viewModel.attachments.size,
                        ),
                        color = BoltTheme.colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    ButtonText(
                        text = stringResource(
                            if (allSelected) R.string.attachment_edit_select_none else R.string.attachment_edit_select_all,
                        ),
                        onClick = { viewModel.selectAll(!allSelected) },
                    )
                }
            }
            items(viewModel.attachments.indices.toList()) { index ->
                val attachment = viewModel.attachments[index]
                val checked = index in viewModel.selected
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(BoltTheme.colors.surface)
                        .border(
                            1.dp,
                            if (checked) BoltTheme.colors.primary else BoltTheme.colors.outlineVariant,
                            RoundedCornerShape(14.dp),
                        )
                        .clickable { viewModel.toggleSelected(index) }
                        .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    Checkbox(checked = checked, onCheckedChange = { viewModel.toggleSelected(index) })
                    FileBadge(attachment.kind)
                    TextTitleSmall(
                        text = attachment.displayName,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconAction(
                        icon = EditIcons.Pen,
                        description = stringResource(R.string.attachment_edit_edit_single),
                        onClick = { viewModel.startEditing(listOf(index)) },
                    )
                }
            }
            item {
                TextBodySmall(
                    text = stringResource(R.string.attachment_edit_select_hint),
                    color = BoltTheme.colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        Box(modifier = Modifier.fillMaxWidth().background(BoltTheme.colors.surface).padding(16.dp)) {
            ButtonFilled(
                text = if (count == 0) {
                    stringResource(R.string.attachment_edit_select_cta_none)
                } else {
                    pluralStringResource(R.plurals.attachment_edit_select_cta, count, count)
                },
                enabled = count > 0,
                icon = EditIcons.Signature,
                onClick = { viewModel.startEditing(viewModel.selected.toList()) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Screen 4: what was changed, and send as reply / forward or save.
 */
/** The emails a workflow prepares from the edited documents. */
internal class WorkflowFinish(
    val name: String,
    val outputs: List<Pair<WorkflowOutput, String>>,
    val prepared: Set<String>,
    val onPrepare: (WorkflowOutput) -> Unit,
    val onDone: () -> Unit,
)

@Suppress("LongMethod")
@Composable
internal fun FinishScreen(
    viewModel: AttachmentEditViewModel,
    canReply: Boolean,
    onReply: () -> Unit,
    onForward: () -> Unit,
    onSave: () -> Unit,
    onSaveTemplate: (Int) -> Unit = {},
    onManageTemplates: () -> Unit = {},
    workflow: WorkflowFinish? = null,
) {
    val editedCount = viewModel.editingOrder.count { viewModel.isEdited(it) }
    Column(modifier = Modifier.fillMaxSize().background(BoltTheme.colors.surfaceContainerLow)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().background(BoltTheme.colors.surface).padding(4.dp),
        ) {
            IconAction(
                icon = Icons.Outlined.ArrowBack,
                description = stringResource(R.string.attachment_edit_back),
                onClick = { viewModel.backToEditing() },
            )
            TextTitleMedium(text = stringResource(R.string.attachment_edit_finish_title), modifier = Modifier.weight(1f))
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 16.dp)) {
                    TextTitleLarge(
                        text = pluralStringResource(R.plurals.attachment_edit_finish_count, editedCount, editedCount),
                    )
                    TextBodyMedium(
                        text = stringResource(
                            R.string.attachment_edit_finish_info,
                            stringResource(R.string.attachment_edit_file_suffix),
                        ),
                        color = BoltTheme.colors.onSurfaceVariant,
                    )
                }
            }
            items(viewModel.editingOrder) { index ->
                val attachment = viewModel.attachments[index]
                val edited = viewModel.isEdited(index)
                val elementCount = viewModel.elementsOf(index).size
                val pages = viewModel.elementsOf(index).map { it.page + 1 }.distinct().sorted()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(BoltTheme.colors.surface)
                        .padding(12.dp),
                ) {
                    FileBadge(attachment.kind)
                    Column(modifier = Modifier.weight(1f)) {
                        TextTitleSmall(text = attachment.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextBodySmall(
                            text = if (edited) {
                                pluralStringResource(
                                    R.plurals.attachment_edit_finish_elements,
                                    elementCount,
                                    elementCount,
                                    pages.joinToString(", "),
                                )
                            } else {
                                stringResource(R.string.attachment_edit_finish_unedited)
                            },
                            color = BoltTheme.colors.onSurfaceVariant,
                        )
                        if (edited) {
                            val savedName = viewModel.savedTemplates[index]
                            if (savedName != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 8.dp),
                                ) {
                                    Icon(
                                        imageVector = EditIcons.Template,
                                        tint = BoltTheme.colors.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    TextBodySmall(
                                        text = stringResource(R.string.attachment_edit_template_saved_as, savedName),
                                        color = BoltTheme.colors.primary,
                                    )
                                }
                            } else {
                                ButtonText(
                                    text = stringResource(R.string.attachment_edit_template_save),
                                    enabled = !viewModel.isSavingTemplate,
                                    onClick = { onSaveTemplate(index) },
                                )
                            }
                        }
                    }
                    if (edited) {
                        Icon(imageVector = EditIcons.Check, tint = BoltTheme.colors.success, modifier = Modifier.size(22.dp))
                    } else {
                        Checkbox(
                            checked = index in viewModel.includeUnedited,
                            onCheckedChange = { viewModel.toggleIncludeUnedited(index) },
                        )
                    }
                }
            }
            if (viewModel.templates.isNotEmpty()) {
                item {
                    ButtonText(
                        text = pluralStringResource(
                            R.plurals.attachment_edit_template_manage,
                            viewModel.templates.size,
                            viewModel.templates.size,
                        ),
                        onClick = onManageTemplates,
                    )
                }
            }
            item {
                TextBodySmall(
                    text = stringResource(R.string.attachment_edit_template_info),
                    color = BoltTheme.colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                )
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth().background(BoltTheme.colors.surface).padding(16.dp),
        ) {
            if (viewModel.isExporting) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    TextBodyMedium(text = stringResource(R.string.attachment_edit_exporting))
                }
            } else if (workflow != null) {
                WorkflowActions(workflow, onSave)
            } else {
                if (canReply) {
                    ButtonFilled(
                        text = stringResource(R.string.attachment_edit_action_reply),
                        icon = EditIcons.Reply,
                        onClick = onReply,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (canReply) {
                        ButtonOutlined(
                            text = stringResource(R.string.attachment_edit_action_forward),
                            icon = EditIcons.Forward,
                            onClick = onForward,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    ButtonOutlined(
                        text = stringResource(R.string.attachment_edit_action_save),
                        icon = EditIcons.Download,
                        onClick = onSave,
                        modifier = Modifier.weight(1f),
                    )
                }
                TextBodySmall(
                    text = stringResource(R.string.attachment_edit_save_info),
                    color = BoltTheme.colors.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }
    }
}

@Composable
private fun WorkflowActions(workflow: WorkflowFinish, onSave: () -> Unit) {
    val next = workflow.outputs.firstOrNull { (output, _) -> output.id !in workflow.prepared }?.first
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(imageVector = EditIcons.Workflow, tint = BoltTheme.colors.primary, modifier = Modifier.size(20.dp))
        TextLabelLarge(
            text = stringResource(R.string.workflow_finish_title, workflow.name),
            color = BoltTheme.colors.primary,
            modifier = Modifier.weight(1f),
        )
    }
    workflow.outputs.forEach { (output, label) ->
        val prepared = output.id in workflow.prepared
        val text = if (prepared) stringResource(R.string.workflow_finish_prepared, label) else label
        val icon = when (output.mode) {
            SendMode.REPLY -> EditIcons.Reply
            SendMode.FORWARD -> EditIcons.Forward
            SendMode.NEW -> EditIcons.Forward
        }
        if (output.id == next?.id) {
            ButtonFilled(text = text, icon = icon, onClick = { workflow.onPrepare(output) }, modifier = Modifier.fillMaxWidth())
        } else {
            ButtonOutlined(
                text = text,
                icon = if (prepared) EditIcons.Check else icon,
                onClick = { workflow.onPrepare(output) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ButtonText(
            text = stringResource(R.string.attachment_edit_action_save),
            onClick = onSave,
            modifier = Modifier.weight(1f),
        )
        if (next == null) {
            ButtonFilled(
                text = stringResource(R.string.workflow_finish_done),
                icon = EditIcons.Check,
                onClick = workflow.onDone,
                modifier = Modifier.weight(1f),
            )
        } else {
            ButtonText(
                text = stringResource(R.string.workflow_finish_later),
                onClick = workflow.onDone,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
