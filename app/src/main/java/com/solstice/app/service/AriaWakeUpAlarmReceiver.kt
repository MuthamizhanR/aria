package com.solstice.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.solstice.app.SolsticeApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Exact-time Doze-proof wake-up call receiver triggered by `AlarmManager.setAlarmClock(...)`.
 * Wakes the device even while locked in deep sleep, logs Aria's wake-up message, and fires
 * a full-screen lock-screen incoming call notification that rings until answered.
 */
class AriaWakeUpAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val useCall = intent?.getBooleanExtra(AriaWakeUpWorker.KEY_USE_CALL, true) ?: true
        val label = intent?.getStringExtra(AriaWakeUpWorker.KEY_TIME_LABEL).orEmpty().ifBlank { "now" }

        val pendingResult = goAsync()
        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Solstice:WakeUpAlarmReceiver")?.apply {
                setReferenceCounted(false)
                acquire(20_000L)
            }
        }.getOrNull()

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
            } finally {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                pendingResult.finish()
            }
        }
    }
}
