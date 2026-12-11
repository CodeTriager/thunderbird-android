package com.fsck.k9.ui.messagelist.accountfilter

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.style.StyleSpan
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.text.inSpans
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.k9mail.legacy.message.controller.MessageCountsProvider
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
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
 * inbox ("All") and the inbox of a single account with one tap.
 *
 * The bar only renders itself; navigation is delegated to [onAllSelected] and [onAccountSelected].
 */
internal class AccountFilterBar(
    private val container: View,
    private val chipGroup: ChipGroup,
    private val lifecycleOwner: LifecycleOwner,
    private val accountManager: LegacyAccountManager,
    private val messageCountsProvider: MessageCountsProvider,
    private val allLabel: String,
    private val onAllSelected: () -> Unit,
    private val onAccountSelected: (LegacyAccount) -> Unit,
    private val onAccountLongPress: (LegacyAccount) -> Unit,
) {
    sealed interface Selection {
        data object Hidden : Selection
        data object All : Selection
        data class Account(val accountId: AccountId) : Selection
    }

    private data class AccountEntry(val account: LegacyAccount, val unread: Int)
    private data class BarData(val unifiedUnread: Int, val accounts: List<AccountEntry>)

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
        return accountManager.observeAll().flatMapLatest { accounts ->
            val unifiedFlow = messageCountsProvider
                .getMessageCountsFlow(LocalMessageSearch.createUnifiedSearch(FolderRole.INBOX))
                .map { it.unread }

            val accountFlows = accounts.map { account -> account.unreadInboxCountFlow() }

            if (accountFlows.isEmpty()) {
                unifiedFlow.map { BarData(it, emptyList()) }
            } else {
                combine(listOf(unifiedFlow) + accountFlows) { counts ->
                    BarData(
                        unifiedUnread = counts[0],
                        accounts = accounts.mapIndexed { index, account -> AccountEntry(account, counts[index + 1]) },
                    )
                }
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
                accentColor = MaterialColors.getColor(chipGroup, androidx.appcompat.R.attr.colorPrimary),
                showDot = false,
                isSelected = currentSelection == Selection.All,
                onClick = onAllSelected,
            ),
        )

        for (entry in currentData.accounts) {
            val account = entry.account
            chipGroup.addView(
                createChip(
                    label = account.displayLabel(),
                    unread = entry.unread,
                    accentColor = account.profile.color,
                    showDot = true,
                    isSelected = currentSelection == Selection.Account(account.id),
                    onClick = { onAccountSelected(account) },
                    onLongClick = { onAccountLongPress(account) },
                ),
            )
        }
    }

    @Suppress("LongParameterList")
    private fun createChip(
        label: String,
        unread: Int,
        accentColor: Int,
        showDot: Boolean,
        isSelected: Boolean,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null,
    ): Chip {
        val context = chipGroup.context
        val surfaceColor = MaterialColors.getColor(chipGroup, com.google.android.material.R.attr.colorSurface)
        val onSurfaceColor = MaterialColors.getColor(chipGroup, com.google.android.material.R.attr.colorOnSurface)
        val outlineColor = MaterialColors.getColor(chipGroup, com.google.android.material.R.attr.colorOutline)
        val onAccentColor = if (ColorUtils.calculateLuminance(accentColor) > LIGHT_COLOR_LUMINANCE) {
            Color.BLACK
        } else {
            Color.WHITE
        }

        return Chip(context).apply {
            text = buildLabel(label, unread)
            isCheckable = false
            isClickable = true
            contentDescription = if (unread > 0) "$label, $unread" else label

            chipBackgroundColor = ColorStateList.valueOf(if (isSelected) accentColor else surfaceColor)
            setTextColor(if (isSelected) onAccentColor else onSurfaceColor)
            chipStrokeWidth = resources.displayMetrics.density
            chipStrokeColor = ColorStateList.valueOf(if (isSelected) accentColor else outlineColor)

            if (showDot) {
                chipIcon = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (isSelected) onAccentColor else accentColor)
                    val size = (DOT_SIZE_DP * resources.displayMetrics.density).toInt()
                    setSize(size, size)
                }
                chipIconSize = DOT_SIZE_DP * resources.displayMetrics.density
                isChipIconVisible = true
                iconStartPadding = ICON_PADDING_DP * resources.displayMetrics.density
            } else {
                isChipIconVisible = false
            }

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

    private fun buildLabel(label: String, unread: Int): CharSequence {
        if (unread <= 0) return label
        return SpannableStringBuilder(label).append("  ").inSpans(StyleSpan(Typeface.BOLD)) {
            append(unread.toString())
        }
    }

    private fun LegacyAccount.displayLabel(): String {
        return profile.name.takeIf { it.isNotBlank() } ?: name?.takeIf { it.isNotBlank() } ?: email
    }

    private companion object {
        const val DOT_SIZE_DP = 8f
        const val ICON_PADDING_DP = 8f
        const val LIGHT_COLOR_LUMINANCE = 0.5
    }
}
