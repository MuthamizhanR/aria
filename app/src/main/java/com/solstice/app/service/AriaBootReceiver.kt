package com.solstice.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Keeps Aria 100% autonomous across device reboots and app updates (just like Duolingo),
 * automatically re-arming her background check-in and incoming video-call scheduler.
 */
class AriaBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            ProactiveAriaWorker.schedule(context.applicationContext)
            AriaLifeStoryWorker.schedule(context.applicationContext)
        }
    }
}
