package net.thunderbird.feature.navigation.drawer.dropdown.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.k9mail.legacy.ui.folder.FolderNameFormatter
import net.thunderbird.components.ui.bolt.atom.ClickableSurface
import net.thunderbird.components.ui.bolt.atom.DividerHorizontal
import net.thunderbird.components.ui.bolt.atom.Surface
import net.thunderbird.components.ui.bolt.atom.button.ButtonOutlined
import net.thunderbird.components.ui.bolt.atom.icon.Icon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.text.TextBodyMedium
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.atom.text.TextLabelLarge
import net.thunderbird.components.ui.bolt.atom.text.TextLabelMedium
import net.thunderbird.components.ui.bolt.atom.text.TextTitleSmall
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.feature.account.avatar.ui.Avatar
import net.thunderbird.feature.account.avatar.ui.AvatarSize
import net.thunderbird.feature.navigation.drawer.dropdown.R
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.DisplayAccount
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.DisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.DisplayTreeFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.MailDisplayAccount
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.MailDisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.PlaceholderDisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.UnifiedDisplayAccount
import net.thunderbird.feature.navigation.drawer.dropdown.ui.DrawerContract.Event
import net.thunderbird.feature.navigation.drawer.dropdown.ui.DrawerContract.State
import net.thunderbird.feature.navigation.drawer.dropdown.ui.common.DRAWER_WIDTH
import net.thunderbird.feature.navigation.drawer.dropdown.ui.common.getAdditionalWidth
import net.thunderbird.feature.navigation.drawer.dropdown.ui.common.getDisplayAccountAvatar
import net.thunderbird.feature.navigation.drawer.dropdown.ui.common.getDisplayAccountColor
import net.thunderbird.feature.navigation.drawer.dropdown.ui.common.getDisplayAccountName
import net.thunderbird.feature.navigation.drawer.dropdown.ui.folder.mapFolderName

private val RowShape = RoundedCornerShape(14.dp)
private val FolderRowShape = RoundedCornerShape(10.dp)
private val AccountRowMinHeight = 60.dp
private val FolderRowHeight = 40.dp
private val FolderIndent = 56.dp
private val BadgeMinSize = 22.dp
private val FolderNestingIndent = 16.dp

@Composable
internal fun DrawerContent(
    state: State,
    onEvent: (Event) -> Unit,
    modifier: Modifier = Modifier,
    onTasksClick: (() -> Unit)? = null,
    taskCount: Int = 0,
) {
    val additionalWidth = getAdditionalWidth()

    Surface(
        modifier = modifier
            .width(DRAWER_WIDTH + additionalWidth)
            .fillMaxHeight()
            .testTag("DrawerContent"),
        color = BoltTheme.colors.surface,
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 16.dp),
        ) {
            AccountsWithFolders(
                state = state,
                onEvent = onEvent,
                modifier = Modifier.weight(1f),
            )
            if (onTasksClick != null) {
                ButtonOutlined(
                    text = if (taskCount > 0) {
                        stringResource(R.string.navigation_drawer_dropdown_action_tasks_count, taskCount)
                    } else {
                        stringResource(R.string.navigation_drawer_dropdown_action_tasks)
                    },
                    onClick = onTasksClick,
                    icon = Icons.Outlined.Check,
                    contentPadding = BottomButtonPadding,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .padding(top = 4.dp),
                )
            }
            BottomActions(
                isLoading = state.isLoading,
                onSettingsClick = { onEvent(Event.OnSettingsClick) },
                onSyncClick = { onEvent(Event.OnSyncAllAccounts) },
            )
        }
    }
}

/**
 * All accounts in one list. The selected account expands in place and shows its folders directly below it,
 * so switching accounts never requires opening a separate account selector.
 */
@Composable
private fun AccountsWithFolders(
    state: State,
    onEvent: (Event) -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val folderNameFormatter = remember { FolderNameFormatter(resources) }
    // The chevron only expands/collapses an account; it never navigates. Expanding another account selects it in the
    // drawer (so its folders are loaded) without opening its inbox. Collapsing just hides the folders of the selected one.
    var isSelectedCollapsed by rememberSaveable(state.selectedAccountId) { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "accounts_header") {
            TextLabelMedium(
                text = stringResource(R.string.navigation_drawer_dropdown_accounts_header),
                color = BoltTheme.colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 6.dp),
            )
        }

        for (account in state.accounts) {
            val isSelected = account.id == state.selectedAccountId
            val isExpanded = isSelected && !isSelectedCollapsed

            item(key = "account_${account.id}") {
                AccountRow(
                    account = account,
                    isExpanded = isExpanded,
                    isHighlighted = isSelected && account is UnifiedDisplayAccount,
                    onClick = { onEvent(Event.OnAccountClick(account)) },
                    onToggleExpand = {
                        if (isSelected) {
                            isSelectedCollapsed = !isSelectedCollapsed
                        } else {
                            onEvent(Event.SelectAccount(account.id))
                        }
                    },
                )
            }

            if (isExpanded) {
                items(
                    items = state.rootFolder.children,
                    key = { "folder_${account.id}_${it.displayFolder?.folderId ?: '0'}" },
                ) { treeFolder ->
                    Column {
                        FolderRow(
                            treeFolder = treeFolder,
                            folderNameFormatter = folderNameFormatter,
                            selectedFolderId = state.selectedFolder?.folderId,
                            onClick = { folder -> onEvent(Event.OnFolderClick(folder)) },
                        )
                    }
                }
            }
        }

        item(key = "divider") {
            DividerHorizontal(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        }

        item(key = "add_account") {
            ClickableSurface(
                onClick = { onEvent(Event.OnAddAccountClick) },
                shape = RowShape,
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .padding(horizontal = 12.dp),
                ) {
                    Icon(imageVector = Icons.Outlined.Add, tint = BoltTheme.colors.primary)
                    TextLabelLarge(
                        text = stringResource(R.string.navigation_drawer_dropdown_action_add_account),
                        color = BoltTheme.colors.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountRow(
    account: DisplayAccount,
    isExpanded: Boolean,
    isHighlighted: Boolean,
    onClick: () -> Unit,
    onToggleExpand: () -> Unit,
) {
    val accountColor = getDisplayAccountColor(account)
    val isUnified = account is UnifiedDisplayAccount

    ClickableSurface(
        onClick = onClick,
        shape = RowShape,
        color = if (isHighlighted) BoltTheme.colors.secondaryContainer else Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .defaultMinSize(minHeight = if (isUnified) 52.dp else AccountRowMinHeight)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            if (isUnified) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(BoltTheme.colors.onSurfaceVariant),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AllInbox,
                        tint = BoltTheme.colors.surface,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Avatar(
                    avatar = getDisplayAccountAvatar(account),
                    color = accountColor,
                    size = AvatarSize.MEDIUM,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                TextTitleSmall(
                    text = if (isUnified) {
                        stringResource(R.string.navigation_drawer_dropdown_all_inboxes)
                    } else {
                        getDisplayAccountName(account)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (account is MailDisplayAccount && account.name != account.email) {
                    TextBodySmall(
                        text = account.email,
                        color = BoltTheme.colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (account.unreadMessageCount > 0) {
                CountBadge(
                    count = account.unreadMessageCount,
                    color = if (isUnified) BoltTheme.colors.primary else accountColor,
                )
            }

            // Separate touch target (48dp) so tapping the arrow doesn't trigger the row's navigation.
            ClickableSurface(
                onClick = onToggleExpand,
                shape = CircleShape,
                color = Color.Transparent,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        tint = BoltTheme.colors.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderRow(
    treeFolder: DisplayTreeFolder,
    folderNameFormatter: FolderNameFormatter,
    selectedFolderId: String?,
    onClick: (DisplayFolder) -> Unit,
    depth: Int = 0,
    parentPrefix: String? = "",
) {
    val displayFolder = treeFolder.displayFolder ?: return
    val hasChildren = treeFolder.children.isNotEmpty()
    val isExpanded = rememberSaveable(displayFolder.folderId) { mutableStateOf(false) }
    val unreadCount = if (hasChildren && !isExpanded.value) {
        treeFolder.totalUnreadCount
    } else {
        displayFolder.unreadMessageCount
    }
    val isSelected = displayFolder.folderId == selectedFolderId

    ClickableSurface(
        onClick = {
            if (displayFolder is PlaceholderDisplayFolder) {
                isExpanded.value = !isExpanded.value
            } else {
                onClick(displayFolder)
            }
        },
        shape = FolderRowShape,
        color = if (isSelected) BoltTheme.colors.secondaryContainer else Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = FolderIndent - 12.dp + FolderNestingIndent * depth),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .height(FolderRowHeight)
                .padding(start = 12.dp, end = if (hasChildren) 0.dp else 12.dp),
        ) {
            TextBodyMedium(
                text = mapFolderName(displayFolder, folderNameFormatter, parentPrefix),
                color = if (isSelected) BoltTheme.colors.onSecondaryContainer else BoltTheme.colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (unreadCount > 0) {
                TextLabelMedium(
                    text = unreadCount.toString(),
                    color = if (isSelected) BoltTheme.colors.onSecondaryContainer else BoltTheme.colors.onSurfaceVariant,
                )
            }
            if (hasChildren) {
                ClickableSurface(
                    onClick = { isExpanded.value = !isExpanded.value },
                    shape = CircleShape,
                    color = Color.Transparent,
                ) {
                    Icon(
                        imageVector = if (isExpanded.value) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        tint = BoltTheme.colors.onSurfaceVariant,
                        modifier = Modifier
                            .padding(10.dp)
                            .size(20.dp),
                    )
                }
            }
        }
    }

    if (hasChildren && isExpanded.value) {
        for (child in treeFolder.children) {
            FolderRow(
                treeFolder = child,
                folderNameFormatter = folderNameFormatter,
                selectedFolderId = selectedFolderId,
                onClick = onClick,
                depth = depth + 1,
                parentPrefix = when (displayFolder) {
                    is MailDisplayFolder -> displayFolder.folder.name
                    is PlaceholderDisplayFolder -> displayFolder.path
                    else -> null
                },
            )
        }
    }
}

@Composable
private fun CountBadge(count: Int, color: Color) {
    val textColor = if (color.luminance() > 0.5f) Color.Black else Color.White
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = BadgeMinSize, minHeight = BadgeMinSize)
            .clip(CircleShape)
            .background(color)
            .padding(horizontal = 7.dp),
    ) {
        TextLabelMedium(
            text = if (count > 99) "99+" else count.toString(),
            color = textColor,
        )
    }
}

private val BottomButtonPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)

@Composable
private fun BottomActions(
    isLoading: Boolean,
    onSettingsClick: () -> Unit,
    onSyncClick: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        ButtonOutlined(
            text = stringResource(R.string.navigation_drawer_dropdown_action_settings),
            onClick = onSettingsClick,
            icon = Icons.Outlined.Settings,
            contentPadding = BottomButtonPadding,
            modifier = Modifier.weight(1f),
        )
        ButtonOutlined(
            text = stringResource(R.string.navigation_drawer_dropdown_action_sync_short),
            onClick = onSyncClick,
            enabled = !isLoading,
            icon = Icons.Outlined.Sync,
            contentPadding = BottomButtonPadding,
            modifier = Modifier.weight(1f),
        )
    }
}
