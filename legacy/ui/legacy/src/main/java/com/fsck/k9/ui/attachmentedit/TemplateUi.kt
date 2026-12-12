package com.fsck.k9.ui.attachmentedit

import androidx.compose.foundation.background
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
