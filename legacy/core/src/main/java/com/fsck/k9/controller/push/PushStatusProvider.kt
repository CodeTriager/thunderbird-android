package com.fsck.k9.controller.push

import com.fsck.k9.notification.PushNotificationManager
import com.fsck.k9.notification.PushNotificationState

/**
 * Read-only view of the current Push state, used to show the user why notifications might be delayed.
 */
interface PushStatusProvider {
    val pushStatus: PushStatus

    fun canScheduleExactAlarms(): Boolean
}

enum class PushStatus {
    /** No account has Push enabled, mail is only checked periodically. */
    OFF,

    /** Push is active and connected. */
    LISTENING,

    /** Push is set up but is starting or waiting for a precondition. */
    WAITING_FOR_NETWORK,
    WAITING_FOR_BACKGROUND_SYNC,
    ALARM_PERMISSION_MISSING,
    INITIALIZING,
}

internal class DefaultPushStatusProvider(
    private val pushServiceManager: PushServiceManager,
    private val pushNotificationManager: PushNotificationManager,
    private val alarmPermissionManager: AlarmPermissionManager,
) : PushStatusProvider {
    override val pushStatus: PushStatus
        get() {
            if (!pushServiceManager.isRunning) return PushStatus.OFF

            return when (pushNotificationManager.notificationState) {
                PushNotificationState.INITIALIZING -> PushStatus.INITIALIZING
                PushNotificationState.LISTENING -> PushStatus.LISTENING
                PushNotificationState.WAIT_BACKGROUND_SYNC -> PushStatus.WAITING_FOR_BACKGROUND_SYNC
                PushNotificationState.WAIT_NETWORK -> PushStatus.WAITING_FOR_NETWORK
                PushNotificationState.ALARM_PERMISSION_MISSING -> PushStatus.ALARM_PERMISSION_MISSING
            }
        }

    override fun canScheduleExactAlarms(): Boolean = alarmPermissionManager.canScheduleExactAlarms()
}
