package com.fsck.k9.ui.backgroundstatus

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.MenuItem
import android.widget.LinearLayout
import androidx.annotation.StringRes
import com.fsck.k9.backgroundstatus.BackgroundSyncStatusStore
import com.fsck.k9.controller.push.PushStatus
import com.fsck.k9.controller.push.PushStatusProvider
import com.fsck.k9.ui.R
import com.fsck.k9.ui.base.BaseActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.textview.MaterialTextView
import net.thunderbird.core.preference.BackgroundOps
import net.thunderbird.core.preference.GeneralSettingsManager
import org.koin.android.ext.android.inject

/**
 * Shows everything that influences whether new-mail notifications arrive on time, with a shortcut to fix each item.
 */
class BackgroundStatusActivity : BaseActivity() {
    private val pushStatusProvider: PushStatusProvider by inject()
    private val statusStore: BackgroundSyncStatusStore by inject()
    private val generalSettingsManager: GeneralSettingsManager by inject()

    private lateinit var rows: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setLayout(R.layout.background_status)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        rows = findViewById(R.id.background_status_rows)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    @Suppress("LongMethod")
    private fun render() {
        rows.removeAllViews()

        val notificationsEnabled = BackgroundRestrictions.areNotificationsEnabled(this)
        addRow(
            title = R.string.background_status_notifications,
            value = getString(
                if (notificationsEnabled) R.string.background_status_allowed else R.string.background_status_blocked,
            ),
            isOk = notificationsEnabled,
            action = if (notificationsEnabled) null else R.string.background_status_action_open_settings,
            onAction = { BackgroundRestrictions.openNotificationSettings(this) },
        )

        val ignoringBattery = BackgroundRestrictions.isIgnoringBatteryOptimizations(this)
        addRow(
            title = R.string.background_status_battery,
            value = getString(
                if (ignoringBattery) {
                    R.string.background_status_battery_exempt
                } else {
                    R.string.background_status_battery_optimized
                },
            ),
            isOk = ignoringBattery,
            action = if (ignoringBattery) null else R.string.background_prompt_battery_allow,
            onAction = { BackgroundRestrictions.requestIgnoreBatteryOptimizations(this) },
        )

        if (BackgroundRestrictions.hasVendorAppLaunchManager) {
            addRow(
                title = R.string.background_status_vendor,
                value = getString(R.string.background_status_vendor_value),
                isOk = null,
                action = R.string.background_prompt_vendor_open,
                onAction = {
                    statusStore.isVendorHintDone = true
                    BackgroundRestrictions.openVendorAppLaunchSettings(this)
                },
            )
        }

        val backgroundSyncEnabled = generalSettingsManager.getSettings().network.backgroundOps != BackgroundOps.NEVER
        addRow(
            title = R.string.background_status_background_sync,
            value = getString(
                if (backgroundSyncEnabled) {
                    R.string.background_status_allowed
                } else {
                    R.string.background_status_background_sync_off
                },
            ),
            isOk = backgroundSyncEnabled,
        )

        val pushStatus = pushStatusProvider.pushStatus
        addRow(
            title = R.string.background_status_push,
            value = getString(pushStatus.label()),
            isOk = when (pushStatus) {
                PushStatus.LISTENING -> true
                PushStatus.OFF, PushStatus.INITIALIZING -> null
                else -> false
            },
        )

        val canScheduleExactAlarms = pushStatusProvider.canScheduleExactAlarms()
        addRow(
            title = R.string.background_status_alarms,
            value = getString(
                if (canScheduleExactAlarms) R.string.background_status_allowed else R.string.background_status_blocked,
            ),
            isOk = canScheduleExactAlarms,
            action = if (canScheduleExactAlarms) null else R.string.background_status_action_open_settings,
            onAction = { BackgroundRestrictions.openExactAlarmSettings(this) },
        )

        addRow(
            title = R.string.background_status_last_sync,
            value = lastSyncText(),
            isOk = null,
        )
    }

    private fun lastSyncText(): String {
        val lastSuccess = statusStore.lastSuccessfulSync
        val lastFailure = statusStore.lastFailedSync

        val successText = if (lastSuccess > 0) {
            relativeTime(lastSuccess)
        } else {
            getString(R.string.background_status_never)
        }

        return if (lastFailure > lastSuccess) {
            val reason = statusStore.lastFailureMessage.orEmpty()
            getString(R.string.background_status_last_sync_failed, successText, relativeTime(lastFailure), reason)
                .trim()
        } else {
            successText
        }
    }

    private fun relativeTime(timestamp: Long): String {
        return DateUtils.getRelativeTimeSpanString(
            timestamp,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
        ).toString()
    }

    private fun PushStatus.label(): Int = when (this) {
        PushStatus.OFF -> R.string.background_status_push_off
        PushStatus.LISTENING -> R.string.background_status_push_listening
        PushStatus.INITIALIZING -> R.string.background_status_push_initializing
        PushStatus.WAITING_FOR_NETWORK -> R.string.background_status_push_wait_network
        PushStatus.WAITING_FOR_BACKGROUND_SYNC -> R.string.background_status_push_wait_sync
        PushStatus.ALARM_PERMISSION_MISSING -> R.string.background_status_push_alarm_missing
    }

    @Suppress("LongParameterList")
    private fun addRow(
        @StringRes title: Int,
        value: String,
        isOk: Boolean?,
        @StringRes action: Int? = null,
        onAction: () -> Unit = {},
    ) {
        val row = LayoutInflater.from(this).inflate(R.layout.background_status_row, rows, false)
        row.findViewById<MaterialTextView>(R.id.background_status_title).setText(title)

        val valueView = row.findViewById<MaterialTextView>(R.id.background_status_value)
        valueView.text = value
        val colorAttr = when (isOk) {
            false -> androidx.appcompat.R.attr.colorError
            else -> com.google.android.material.R.attr.colorOnSurfaceVariant
        }
        valueView.setTextColor(MaterialColors.getColor(valueView, colorAttr))

        val actionButton = row.findViewById<MaterialButton>(R.id.background_status_action)
        if (action != null) {
            actionButton.setText(action)
            actionButton.visibility = android.view.View.VISIBLE
            actionButton.setOnClickListener { onAction() }
        }

        rows.addView(row)
    }

    companion object {
        fun createIntent(context: Context): Intent = Intent(context, BackgroundStatusActivity::class.java)
    }
}
