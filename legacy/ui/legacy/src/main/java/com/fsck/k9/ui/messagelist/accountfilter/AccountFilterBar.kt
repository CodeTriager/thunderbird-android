package com.fsck.k9.ui.messagelist.accountfilter

import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.k9mail.legacy.message.controller.MessageCountsProvider
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderRole
import net.thunderbird.feature.search.legacy.LocalMessageSearch

/**
 * A horizontal row of chips shown below the message list toolbar that lets the user switch between the unified
 * inbox ("All"), the inbox of a single account and user-defined groups that combine the inboxes of several accounts.
 *
 * The bar only renders itself; navigation is delegated to the callbacks.
 */
internal class AccountFilterBar(
    private val container: View,
    private val chipGroup: ChipGroup,
    private val lifecycleOwner: LifecycleOwner,
    private val accountManager: LegacyAccountManager,
    private val messageCountsProvider: MessageCountsProvider,
    private val groupStore: AccountFilterGroupStore,
    private val allLabel: String,
    private val addGroupLabel: String,
    private val onAllSelected: () -> Unit,
    private val onAccountSelected: (LegacyAccount) -> Unit,
    private val onAccountLongPress: (LegacyAccount) -> Unit,
    private val onGroupSelected: (AccountFilterGroup) -> Unit,
    private val onGroupLongPress: (AccountFilterGroup) -> Unit,
    private val onAddGroup: () -> Unit,
) {
    sealed interface Selection {
        data object Hidden : Selection
        data object All : Selection
        data class Account(val accountId: AccountId) : Selection
        data class Group(val groupId: String) : Selection
    }

    private data class AccountEntry(val account: LegacyAccount, val unread: Int)
    private data class GroupEntry(val group: AccountFilterGroup, val unread: Int)
    private data class BarData(
        val unifiedUnread: Int,
        val accounts: List<AccountEntry>,
        val groups: List<GroupEntry>,
    )

    private val chipFactory = AccountChipFactory(chipGroup.context)
    private var selection: Selection = Selection.Hidden
    private var data: BarData? = null

    fun start() {
        lifecycleOwner.lifecycleScope.launch {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                observeBarData().collect { newData ->
                    data = newData
                    render()
                }
            }
        }
    }

    fun setSelection(newSelection: Selection) {
        if (selection == newSelection) return
        selection = newSelection
        render()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeBarData(): Flow<BarData> {
        return combine(accountManager.observeAll(), groupStore.groups) { accounts, groups ->
            accounts to groups
        }.flatMapLatest { (accounts, allGroups) ->
            val existingIds = accounts.map { it.id }.toSet()
            // Only groups that still contain at least two existing accounts make sense as a filter.
            val groups = allGroups
                .map { it.copy(accountIds = it.accountIds intersect existingIds) }
                .filter { it.accountIds.size >= MIN_GROUP_ACCOUNTS }

            val unifiedFlow = messageCountsProvider
                .getMessageCountsFlow(LocalMessageSearch.createUnifiedSearch(FolderRole.INBOX))
                .map { it.unread }
            val accountFlows = accounts.map { account -> account.unreadInboxCountFlow() }
            val groupFlows = groups.map { group ->
                messageCountsProvider.getMessageCountsFlow(createGroupSearch(group)).map { it.unread }
            }

            combine(listOf(unifiedFlow) + accountFlows + groupFlows) { counts ->
                BarData(
                    unifiedUnread = counts[0],
                    accounts = accounts.mapIndexed { index, account -> AccountEntry(account, counts[1 + index]) },
                    groups = groups.mapIndexed { index, group ->
                        GroupEntry(group, counts[1 + accounts.size + index])
                    },
                )
            }
        }
    }

    private fun LegacyAccount.unreadInboxCountFlow(): Flow<Int> {
        val inboxFolderId = inboxFolderId ?: return flowOf(0)
        val accountId = id
        val search = LocalMessageSearch().apply {
            addAccountId(accountId)
            addAllowedFolder(inboxFolderId)
        }
        return messageCountsProvider.getMessageCountsFlow(search).map { it.unread }
    }

    private fun render() {
        val currentData = data
        val currentSelection = selection

        // The filter only makes sense with more than one account.
        if (currentData == null || currentSelection == Selection.Hidden || currentData.accounts.size < 2) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE

        chipGroup.removeAllViews()
        chipGroup.addView(
            createChip(
                label = allLabel,
                unread = currentData.unifiedUnread,
                accentColor = ALL_CHIP_COLOR,
                marker = AccountChipFactory.Marker.NONE,
                isSelected = currentSelection == Selection.All,
                onClick = onAllSelected,
            ),
        )

        for (entry in currentData.groups) {
            val group = entry.group
            chipGroup.addView(
                createChip(
                    label = group.name,
                    unread = entry.unread,
                    accentColor = group.color,
                    marker = AccountChipFactory.Marker.GROUP,
                    isSelected = currentSelection == Selection.Group(group.id),
                    onClick = { onGroupSelected(group) },
                    onLongClick = { onGroupLongPress(group) },
                ),
            )
        }

        val hiddenAccountIds = hiddenAccountIds(currentData.groups.map { it.group }, currentSelection)
        for (entry in currentData.accounts) {
            val account = entry.account
            if (account.id in hiddenAccountIds) continue
            chipGroup.addView(
                createChip(
                    label = account.displayLabel(),
                    unread = entry.unread,
                    accentColor = account.profile.color,
                    marker = AccountChipFactory.Marker.DOT,
                    isSelected = currentSelection == Selection.Account(account.id),
                    onClick = { onAccountSelected(account) },
                    onLongClick = { onAccountLongPress(account) },
                ),
            )
        }

        chipGroup.addView(
            chipFactory.createAddChip(addGroupLabel).apply {
                setOnClickListener { onAddGroup() }
            },
        )
    }

    @Suppress("LongParameterList")
    private fun createChip(
        label: String,
        unread: Int,
        accentColor: Int,
        marker: AccountChipFactory.Marker,
        isSelected: Boolean,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null,
    ): Chip {
        return chipFactory.create(label, unread, accentColor, marker, isSelected).apply {
            setOnClickListener {
                if (!isSelected) onClick()
            }
            if (onLongClick != null) {
                setOnLongClickListener {
                    onLongClick()
                    true
                }
            }
        }
    }

    companion object {
        const val MIN_GROUP_ACCOUNTS = 2

        /** Neutral dark color of the "All" chip, as in the mockup. */
        private const val ALL_CHIP_COLOR = 0xFF3B3F48.toInt()

        /**
         * The inboxes of all accounts in [group]: a unified inbox search restricted to the group's accounts. The inbox
         * folder of each account is resolved when the search runs.
         */
        fun createGroupSearch(group: AccountFilterGroup): LocalMessageSearch {
            return LocalMessageSearch.createUnifiedSearch(FolderRole.INBOX).apply {
                group.accountIds.forEach { addAccountId(it) }
            }
        }

        /**
         * The accounts without a chip of their own because a group in [groups] stands for them. The selected account
         * is never hidden, so the bar always shows what is open.
         */
        fun hiddenAccountIds(groups: List<AccountFilterGroup>, selection: Selection): Set<AccountId> {
            val hidden = groups.filter { it.hideAccounts }.flatMap { it.accountIds }.toSet()
            return if (selection is Selection.Account) hidden - selection.accountId else hidden
        }

        fun LegacyAccount.displayLabel(): String {
            return profile.name.takeIf { it.isNotBlank() } ?: name?.takeIf { it.isNotBlank() } ?: email
        }
    }
}
