package com.fsck.k9.ui.messagelist.accountfilter

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEmpty
import assertk.assertions.isTrue
import com.fsck.k9.ui.R
import com.google.android.material.materialswitch.MaterialSwitch
import kotlin.test.Test
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AccountFilterGroupTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val work = AccountIdFactory.create()
    private val team = AccountIdFactory.create()
    private val group = AccountFilterGroup(id = "1", name = "Work", color = 0, accountIds = setOf(work, team))

    @Test
    fun `accounts of a group are hidden`() {
        val result = AccountFilterBar.hiddenAccountIds(listOf(group), AccountFilterBar.Selection.All)

        assertThat(result).containsExactlyInAnyOrder(work, team)
    }

    @Test
    fun `selected account stays visible`() {
        val result = AccountFilterBar.hiddenAccountIds(listOf(group), AccountFilterBar.Selection.Account(work))

        assertThat(result).containsExactlyInAnyOrder(team)
    }

    @Test
    fun `accounts stay visible when the group does not hide them`() {
        val groups = listOf(group.copy(hideAccounts = false))

        val result = AccountFilterBar.hiddenAccountIds(groups, AccountFilterBar.Selection.All)

        assertThat(result).isEmpty()
    }

    @Test
    fun `store keeps the setting`() {
        val shown = group.copy(id = "2", hideAccounts = false)
        AccountFilterGroupStore(context).apply {
            save(group)
            save(shown)
        }

        assertThat(AccountFilterGroupStore(context).groups.value).containsExactly(group, shown)
    }

    @Test
    fun `groups saved before the setting existed hide their accounts`() {
        context.getSharedPreferences("account_filter_groups", Context.MODE_PRIVATE).edit(commit = true) {
            putString("groups", """[{"id":"1","name":"Work","color":0,"accounts":["$work","$team"]}]""")
        }

        val result = AccountFilterGroupStore(context).groups.value.single()

        assertThat(result.hideAccounts).isTrue()
    }

    @Test
    fun `dialog saves the switch`() {
        val saved = mutableListOf<AccountFilterGroup>()
        AccountFilterGroupDialog.show(
            context = ContextThemeWrapper(
                context,
                com.google.android.material.R.style.Theme_Material3_Light_NoActionBar,
            ),
            accounts = emptyList(),
            existing = group,
            accountLabel = { "" },
            onSave = { saved += it },
            onDelete = {},
        )
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog

        dialog.findViewById<MaterialSwitch>(R.id.account_filter_group_hide_accounts)!!.performClick()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()

        assertThat(saved).containsExactly(group.copy(hideAccounts = false))
    }
}
