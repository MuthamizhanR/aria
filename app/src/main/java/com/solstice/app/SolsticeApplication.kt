package com.solstice.app

import android.app.Application
import com.solstice.app.data.ai.NvidiaNimClient
import com.solstice.app.data.db.SolsticeDatabase
import com.solstice.app.data.prefs.SolsticePreferences
import com.solstice.app.service.DriveAutoBackupWorker
import com.solstice.app.service.MedicationReminderWorker
import com.solstice.app.service.ProactiveAriaWorker

class SolsticeApplication : Application() {
    lateinit var database: SolsticeDatabase
        private set
    lateinit var preferences: SolsticePreferences
        private set
    lateinit var nimClient: NvidiaNimClient
        private set

    override fun onCreate() {
        super.onCreate()
        database = SolsticeDatabase.getInstance(this)
        preferences = SolsticePreferences(this)
        nimClient = NvidiaNimClient()
        runCatching { ProactiveAriaWorker.schedule(this) }
        runCatching { com.solstice.app.service.AriaLifeStoryWorker.schedule(this) }
        runCatching { MedicationReminderWorker.schedule(this) }
        runCatching {
            if (preferences.settings.value.driveAutoBackupEnabled) {
                DriveAutoBackupWorker.schedule(this)
            }
        }
    }
}
