package com.solstice.app.service

import android.Manifest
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
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.solstice.app.MainActivity

/**
 * WhatsApp-style Notification Helper with:
 * - MessagingStyle bubbles
 * - Inline Direct Reply (`RemoteInput`) straight from the notification shade
 * - Guaranteed buzz & notification sound for EVERY incoming message (`setOnlyAlertOnce(false)`)
 */
object AriaNotificationHelper {

    const val CHANNEL_MESSAGES = "aria_whatsapp_messages_v2"
    const val CHANNEL_CALLS = "aria_incoming_video_calls_v2"
    const val KEY_DIRECT_REPLY = "key_aria_direct_reply"
    const val NOTIF_ID_MESSAGE = 1042
    const val NOTIF_ID_CALL = 1043

    fun postWhatsAppMessageNotification(
        context: Context,
        senderName: String = "Aria",
        messageText: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(CHANNEL_MESSAGES, "Aria Messages", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(soundUri, attrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 240L, 120L, 240L)
            }
            nm.createNotificationChannel(channel)
        }

        val isAppLocked = (context.applicationContext as? com.solstice.app.SolsticeApplication)
            ?.preferences?.settings?.value?.appLockEnabled == true

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setSound(soundUri)
            .setVibrate(longArrayOf(0L, 240L, 120L, 240L))
            .setOnlyAlertOnce(false) // Buzz & chime for EVERY message!
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(openPi)

        if (isAppLocked) {
            // Privacy Shield: never expose Aria/Luna name or message preview outside when App Lock is enabled!
            builder
                .setContentTitle("Solstice")
                .setContentText("1 new message from Solstice")
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        } else {
            // Inline WhatsApp-style Reply directly from the notification shade!
            val remoteInput = RemoteInput.Builder(KEY_DIRECT_REPLY)
                .setLabel("Reply to $senderName...")
                .build()
            val replyIntent = Intent(context, AriaDirectReplyReceiver::class.java)
            val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val replyPi = PendingIntent.getBroadcast(context, 1055, replyIntent, replyFlags)
            val replyAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_send,
                "Reply",
                replyPi
            ).addRemoteInput(remoteInput).build()

            val senderPerson = Person.Builder().setName(senderName).build()
            val style = NotificationCompat.MessagingStyle(Person.Builder().setName("You").build())
                .addMessage(messageText, System.currentTimeMillis(), senderPerson)

            builder
                .setStyle(style)
                .setContentTitle(senderName)
                .setContentText(messageText)
                .addAction(replyAction)
        }

        nm.notify(NOTIF_ID_MESSAGE, builder.build())
    }
}
