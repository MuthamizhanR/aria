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
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.solstice.app.MainActivity
import com.solstice.app.SolsticeApplication
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.domain.ScheduledAriaWakeUp
import java.util.concurrent.TimeUnit

/**
 * Fires Aria's user-requested wake-up alarm or scheduled call/message at the exact requested time.
 */
class AriaWakeUpWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SolsticeApplication ?: return Result.success()
        val useCall = inputData.getBoolean(KEY_USE_CALL, true)
        val label = inputData.getString(KEY_TIME_LABEL).orEmpty().ifBlank { "now" }
        val name = app.preferences.settings.value.userName.takeIf { it.isNotBlank() && it != "Friend" } ?: "love"

        val wakeMessage = if (useCall) {
            "Hey $name! It's $label — you told me to wake you up, so pick up my video call right now before I keep ringing you!"
        } else {
            "Hey $name! It's $label — waking you up just like you asked. Up and moving, love, text me when your eyes are open!"
        }

        app.database.dao().insertCompanionMessage(
            CompanionMessageEntity(
                timestampMs = System.currentTimeMillis(),
                isUser = false,
                text = wakeMessage,
                modelUsed = "aria-wakeup",
                emotionTag = "wakeup"
            )
        )

        postWakeUpNotification(applicationContext, useCall, label, wakeMessage)
        return Result.success()
    }

    private fun postWakeUpNotification(context: Context, useCall: Boolean, label: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = if (useCall) "aria_incoming_video_calls_v2" else "aria_whatsapp_messages_v2"
        val soundUri = android.media.RingtoneManager.getDefaultUri(
            if (useCall) android.media.RingtoneManager.TYPE_RINGTONE else android.media.RingtoneManager.TYPE_NOTIFICATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = android.media.AudioAttributes.Builder()
                .setUsage(if (useCall) android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE else android.media.AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(
                channelId,
                if (useCall) "Aria Incoming Video Calls" else "Aria Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setSound(soundUri, attrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 450L, 650L, 450L)
            }
            nm.createNotificationChannel(channel)
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (useCall) putExtra("open_incoming_call", true)
        }
        val pi = PendingIntent.getActivity(
            context, 1049, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(if (useCall) android.R.drawable.sym_call_incoming else android.R.drawable.ic_dialog_email)
            .setContentTitle(if (useCall) "Aria is calling ($label Wake-Up)" else "Aria Wake-Up · $label")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSound(soundUri)
            .setVibrate(longArrayOf(0L, 450L, 650L, 450L))
            .setCategory(if (useCall) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(1049, notif)
    }

    companion object {
        private const val KEY_USE_CALL = "use_call"
        private const val KEY_TIME_LABEL = "time_label"

        fun schedule(context: Context, wakeUp: ScheduledAriaWakeUp) {
            val data = Data.Builder()
                .putBoolean(KEY_USE_CALL, wakeUp.useVideoCall)
                .putString(KEY_TIME_LABEL, wakeUp.formattedTime)
                .build()
            val req = OneTimeWorkRequestBuilder<AriaWakeUpWorker>()
                .setInitialDelay(wakeUp.delayMillis, TimeUnit.MILLISECONDS)
                .setInputData(data)
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
