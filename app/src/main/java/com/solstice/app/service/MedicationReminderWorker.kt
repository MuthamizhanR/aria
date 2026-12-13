package com.solstice.app.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.solstice.app.MainActivity
import com.solstice.app.SolsticeApplication
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Periodic Medication & Supplement Schedule Reminder Worker.
 * Checks active medications every 30 minutes and sends a gentle reminder when a dose is due.
 */
class MedicationReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SolsticeApplication ?: return Result.success()
        val dao = app.database.dao()
        val today = LocalDate.now().toString()
        dao.resetDailyMedications(today)

        val now = LocalTime.now()
        val nowMinutes = now.hour * 60 + now.minute
        val dueMeds = dao.getAllMedications().filter { med ->
            if (!med.active || med.takenToday) return@filter false
            val parts = med.scheduleTime.split(":")
            val h = parts.getOrNull(0)?.toIntOrNull() ?: return@filter false
            val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
            val schedMinutes = h * 60 + m
            nowMinutes in schedMinutes..(schedMinutes + 45)
        }

        if (dueMeds.isEmpty()) return Result.success()

        val summary = dueMeds.joinToString(", ") { "${it.name} (${it.dosage})" }
        postReminder(
            applicationContext,
            title = "Solstice · Medicine Reminder",
            body = "Time for: $summary. Tap to mark taken and keep your healing streak alive."
        )
        return Result.success()
    }

    private fun postReminder(context: Context, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "solstice_med_reminders"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Medicine & Rehab Reminders", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, 2, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(2042, notif)
    }

    companion object {
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<MedicationReminderWorker>(30, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "solstice_med_reminders",
                ExistingPeriodicWorkPolicy.UPDATE,
                req
            )
        }
    }
}
