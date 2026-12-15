package com.solstice.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.solstice.app.MainActivity
import com.solstice.app.SolsticeApplication
import com.solstice.app.domain.LockScreenCallReadiness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Exact-time Doze-proof wake-up call receiver triggered by `AlarmManager.setAlarmClock(...)`.
 * Wakes the device even while locked in deep sleep, logs the wake-up message, fires a
 * full-screen lock-screen incoming call notification, and reinforces direct full-screen launch
 * when Android's full-screen call intent permission is enabled.
 */
class AriaWakeUpAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val useCall = intent?.getBooleanExtra(AriaWakeUpWorker.KEY_USE_CALL, true) ?: true
        val label = intent?.getStringExtra(AriaWakeUpWorker.KEY_TIME_LABEL).orEmpty().ifBlank { "now" }

        val pendingResult = goAsync()
        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = runCatching {
            @Suppress("DEPRECATION")
            val flags = if (useCall) {
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE
            } else {
                PowerManager.PARTIAL_WAKE_LOCK
            }
            pm?.newWakeLock(flags, "Solstice:WakeUpAlarmReceiver")?.apply {
                setReferenceCounted(false)
                acquire(20_000L)
            }
        }.getOrElse {
            runCatching {
                pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Solstice:WakeUpAlarmReceiverFallback")?.apply {
                    setReferenceCounted(false)
                    acquire(20_000L)
                }
            }.getOrNull()
        }

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val app = appCtx as? SolsticeApplication
                if (app != null) {
                    AriaWakeUpWorker.deliverWakeUpCall(
                        app = app,
                        context = appCtx,
                        useCall = useCall,
                        label = label
                    )
                }
                // Reinforce direct full-screen call screen over lock screen when permitted
                if (useCall && LockScreenCallReadiness.check(appCtx).canUseFullScreenIntent) {
                    runCatching {
                        val callActivityIntent = Intent(appCtx, MainActivity::class.java).apply {
                            putExtra("open_incoming_call", true)
                            addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                            )
                        }
                        appCtx.startActivity(callActivityIntent)
                    }
                }
            } finally {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                pendingResult.finish()
            }
        }
    }
}
