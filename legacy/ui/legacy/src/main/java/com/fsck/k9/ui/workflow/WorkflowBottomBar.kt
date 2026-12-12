package com.fsck.k9.ui.workflow

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.fsck.k9.ui.R
import com.fsck.k9.ui.attachmentedit.EditIcons
import net.thunderbird.components.ui.bolt.atom.DividerHorizontal
import net.thunderbird.components.ui.bolt.atom.icon.Icon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.text.TextLabelMedium
import net.thunderbird.components.ui.bolt.atom.text.TextLabelSmall
import net.thunderbird.components.ui.bolt.theme.BoltTheme

enum class BottomTab { MAILS, WORKFLOWS }

/**
 * Switches between the emails and the workflows. Shown at the bottom of both screens as soon as at least one workflow
 * exists.
 */
@Composable
fun MailWorkflowBottomBar(
    selected: BottomTab,
    openTasks: Int,
    onMails: () -> Unit,
    onWorkflows: () -> Unit,
    modifier: Modifier = Modifier,
    applyNavigationBarInsets: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth().background(BoltTheme.colors.surfaceContainer)) {
        DividerHorizontal()
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (applyNavigationBarInsets) {
                        Modifier.windowInsetsPadding(
                            WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = 6.dp),
        ) {
            BottomItem(
                label = stringResource(R.string.workflow_bottom_mails),
                icon = Icons.Outlined.Inbox,
                selected = selected == BottomTab.MAILS,
                badge = 0,
                onClick = onMails,
                modifier = Modifier.weight(1f),
            )
            BottomItem(
                label = stringResource(R.string.workflow_bottom_workflows),
                icon = EditIcons.Workflow,
                selected = selected == BottomTab.WORKFLOWS,
                badge = openTasks,
                onClick = onWorkflows,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BottomItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badge: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Box {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(32.dp)
                    .widthIn(min = 64.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) BoltTheme.colors.secondaryContainer else BoltTheme.colors.surfaceContainer),
            ) {
                Icon(
                    imageVector = icon,
                    tint = if (selected) BoltTheme.colors.onSecondaryContainer else BoltTheme.colors.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
            if (badge > 0) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 8.dp)
                        .widthIn(min = 18.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(50))
                        .background(BoltTheme.colors.error)
                        .padding(horizontal = 4.dp),
                ) {
                    TextLabelSmall(text = if (badge > 99) "99+" else badge.toString(), color = BoltTheme.colors.onError)
                }
            }
        }
        TextLabelMedium(
            text = label,
            color = if (selected) BoltTheme.colors.onSurface else BoltTheme.colors.onSurfaceVariant,
        )
    }
}
