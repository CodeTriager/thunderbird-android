package com.fsck.k9.ui.attachmentedit

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.Dialog
import net.thunderbird.components.ui.bolt.atom.Surface
import net.thunderbird.components.ui.bolt.atom.button.ButtonFilled
import net.thunderbird.components.ui.bolt.atom.text.TextTitleMedium
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fsck.k9.ui.R
import net.thunderbird.components.ui.bolt.atom.CircularProgressIndicator
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.icon.Icon
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.atom.text.TextLabelLarge
import net.thunderbird.components.ui.bolt.theme.BoltTheme

/**
 * Below the editor's top bar: "reading document…" while the text is recognized, then which template was recognized
 * and how many fields it placed, with a way to take them out again.
 */
@Composable
internal fun TemplateBanner(viewModel: AttachmentEditViewModel, index: Int) {
    val pick = viewModel.sourcePick
    if (pick != null) {
        SourcePickBanner(pick.kind, onCancel = viewModel::cancelSourcePick)
        return
    }
    val applied = viewModel.appliedTemplates[index]
    val reading = viewModel.readingText[index] == true
    if (applied == null && !reading) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(BoltTheme.colors.secondaryContainer)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        if (applied == null) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp))
            TextBodySmall(
                text = stringResource(R.string.attachment_edit_template_reading),
                color = BoltTheme.colors.onSecondaryContainer,
                modifier = Modifier.weight(1f).padding(vertical = 10.dp),
            )
        } else {
            Icon(
                imageVector = EditIcons.Template,
                tint = BoltTheme.colors.onSecondaryContainer,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                TextLabelLarge(
                    text = stringResource(R.string.attachment_edit_template_recognized, applied.name),
                    color = BoltTheme.colors.onSecondaryContainer,
                )
                TextBodySmall(
                    text = pluralStringResource(
                        R.plurals.attachment_edit_template_fields,
                        applied.elementIds.size,
                        applied.elementIds.size,
                    ),
                    color = BoltTheme.colors.onSecondaryContainer,
                )
            }
            ButtonText(
                text = stringResource(R.string.attachment_edit_template_remove),
                onClick = { viewModel.removeAppliedTemplate(index) },
                color = BoltTheme.colors.onSecondaryContainer,
            )
            ButtonText(
                text = stringResource(R.string.attachment_edit_template_ok),
                onClick = { viewModel.dismissAppliedTemplate(index) },
                color = BoltTheme.colors.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun SourcePickBanner(kind: SourceKind, onCancel: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(BoltTheme.colors.primary)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        TextBodySmall(
            text = stringResource(
                if (kind == SourceKind.DATE) {
                    R.string.attachment_edit_source_pick_date
                } else {
                    R.string.attachment_edit_source_pick_text
                },
            ),
            color = BoltTheme.colors.onPrimary,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        ButtonText(
            text = stringResource(R.string.attachment_edit_discard_cancel),
            onClick = onCancel,
            color = BoltTheme.colors.onPrimary,
        )
    }
}

/**
 * Shows what is written at a field's source (e.g. a handwritten date) and lets the user confirm or type the value.
 * Dates can be typed in any notation, also digits only ("170926"), and are inserted as dd.MM.yyyy.
 */
@Composable
internal fun SourceConfirmDialog(
    confirm: AttachmentEditViewModel.SourceConfirm,
    fileName: String,
    onConfirm: (String) -> Unit,
    onSkip: () -> Unit,
) {
    var value by remember(confirm) { mutableStateOf(confirm.guess) }
    val isDate = confirm.kind == SourceKind.DATE
    val preview = if (isDate) DateParser.parseInput(value) else value.trim().ifEmpty { null }
    Dialog(onDismissRequest = onSkip) {
        Surface(shape = RoundedCornerShape(24.dp)) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(20.dp),
            ) {
                TextTitleMedium(
                    text = stringResource(
                        if (isDate) R.string.attachment_edit_source_confirm_date else R.string.attachment_edit_source_confirm_text,
                    ),
                )
                TextBodySmall(
                    text = stringResource(R.string.attachment_edit_source_confirm_info, fileName),
                    color = BoltTheme.colors.onSurfaceVariant,
                )
                confirm.crop?.let { crop ->
                    Image(
                        bitmap = crop.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, BoltTheme.colors.outlineVariant, RoundedCornerShape(12.dp)),
                    )
                }
                TextFieldOutlined(
                    value = value,
                    onValueChange = { value = it },
                    label = stringResource(
                        if (isDate) R.string.attachment_edit_source_date_hint else R.string.attachment_edit_text_hint,
                    ),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (isDate) KeyboardType.Number else KeyboardType.Text,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (isDate) {
                    TextBodySmall(
                        text = preview?.let { stringResource(R.string.attachment_edit_source_date_preview, it) }
                            ?: stringResource(R.string.attachment_edit_source_date_invalid),
                        color = if (preview != null) BoltTheme.colors.primary else BoltTheme.colors.onSurfaceVariant,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Spacer(modifier = Modifier.weight(1f))
                    ButtonText(text = stringResource(R.string.attachment_edit_source_skip), onClick = onSkip)
                    ButtonFilled(
                        text = stringResource(R.string.attachment_edit_source_apply),
                        enabled = preview != null,
                        onClick = { onConfirm(value) },
                    )
                }
            }
        }
    }
}
