package com.fsck.k9.ui.backgroundstatus

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri

/**
 * Helpers to detect and fix system restrictions that delay or prevent new-mail notifications, e.g. battery
 * optimization or the aggressive background management on Honor and Huawei devices.
 */
internal object BackgroundRestrictions {

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun areNotificationsEnabled(context: Context): Boolean {
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * Devices whose system software (MagicOS / EMUI) has its own "App launch" manager that stops apps in the
     * background regardless of Android's battery optimization setting.
     */
    val hasVendorAppLaunchManager: Boolean
        get() {
            val manufacturer = Build.MANUFACTURER.lowercase()
            val brand = Build.BRAND.lowercase()
            return VENDORS.any { it in manufacturer || it in brand }
        }

    /**
     * Opens the system dialog asking the user to exempt this app from battery optimization. Falls back to the list
     * of battery optimization settings, then to the app's system settings page.
     */
    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context) {
        val packageUri = "package:${context.packageName}".toUri()
        startFirstAvailable(
            context,
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            appDetailsIntent(context),
        )
    }

    /**
     * Opens the vendor's "App launch" screen where the user can allow the app to run in the background.
     */
    fun openVendorAppLaunchSettings(context: Context) {
        val vendorIntents = VENDOR_APP_LAUNCH_ACTIVITIES.map { (packageName, className) ->
            Intent().setComponent(ComponentName(packageName, className))
        }
        startFirstAvailable(context, *vendorIntents.toTypedArray(), appDetailsIntent(context))
    }

    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        startFirstAvailable(context, intent, appDetailsIntent(context))
    }

    fun openExactAlarmSettings(context: Context) {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        "package:${context.packageName}".toUri(),
                    ),
                )
            }
            add(appDetailsIntent(context))
        }
        startFirstAvailable(context, *intents.toTypedArray())
    }

    private fun appDetailsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
    }

    @Suppress("SwallowedException")
    private fun startFirstAvailable(context: Context, vararg intents: Intent) {
        for (intent in intents) {
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return
            } catch (e: ActivityNotFoundException) {
                // Try the next one
            } catch (e: SecurityException) {
                // Vendor activity not exported on this firmware; try the next one
            }
        }
    }

    private val VENDORS = listOf("honor", "huawei")

    private val VENDOR_APP_LAUNCH_ACTIVITIES = listOf(
        // Honor (MagicOS)
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.optimize.process.ProtectActivity",
        // Huawei (EMUI) and older Honor devices
        "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
    )
}
