package com.fsck.k9.ui.messagelist.accountfilter

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.json.JSONArray
import org.json.JSONObject

/**
 * A user-defined filter that combines the inboxes of several accounts, e.g. "Arbeit" = work mail + team mailbox.
 */
data class AccountFilterGroup(
    val id: String,
    val name: String,
    val color: Int,
    val accountIds: Set<AccountId>,
    /** Whether the accounts of this group get no chip of their own next to the group. */
    val hideAccounts: Boolean = true,
)

/**
 * Stores [AccountFilterGroup]s locally on the device (SharedPreferences, JSON encoded).
 *
 * Groups are a pure display feature: nothing about the accounts themselves is changed.
 */
class AccountFilterGroupStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val groupsFlow = MutableStateFlow(load())

    val groups: StateFlow<List<AccountFilterGroup>> = groupsFlow.asStateFlow()

    fun findById(groupId: String): AccountFilterGroup? = groupsFlow.value.firstOrNull { it.id == groupId }

    fun findByAccountIds(accountIds: Set<AccountId>): AccountFilterGroup? {
        return groupsFlow.value.firstOrNull { it.accountIds == accountIds }
    }

    fun save(group: AccountFilterGroup) {
        val current = groupsFlow.value
        val updated = if (current.any { it.id == group.id }) {
            current.map { if (it.id == group.id) group else it }
        } else {
            current + group
        }
        persist(updated)
    }

    fun delete(groupId: String) {
        persist(groupsFlow.value.filterNot { it.id == groupId })
    }

    /**
     * Drops accounts that no longer exist from all groups, so a removed account doesn't linger in a filter.
     */
    fun retainAccounts(existingAccountIds: Set<AccountId>) {
        val current = groupsFlow.value
        val cleaned = current.map { it.copy(accountIds = it.accountIds intersect existingAccountIds) }
        if (cleaned != current) persist(cleaned)
    }

    private fun persist(groups: List<AccountFilterGroup>) {
        val json = JSONArray()
        for (group in groups) {
            json.put(
                JSONObject().apply {
                    put(KEY_ID, group.id)
                    put(KEY_NAME, group.name)
                    put(KEY_COLOR, group.color)
                    put(KEY_ACCOUNTS, JSONArray(group.accountIds.map { it.value.toString() }))
                    put(KEY_HIDE_ACCOUNTS, group.hideAccounts)
                },
            )
        }
        preferences.edit { putString(KEY_GROUPS, json.toString()) }
        groupsFlow.value = groups
    }

    private fun load(): List<AccountFilterGroup> {
        val raw = preferences.getString(KEY_GROUPS, null) ?: return emptyList()
        return try {
            val json = JSONArray(raw)
            (0 until json.length()).mapNotNull { index ->
                val item = json.optJSONObject(index) ?: return@mapNotNull null
                val accounts = item.optJSONArray(KEY_ACCOUNTS) ?: JSONArray()
                AccountFilterGroup(
                    id = item.getString(KEY_ID),
                    name = item.getString(KEY_NAME),
                    color = item.getInt(KEY_COLOR),
                    accountIds = (0 until accounts.length())
                        .mapNotNull { runCatching { AccountIdFactory.of(accounts.getString(it)) }.getOrNull() }
                        .toSet(),
                    hideAccounts = item.optBoolean(KEY_HIDE_ACCOUNTS, true),
                )
            }
        } catch (_: org.json.JSONException) {
            emptyList()
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "account_filter_groups"
        const val KEY_GROUPS = "groups"
        const val KEY_ID = "id"
        const val KEY_NAME = "name"
        const val KEY_COLOR = "color"
        const val KEY_ACCOUNTS = "accounts"
        const val KEY_HIDE_ACCOUNTS = "hide_accounts"
    }
}
