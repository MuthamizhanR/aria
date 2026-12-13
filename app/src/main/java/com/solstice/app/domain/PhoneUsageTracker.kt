package com.solstice.app.domain

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.util.Calendar

data class DailyPhoneUsageSummary(
    val permissionGranted: Boolean = false,
    val totalMinutesToday: Int = 0,
    val socialMinutesToday: Int = 0,
    val lateNightMinutes: Int = 0,
    val topAppName: String = "",
    val topAppMinutes: Int = 0,
    val recentPackages: List<String> = emptyList()
) {
    val formattedTotal: String
        get() = when {
            !permissionGranted -> "Off"
            totalMinutesToday < 60 -> "${totalMinutesToday}m"
            else -> "${totalMinutesToday / 60}h ${totalMinutesToday % 60}m"
        }

    val isHeavyScreenTime: Boolean
        get() = permissionGranted && (totalMinutesToday >= 240 || socialMinutesToday >= 120)

    val isLateNightScrolling: Boolean
        get() = permissionGranted && lateNightMinutes >= 30
}

/**
 * Reads on-device daily phone screen time using Android's UsageStatsManager
 * after explicit user opt-in via Usage Access settings.
 */
object PhoneUsageTracker {

    private val socialAndVideoPackages = setOf(
        "com.instagram.android",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.google.android.youtube",
        "com.twitter.android",
        "com.reddit.frontpage",
        "com.snapchat.android",
        "com.facebook.katana",
        "com.whatsapp",
        "org.telegram.messenger"
    )

    fun hasUsageAccess(context: Context): Boolean = runCatching {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun openUsageAccessSettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun readTodayUsage(context: Context): DailyPhoneUsageSummary {
        if (!hasUsageAccess(context)) {
            return DailyPhoneUsageSummary(permissionGranted = false)
        }
        return runCatching {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                ?: return DailyPhoneUsageSummary(permissionGranted = true)
            val now = System.currentTimeMillis()
            val startOfDay = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startOfDay, now).orEmpty()
                .filter { it.totalTimeInForeground > 15_000L && it.packageName != context.packageName }

            val grouped = stats.groupBy { it.packageName }
                .mapValues { (_, list) -> list.sumOf { it.totalTimeInForeground } }
                .filterValues { it > 0L }

            val totalMs = grouped.values.sum()
            val socialMs = grouped.filterKeys { pkg ->
                pkg in socialAndVideoPackages || pkg.contains("social") || pkg.contains("reels")
            }.values.sum()

            // Estimate late-night activity from apps used between 11 PM and 5 AM
            val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val lateNightMs = if (currentHour >= 23 || currentHour < 5) {
                stats.filter {
                    val cal = Calendar.getInstance().apply { timeInMillis = it.lastTimeUsed }
                    val h = cal.get(Calendar.HOUR_OF_DAY)
                    h >= 23 || h < 5
                }.sumOf { it.totalTimeInForeground }
            } else 0L

            val topEntry = grouped.maxByOrNull { it.value }
            val topLabel = topEntry?.key?.let { resolveAppLabel(context, it) }.orEmpty()

            DailyPhoneUsageSummary(
                permissionGranted = true,
                totalMinutesToday = (totalMs / 60_000L).toInt(),
                socialMinutesToday = (socialMs / 60_000L).toInt(),
                lateNightMinutes = (lateNightMs / 60_000L).toInt().coerceAtMost((totalMs / 60_000L).toInt()),
                topAppName = topLabel,
                topAppMinutes = ((topEntry?.value ?: 0L) / 60_000L).toInt(),
                recentPackages = grouped.keys.take(20)
            )
        }.getOrElse {
            DailyPhoneUsageSummary(permissionGranted = true)
        }
    }

    private fun resolveAppLabel(context: Context, packageName: String): String = runCatching {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(packageName, 0)
        pm.getApplicationLabel(info).toString()
    }.getOrElse {
        packageName.substringAfterLast('.').replaceFirstChar { c -> c.uppercase() }
    }
}
