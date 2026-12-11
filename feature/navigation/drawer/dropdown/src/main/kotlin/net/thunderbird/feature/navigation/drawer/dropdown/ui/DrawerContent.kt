package net.thunderbird.feature.navigation.drawer.dropdown.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.k9mail.legacy.ui.folder.FolderNameFormatter
import net.thunderbird.components.ui.bolt.atom.DividerHorizontal
import net.thunderbird.components.ui.bolt.atom.Surface
import net.thunderbird.components.ui.bolt.atom.text.TextLabelLarge
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.feature.navigation.drawer.dropdown.R
import net.thunderbird.feature.navigation.drawer.dropdown.ui.DrawerContract.Event
import net.thunderbird.feature.navigation.drawer.dropdown.ui.DrawerContract.State
import net.thunderbird.feature.navigation.drawer.dropdown.ui.account.AccountListItem
import net.thunderbird.feature.navigation.drawer.dropdown.ui.common.DRAWER_WIDTH
import net.thunderbird.feature.navigation.drawer.dropdown.ui.common.getAdditionalWidth
import net.thunderbird.feature.navigation.drawer.dropdown.ui.folder.FolderListItem
import net.thunderbird.feature.navigation.drawer.dropdown.ui.setting.AccountSettingList

@Composable
internal fun DrawerContent(
    state: State,
    onEvent: (Event) -> Unit,
    modifier: Modifier = Modifier,
) {
    val additionalWidth = getAdditionalWidth()

    Surface(
        modifier = modifier
            .width(DRAWER_WIDTH + additionalWidth)
            .fillMaxHeight()
            .testTag("DrawerContent"),
        color = BoltTheme.colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            AccountsWithFolders(
                state = state,
                onEvent = onEvent,
                modifier = Modifier.weight(1f),
            )
            DividerHorizontal()
            AccountSettingList(
                onAddAccountClick = { onEvent(Event.OnAddAccountClick) },
                onSyncAllAccountsClick = { onEvent(Event.OnSyncAllAccounts) },
                onSettingsClick = { onEvent(Event.OnSettingsClick) },
                isLoading = state.isLoading,
            )
        }
    }
}

/**
 * All accounts in one list. The selected account is expanded in place and shows its folders directly below it,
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

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = BoltTheme.spacings.default),
    ) {
        item(key = "accounts_header") {
            TextLabelLarge(
                text = stringResource(R.string.navigation_drawer_dropdown_accounts_header),
                color = BoltTheme.colors.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = BoltTheme.spacings.quadruple,
                    vertical = BoltTheme.spacings.double,
                ),
            )
        }

        for (account in state.accounts) {
            val isSelected = account.id == state.selectedAccountId

            item(key = "account_${account.id}") {
                AccountListItem(
                    account = account,
                    onClick = { onEvent(Event.OnAccountClick(it)) },
                    selected = isSelected && state.selectedFolder == null,
                    showStarredCount = state.config.showStarredCount,
                    modifier = Modifier.padding(horizontal = BoltTheme.spacings.double),
                )
            }

            if (isSelected) {
                items(
                    items = state.rootFolder.children,
                    key = { "folder_${account.id}_${it.displayFolder?.folderId ?: '0'}" },
                ) { folder ->
                    val displayFolder = folder.displayFolder ?: return@items
                    FolderListItem(
                        displayFolder = displayFolder,
                        treeFolder = folder,
                        showStarredCount = state.config.showStarredCount,
                        onClick = { onEvent(Event.OnFolderClick(it)) },
                        folderNameFormatter = folderNameFormatter,
                        selectedFolderId = state.selectedFolder?.folderId,
                        isExpandInitial = state.config.expandAllFolder,
                        modifier = Modifier.padding(start = BoltTheme.spacings.quadruple),
                    )
                }
            }
        }
    }
}
