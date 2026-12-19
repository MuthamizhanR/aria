package com.solstice.app.data.cloud

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class OperationType {
    CREATE,
    UPDATE,
    DELETE,
    LIST,
    GET,
    WRITE
}

@Serializable
data class FirestoreAuthInfo(
    val userId: String?,
    val email: String?,
    val emailVerified: Boolean?,
    val isAnonymous: Boolean?,
    val providerIds: List<String>
)

@Serializable
data class FirestoreErrorInfo(
    val error: String,
    val operationType: String,
    val path: String?,
    val authInfo: FirestoreAuthInfo
)

object FirestoreErrorHandler {
    private const val TAG = "SolsticeFirestore"
    private val json = Json { encodeDefaults = true }

    fun logAndBuildMessage(
        e: Throwable,
        operationType: OperationType,
        path: String?
    ): String {
        val user = runCatching { Firebase.auth.currentUser }.getOrNull()
        val info = FirestoreErrorInfo(
            error = e.message ?: e::class.java.simpleName,
            operationType = operationType.name.lowercase(),
            path = path,
            authInfo = FirestoreAuthInfo(
                userId = user?.uid,
                email = user?.email,
                emailVerified = user?.isEmailVerified,
                isAnonymous = user?.isAnonymous,
                providerIds = user?.providerData?.map { it.providerId }.orEmpty()
            )
        )
        val payload = runCatching { json.encodeToString(info) }.getOrElse { info.error }
        Log.e(TAG, "Firestore Error: $payload", e)
        return info.error
    }
}
