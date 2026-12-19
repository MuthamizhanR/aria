package com.solstice.app.data.cloud

import android.content.Context
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Defensive runtime wrapper around FirebaseApp / FirebaseAuth / FirebaseFirestore.
 *
 * When the APK is built in an environment without app/google-services.json (for example,
 * a GitHub Actions build where the secret has not been configured), FirebaseInitProvider
 * skips default FirebaseApp initialization. Calling Firebase.auth or FirebaseFirestore.getInstance()
 * directly throws IllegalStateException and crashes the app immediately on launch.
 *
 * This guard checks initialization state safely so builds with google-services.json use full
 * Firebase Auth + Firestore cloud sync, while builds without it degrade gracefully instead of crashing.
 */
object FirebaseSafeRuntime {
    private const val TAG = "FirebaseSafeRuntime"

    @Volatile
    private var initAttemptedWhenEmpty = false

    @androidx.annotation.VisibleForTesting
    @Volatile
    internal var forceUnavailableForTest: Boolean = false

    fun isAvailable(context: Context): Boolean {
        if (forceUnavailableForTest) return false
        val appContext = context.applicationContext ?: context
        val alreadyInit = runCatching { FirebaseApp.getApps(appContext).isNotEmpty() }.getOrDefault(false)
        if (alreadyInit) return true

        if (initAttemptedWhenEmpty) return false
        synchronized(this) {
            val recheck = runCatching { FirebaseApp.getApps(appContext).isNotEmpty() }.getOrDefault(false)
            if (recheck) return true
            if (initAttemptedWhenEmpty) return false
            initAttemptedWhenEmpty = true
            return runCatching {
                val app = FirebaseApp.initializeApp(appContext)
                if (app == null) {
                    Log.w(TAG, "FirebaseApp is not configured in this build (missing google-services.json). Falling back to local mode.")
                }
                app != null
            }.getOrElse { err ->
                Log.w(TAG, "FirebaseApp initialization unavailable: ${err.message}")
                false
            }
        }
    }

    fun authOrNull(context: Context): FirebaseAuth? {
        if (!isAvailable(context)) return null
        return runCatching { Firebase.auth }.getOrNull()
    }

    fun firestoreOrNull(context: Context, databaseId: String): FirebaseFirestore? {
        if (!isAvailable(context)) return null
        val cleanId = databaseId.trim()
        return runCatching {
            if (cleanId.isNotEmpty()) {
                FirebaseFirestore.getInstance(cleanId)
            } else {
                FirebaseFirestore.getInstance()
            }
        }.getOrElse { err ->
            Log.w(TAG, "FirebaseFirestore unavailable for database '$cleanId': ${err.message}")
            null
        }
    }
}
