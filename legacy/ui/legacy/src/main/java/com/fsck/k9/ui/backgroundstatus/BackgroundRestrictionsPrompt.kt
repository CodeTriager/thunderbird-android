package com.fsck.k9.ui.backgroundstatus

import android.app.Activity
import com.fsck.k9.backgroundstatus.BackgroundSyncStatusStore
import com.fsck.k9.ui.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Asks the user, at most once per app start, to lift the system restrictions that delay new-mail notifications:
 * first the battery optimization exemption, then (on Honor and Huawei devices) the vendor's "App launch" setting.
 */
internal class BackgroundRestrictionsPrompt(
    private val statusStore: BackgroundSyncStatusStore,
) {
    fun maybeShow(activity: Activity) {
        if (shownThisProcess || activity.isFinishing) return

        when {
            !statusStore.isBatteryPromptDismissed &&
                !BackgroundRestrictions.isIgnoringBatteryOptimizations(activity) -> {
                shownThisProcess = true
                showBatteryDialog(activity)
            }

            BackgroundRestrictions.hasVendorAppLaunchManager &&
                !statusStore.isVendorHintDone &&
                BackgroundRestrictions.isIgnoringBatteryOptimizations(activity) -> {
                shownThisProcess = true
                showVendorDialog(activity)
            }
        }
    }

    private fun showBatteryDialog(activity: Activity) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.background_prompt_battery_title)
            .setMessage(R.string.background_prompt_battery_message)
            .setPositiveButton(R.string.background_prompt_battery_allow) { _, _ ->
                BackgroundRestrictions.requestIgnoreBatteryOptimizations(activity)
            }
            .setNeutralButton(R.string.background_prompt_later, null)
            .setNegativeButton(R.string.background_prompt_never) { _, _ ->
                statusStore.isBatteryPromptDismissed = true
            }
            .show()
    }

    private fun showVendorDialog(activity: Activity) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.background_prompt_vendor_title)
            .setMessage(R.string.background_prompt_vendor_message)
            .setPositiveButton(R.string.background_prompt_vendor_open) { _, _ ->
                statusStore.isVendorHintDone = true
                BackgroundRestrictions.openVendorAppLaunchSettings(activity)
            }
            .setNeutralButton(R.string.background_prompt_later, null)
            .setNegativeButton(R.string.background_prompt_vendor_done) { _, _ ->
                statusStore.isVendorHintDone = true
            }
            .show()
    }

    private companion object {
        @Volatile
        var shownThisProcess = false
    }
}
