package com.solstice.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.solstice.app.MainActivity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Microphone Foreground Service keeping Aria/Luna live voice calls fully active when
 * the phone screen is locked, turned off, or the app is in the background.
 *
 * - Holds `FOREGROUND_SERVICE_TYPE_MICROPHONE` so Android 11–16 never silences `AudioRecord`
 *   when locked or backgrounded.
 * - Holds a time-bounded `PARTIAL_WAKE_LOCK` + low-latency `WifiLock` so CPU and the
 *   Gemini Live WebSocket stay connected seamlessly with the screen off.
 * - Exposes a lock-screen persistent ongoing-call notification with Return & End Call actions.
 */
class AriaCallForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_END_CALL -> {
                _endCallRequests.tryEmit(Unit)
                releaseLocks()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP_SERVICE -> {
                releaseLocks()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val companionName = intent?.getStringExtra(EXTRA_COMPANION_NAME).orEmpty().ifBlank { "Aria" }
                val started = startCallForeground(companionName)
                if (started) {
                    acquireLocks()
                } else {
                    stopSelf()
                }
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    private fun startCallForeground(companionName: String): Boolean {
        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPermission) return false

        ensureNotificationChannel()
        val notification = buildOngoingCallNotification(companionName)
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        }.getOrElse { false }
    }

    private fun buildOngoingCallNotification(companionName: String): Notification {
        val returnIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ACTIVE_CALL, true)
        }
        val returnPi = PendingIntent.getActivity(
            this,
            REQ_RETURN_CALL,
            returnIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endIntent = Intent(this, AriaCallForegroundService::class.java).apply {
            action = ACTION_END_CALL
        }
        val endPi = PendingIntent.getService(
            this,
            REQ_END_CALL,
            endIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle("On call with $companionName")
            .setContentText("Hands-free voice active · Tap to return to call")
            .setOngoing(true)
            .setUsesChronometer(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(returnPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "End Call", endPi)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Ongoing Voice Calls",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps live voice calls active even when your screen is locked."
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Solstice:LiveVoiceCallLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld != true) {
                wakeLock?.acquire(MAX_WAKE_LOCK_MS)
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "Solstice:LiveVoiceWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld != true) {
                wifiLock?.acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wifiLock = null
    }

    private fun stopForegroundCompat() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "aria_ongoing_voice_call_v1"
        private const val NOTIFICATION_ID = 1052
        private const val REQ_RETURN_CALL = 1053
        private const val REQ_END_CALL = 1054
        private const val MAX_WAKE_LOCK_MS = 2L * 60L * 60L * 1000L // 2h safety ceiling

        const val ACTION_START_CALL = "com.solstice.app.action.START_CALL_FGS"
        const val ACTION_END_CALL = "com.solstice.app.action.END_CALL_FGS"
        const val ACTION_STOP_SERVICE = "com.solstice.app.action.STOP_CALL_FGS"
        const val EXTRA_COMPANION_NAME = "extra_companion_name"
        const val EXTRA_OPEN_ACTIVE_CALL = "open_active_call"

        private val _endCallRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
        val endCallRequests: SharedFlow<Unit> = _endCallRequests.asSharedFlow()

        fun startActiveCall(context: Context, companionName: String) {
            val appCtx = context.applicationContext
            val hasMic = ContextCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) return
            val intent = Intent(appCtx, AriaCallForegroundService::class.java).apply {
                action = ACTION_START_CALL
                putExtra(EXTRA_COMPANION_NAME, companionName)
            }
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }
        }

        fun stopCallService(context: Context) {
            val appCtx = context.applicationContext
            runCatching {
                appCtx.stopService(Intent(appCtx, AriaCallForegroundService::class.java))
            }
        }
    }
}
