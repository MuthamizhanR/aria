package com.solstice.app.service

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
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
 * Fires Aria's user-requested wake-up alarm or scheduled call/message at the exact requested time,
 * even when the phone is locked and in deep Doze mode via `AlarmManager.setAlarmClock(...)`.
 */
class AriaWakeUpWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SolsticeApplication ?: return Result.success()
        val useCall = inputData.getBoolean(KEY_USE_CALL, true)
        val label = inputData.getString(KEY_TIME_LABEL).orEmpty().ifBlank { "now" }
        deliverWakeUpCall(app = app, context = applicationContext, useCall = useCall, label = label)
        return Result.success()
    }

    companion object {
        const val KEY_USE_CALL = "use_call"
        const val KEY_TIME_LABEL = "time_label"
        const val WAKEUP_NOTIFICATION_ID = 1049
        private const val REQ_WAKEUP_ALARM = 2049
        private const val REQ_OPEN_CALL = 2050
        private const val REQ_ANSWER_CALL = 2051
        private const val REQ_DECLINE_CALL = 2052

        suspend fun deliverWakeUpCall(
            app: SolsticeApplication,
            context: Context,
            useCall: Boolean,
            label: String
        ) {
            val settings = app.preferences.settings.value
            val companionName = settings.activeCompanionDisplayName
            val name = settings.userName.takeIf { it.isNotBlank() && it != "Friend" } ?: "love"

            val wakeMessage = if (useCall) {
                "Hey $name! It's $label — you told me to wake you up, so pick up my call right now before I keep ringing you!"
            } else {
                "Hey $name! It's $label — waking you up just like you asked. Up and moving, love, text me when your eyes are open!"
            }

            val sentAt = System.currentTimeMillis()
            app.database.dao().insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = sentAt,
                    isUser = false,
                    text = wakeMessage,
                    modelUsed = "aria-wakeup",
                    emotionTag = "wakeup"
                )
            )
            // Update real lastActiveMs so header "last seen" reflects this exact message timestamp
            com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(context, settings.companionProfileId, sentAt)

            postWakeUpNotification(context, companionName, useCall, label, wakeMessage)
        }

        fun postWakeUpNotification(
            context: Context,
            companionName: String,
            useCall: Boolean,
            label: String,
            body: String
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = if (useCall) "aria_incoming_video_calls_v2" else "aria_whatsapp_messages_v2"
            val soundUri = RingtoneManager.getDefaultUri(
                if (useCall) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(if (useCall) AudioAttributes.USAGE_NOTIFICATION_RINGTONE else AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val channel = NotificationChannel(
                    channelId,
                    if (useCall) "$companionName Incoming Calls" else "$companionName Messages",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    setSound(soundUri, attrs)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 450L, 650L, 450L)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(useCall)
                }
                nm.createNotificationChannel(channel)
            }

            val fullScreenIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (useCall) putExtra("open_incoming_call", true)
            }
            val fullScreenPi = PendingIntent.getActivity(
                context,
                REQ_OPEN_CALL,
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(if (useCall) android.R.drawable.sym_call_incoming else android.R.drawable.ic_dialog_email)
                .setContentTitle(if (useCall) "$companionName is calling ($label Wake-Up)" else "$companionName Wake-Up · $label")
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setSound(soundUri)
                .setVibrate(longArrayOf(0L, 450L, 650L, 450L))
                .setCategory(if (useCall) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setAutoCancel(true)
                .setContentIntent(fullScreenPi)

            if (useCall) {
                val answerIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("open_incoming_call_answer", true)
                }
                val answerPi = PendingIntent.getActivity(
                    context,
                    REQ_ANSWER_CALL,
                    answerIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val declineIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("decline_incoming_call", true)
                }
                val declinePi = PendingIntent.getActivity(
                    context,
                    REQ_DECLINE_CALL,
                    declineIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder
                    .setFullScreenIntent(fullScreenPi, true)
                    .setOngoing(true)
                    .addAction(android.R.drawable.ic_menu_call, "Answer", answerPi)
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Decline", declinePi)
            }

            val notif = builder.build()
            if (useCall) {
                notif.flags = notif.flags or Notification.FLAG_INSISTENT
            }
            nm.notify(WAKEUP_NOTIFICATION_ID, notif)
        }

        fun cancelWakeUpNotification(context: Context) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(WAKEUP_NOTIFICATION_ID)
            }
        }

        fun schedule(context: Context, wakeUp: ScheduledAriaWakeUp) {
            val appCtx = context.applicationContext
            val triggerAtMs = System.currentTimeMillis() + wakeUp.delayMillis.coerceAtLeast(5_000L)

            // Prefer AlarmManager.setAlarmClock so scheduled wake-up calls fire at the EXACT minute
            // even when the device is locked overnight in Doze mode.
            val scheduledExact = runCatching {
                val am = appCtx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val receiverIntent = Intent(appCtx, AriaWakeUpAlarmReceiver::class.java).apply {
                    putExtra(KEY_USE_CALL, wakeUp.useVideoCall)
                    putExtra(KEY_TIME_LABEL, wakeUp.formattedTime)
                }
                val alarmPi = PendingIntent.getBroadcast(
                    appCtx,
                    REQ_WAKEUP_ALARM,
                    receiverIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val showIntent = Intent(appCtx, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                val showPi = PendingIntent.getActivity(
                    appCtx,
                    REQ_WAKEUP_ALARM + 1,
                    showIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMs, showPi), alarmPi)
                true
            }.getOrDefault(false)

            if (!scheduledExact) {
                val data = Data.Builder()
                    .putBoolean(KEY_USE_CALL, wakeUp.useVideoCall)
                    .putString(KEY_TIME_LABEL, wakeUp.formattedTime)
                    .build()
                val req = OneTimeWorkRequestBuilder<AriaWakeUpWorker>()
                    .setInitialDelay(wakeUp.delayMillis, TimeUnit.MILLISECONDS)
                    .setInputData(data)
                    .build()
                WorkManager.getInstance(appCtx).enqueue(req)
            }
        }
    }
}
