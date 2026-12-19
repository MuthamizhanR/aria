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
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.solstice.app.IncomingCallActivity
import com.solstice.app.MainActivity
import com.solstice.app.SolsticeApplication
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.domain.ScheduledAriaWakeUp
import java.util.concurrent.TimeUnit

/**
 * Fires scheduled wake-up alarms and native full-screen incoming calls at the exact requested time,
 * using Android's `NotificationCompat.CallStyle.forIncomingCall(...)` + `IncomingCallActivity`
 * full-screen intent so calls arrive like genuine WhatsApp / cellular calls.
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
        private const val INCOMING_CALL_CHANNEL_ID = "solstice_native_incoming_calls_v3"

        suspend fun deliverWakeUpCall(
            app: SolsticeApplication,
            context: Context,
            useCall: Boolean,
            label: String
        ) {
            val settings = app.preferences.settings.value
            val profileId = settings.companionProfileId
            val companionName = settings.activeCompanionDisplayName
            val name = settings.userName.takeIf { it.isNotBlank() && it != "Friend" } ?: "hey"

            val wakeMessage = if (useCall) {
                "Hey $name! It's $label — you asked me to wake you up, pick up my call!"
            } else {
                "Hey $name! It's $label — waking you up just like you asked. Text me when you're up!"
            }

            val sentAt = System.currentTimeMillis()
            app.database.dao().insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = sentAt,
                    isUser = false,
                    text = wakeMessage,
                    modelUsed = "aria-wakeup",
                    emotionTag = "wakeup",
                    companionProfileId = profileId
                )
            )
            com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(context, profileId, sentAt)

            if (useCall) {
                postNativeIncomingCallNotification(
                    context = context,
                    companionName = companionName,
                    subtitle = wakeMessage,
                    wakeLabel = label,
                    isAppLocked = settings.appLockEnabled
                )
            } else {
                postWakeUpMessageNotification(context, companionName, label, wakeMessage)
            }
        }

        /**
         * Posts an authentic Android `CallStyle.forIncomingCall` notification paired with a
         * high-priority `fullScreenIntent` targeting `IncomingCallActivity` — matching how
         * WhatsApp and cellular dialers present incoming calls on Android.
         */
        fun postNativeIncomingCallNotification(
            context: Context,
            companionName: String,
            subtitle: String,
            wakeLabel: String = "",
            isAppLocked: Boolean = false
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val channel = NotificationChannel(
                    INCOMING_CALL_CHANNEL_ID,
                    "Solstice Incoming Calls",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Full-screen incoming voice calls"
                    setSound(ringtoneUri, attrs)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 450L, 650L, 450L, 1000L)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                }
                nm.createNotificationChannel(channel)
            }

            val callerDisplay = if (isAppLocked) "Solstice Call" else companionName
            val fullScreenIntent = IncomingCallActivity.createIntent(
                context = context,
                callerName = callerDisplay,
                subtitle = if (isAppLocked) "Unlock to answer" else subtitle.take(100),
                wakeLabel = wakeLabel
            )
            val fullScreenPi = PendingIntent.getActivity(
                context,
                REQ_OPEN_CALL,
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val answerIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_incoming_call_answer", true)
            }
            val answerPi = PendingIntent.getActivity(
                context,
                REQ_ANSWER_CALL,
                answerIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val declineIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("decline_incoming_call", true)
            }
            val declinePi = PendingIntent.getActivity(
                context,
                REQ_DECLINE_CALL,
                declineIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val callerPerson = Person.Builder()
                .setName(callerDisplay)
                .setImportant(true)
                .build()

            val notif = NotificationCompat.Builder(context, INCOMING_CALL_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle(callerDisplay)
                .setContentText(
                    if (wakeLabel.isNotBlank()) "Wake-up call · $wakeLabel"
                    else if (isAppLocked) "Incoming voice call"
                    else subtitle.take(80)
                )
                .setStyle(NotificationCompat.CallStyle.forIncomingCall(callerPerson, declinePi, answerPi))
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(
                    if (isAppLocked) NotificationCompat.VISIBILITY_PRIVATE
                    else NotificationCompat.VISIBILITY_PUBLIC
                )
                .setSound(ringtoneUri)
                .setVibrate(longArrayOf(0L, 450L, 650L, 450L))
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(fullScreenPi)
                .setFullScreenIntent(fullScreenPi, true)
                .build()

            notif.flags = notif.flags or Notification.FLAG_INSISTENT
            nm.notify(WAKEUP_NOTIFICATION_ID, notif)
        }

        private fun postWakeUpMessageNotification(
            context: Context,
            companionName: String,
            label: String,
            body: String
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "aria_whatsapp_messages_v2"
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val channel = NotificationChannel(
                    channelId,
                    "$companionName Messages",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    setSound(soundUri, attrs)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 250L, 150L, 250L)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(channel)
            }
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPi = PendingIntent.getActivity(
                context,
                REQ_OPEN_CALL,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle("$companionName Wake-Up · $label")
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setSound(soundUri)
                .setVibrate(longArrayOf(0L, 250L, 150L, 250L))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openPi)
                .build()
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
