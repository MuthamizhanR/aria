package com.solstice.app.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.solstice.app.SolsticeApplication
import com.solstice.app.domain.EncryptedDriveVault
import java.util.concurrent.TimeUnit

/**
 * Daily automatic encrypted Google Drive backup worker.
 * Encrypts the complete unified Room database snapshot with AES-256-GCM and syncs
 * to Google Drive appDataFolder whenever connected and enabled.
 */
class DriveAutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SolsticeApplication ?: return Result.success()
        val settings = app.preferences.settings.value
        if (!settings.driveAutoBackupEnabled) return Result.success()
        if (settings.driveOAuthToken.isBlank() || settings.driveVaultPassphrase.length < 6) {
            return Result.success()
        }

        val uploadResult = EncryptedDriveVault.uploadToGoogleDriveApi(
            dao = app.database.dao(),
            passphrase = settings.driveVaultPassphrase,
            oauthToken = settings.driveOAuthToken
        )
        return if (uploadResult.isSuccess) {
            app.preferences.update { it.copy(lastDriveSyncMs = System.currentTimeMillis()) }
            Result.success()
        } else {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "solstice_daily_drive_backup"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<DriveAutoBackupWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
