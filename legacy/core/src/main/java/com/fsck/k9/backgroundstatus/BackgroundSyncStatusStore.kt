package com.fsck.k9.backgroundstatus

import android.content.Context
import androidx.core.content.edit
import app.k9mail.legacy.message.controller.SimpleMessagingListener
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId

/**
 * Remembers when mail was last synchronized successfully (or unsuccessfully), so the user can see whether background
 * sync is actually running on their device. Also stores whether the battery optimization prompt was dismissed.
 */
class BackgroundSyncStatusStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    val lastSuccessfulSync: Long
        get() = preferences.getLong(KEY_LAST_SUCCESS, 0L)

    val lastFailedSync: Long
        get() = preferences.getLong(KEY_LAST_FAILURE, 0L)

    val lastFailureMessage: String?
        get() = preferences.getString(KEY_LAST_FAILURE_MESSAGE, null)

    var isBatteryPromptDismissed: Boolean
        get() = preferences.getBoolean(KEY_BATTERY_PROMPT_DISMISSED, false)
        set(value) = preferences.edit { putBoolean(KEY_BATTERY_PROMPT_DISMISSED, value) }

    var isVendorHintDone: Boolean
        get() = preferences.getBoolean(KEY_VENDOR_HINT_DONE, false)
        set(value) = preferences.edit { putBoolean(KEY_VENDOR_HINT_DONE, value) }

    fun recordSuccess(timestamp: Long = System.currentTimeMillis()) {
        preferences.edit { putLong(KEY_LAST_SUCCESS, timestamp) }
    }

    fun recordFailure(message: String?, timestamp: Long = System.currentTimeMillis()) {
        preferences.edit {
            putLong(KEY_LAST_FAILURE, timestamp)
            putString(KEY_LAST_FAILURE_MESSAGE, message)
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "background_sync_status"
        const val KEY_LAST_SUCCESS = "last_successful_sync"
        const val KEY_LAST_FAILURE = "last_failed_sync"
        const val KEY_LAST_FAILURE_MESSAGE = "last_failure_message"
        const val KEY_BATTERY_PROMPT_DISMISSED = "battery_prompt_dismissed"
        const val KEY_VENDOR_HINT_DONE = "vendor_hint_done"
    }
}

/**
 * Records the outcome of every folder synchronization (manual, periodic or triggered by Push).
 */
class BackgroundSyncStatusListener(
    private val store: BackgroundSyncStatusStore,
) : SimpleMessagingListener() {
    override fun synchronizeMailboxFinished(accountId: AccountId, folderId: FolderId) {
        store.recordSuccess()
    }

    override fun synchronizeMailboxFailed(accountId: AccountId, folderId: FolderId, message: String?) {
        store.recordFailure(message)
    }
}
