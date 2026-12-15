package com.solstice.app.domain

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

data class LockScreenCallReadinessStatus(
    val canUseFullScreenIntent: Boolean = true,
    val canScheduleExactAlarms: Boolean = true,
    val hasNotificationPermission: Boolean = true
) {
    val isFullyReady: Boolean
        get() = canUseFullScreenIntent && canScheduleExactAlarms && hasNotificationPermission

    val missingSummary: String
        get() = when {
            !hasNotificationPermission -> "Notifications are disabled — allow notifications so scheduled calls can ring."
            !canUseFullScreenIntent -> "Android 14+ blocks full-screen incoming calls while locked until you enable 'Full-screen notifications' for Solstice."
            !canScheduleExactAlarms -> "Exact alarms are restricted — allow Alarms & Reminders so 4:00 AM calls fire on the exact minute."
            else -> "Lock-screen full-screen calls are ready."
        }
}

/**
 * Checks Android 14+ Full-Screen Intent permission, exact alarm scheduling, and notification
 * permission so 4:00 AM scheduled calls wake the screen and ring directly over the lock screen.
 */
object LockScreenCallReadiness {

    fun check(context: Context): LockScreenCallReadinessStatus {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val canFullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching { nm?.canUseFullScreenIntent() ?: false }.getOrDefault(false)
        } else {
            true
        }

        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val canExactAlarm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { am?.canScheduleExactAlarms() ?: true }.getOrDefault(true)
        } else {
            true
        }

        val hasNotifPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return LockScreenCallReadinessStatus(
            canUseFullScreenIntent = canFullScreen,
            canScheduleExactAlarms = canExactAlarm,
            hasNotificationPermission = hasNotifPerm
        )
    }

    fun openFullScreenCallSettings(context: Context) {
        val pkgUri = Uri.parse("package:${context.packageName}")
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkgUri)
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching { context.startActivity(intent); true }.getOrDefault(false)
        if (!launched) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }
}
