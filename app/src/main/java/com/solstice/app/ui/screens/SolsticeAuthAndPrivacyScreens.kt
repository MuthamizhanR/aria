package com.solstice.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.solstice.app.ui.theme.LocalSolsticeColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Production Google Sign-In helper using Jetpack Credential Manager + Firebase Auth.
 * Strictly forbids anonymous sign-in and unwraps Context safely for CredentialManager.
 */
object GoogleAuthHelper {

    @Suppress("DiscouragedApi")
    private fun resolveWebClientId(context: Context): String? {
        val resId = context.resources.getIdentifier(
            "default_web_client_id",
            "string",
            context.packageName
        )
        if (resId == 0) return null
        return runCatching { context.getString(resId) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    @Suppress("DEPRECATION")
    private fun getAppSigningSha1(context: Context): String? = runCatching {
        val pm = context.packageManager
        val certBytes = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = info.signingInfo ?: return null
            val sig = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners.firstOrNull()
            } else {
                signingInfo.signingCertificateHistory.firstOrNull()
            }
            sig?.toByteArray()
        } else {
            val info = pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SIGNATURES)
            info.signatures?.firstOrNull()?.toByteArray()
        } ?: return null
        val digest = java.security.MessageDigest.getInstance("SHA-1").digest(certBytes)
        digest.joinToString(":") { "%02X".format(it) }
    }.getOrNull()

    suspend fun signInInteractive(context: Context): Result<FirebaseUser> {
        val auth = com.solstice.app.data.cloud.FirebaseSafeRuntime.authOrNull(context)
            ?: return Result.failure(
                IllegalStateException("Cloud sign-in is not configured in this build (missing google-services.json).")
            )
        val activity = context.findActivity()
            ?: return Result.failure(IllegalStateException("Unable to find active window for Google Sign-In."))
        val webClientId = resolveWebClientId(context)
            ?: return Result.failure(
                IllegalStateException("Google Sign-In is not configured in this build (missing google-services.json web client ID).")
            )
        val credentialManager = CredentialManager.create(activity)
        val primaryOption = GetSignInWithGoogleOption.Builder(webClientId).build()
        val primaryRequest = GetCredentialRequest.Builder()
            .addCredentialOption(primaryOption)
            .build()
        return try {
            val response = try {
                credentialManager.getCredential(activity, primaryRequest)
            } catch (e: CancellationException) {
                throw e
            } catch (e: GetCredentialCancellationException) {
                throw e
            } catch (_: Exception) {
                // Fallback to GetGoogleIdOption (works on some Android OEMs where SignInWithGoogle button flow fails)
                val fallbackOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setAutoSelectEnabled(false)
                    .setServerClientId(webClientId)
                    .build()
                val fallbackRequest = GetCredentialRequest.Builder()
                    .addCredentialOption(fallbackOption)
                    .build()
                credentialManager.getCredential(activity, fallbackRequest)
            }
            val cred = response.credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
                val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
                val authResult = auth.signInWithCredential(firebaseCred).await()
                val user = authResult.user ?: error("Sign-in succeeded without a Firebase user.")
                Result.success(user)
            } else {
                Result.failure(IllegalStateException("Unsupported credential type returned."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("Sign-in cancelled."))
        } catch (e: NoCredentialException) {
            val sha1 = getAppSigningSha1(context)
            val detail = e.message?.take(140).orEmpty()
            val shaHint = if (sha1 != null) "\nAPK SHA-1: $sha1" else ""
            Result.failure(
                IllegalStateException(
                    "Google Sign-In could not verify credentials ($detail). Ensure a Google account is signed in on this device and the APK signing key matches Firebase.$shaHint"
                )
            )
        } catch (e: Exception) {
            val sha1 = getAppSigningSha1(context)
            val shaHint = if (sha1 != null) " (APK SHA-1: $sha1)" else ""
            Result.failure(IllegalStateException("${e.message ?: "Google Sign-In failed."}$shaHint", e))
        }
    }

    suspend fun trySilentSignIn(context: Context): FirebaseUser? {
        val auth = com.solstice.app.data.cloud.FirebaseSafeRuntime.authOrNull(context) ?: return null
        auth.currentUser?.let { return it }
        val activity = context.findActivity() ?: return null
        val webClientId = resolveWebClientId(context) ?: return null
        val credentialManager = CredentialManager.create(activity)
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setAutoSelectEnabled(true)
            .setServerClientId(webClientId)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        return try {
            val response = credentialManager.getCredential(activity, request)
            val cred = response.credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
                val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
                auth.signInWithCredential(firebaseCred).await().user
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            runCatching { com.solstice.app.data.cloud.FirebaseSafeRuntime.authOrNull(context)?.signOut() }
            runCatching {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            }
        }
    }
}

@Composable
fun SolsticeAuthScreen(
    onSignedIn: (FirebaseUser) -> Unit,
    onContinueLocalRecovery: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val ext = LocalSolsticeColors.current
    val scope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surfaceContainerLowest,
                        ext.companionRose.copy(alpha = 0.16f),
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp),
            shape = RoundedCornerShape(30.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.30f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = ext.companionRose.copy(alpha = 0.16f),
                    border = BorderStroke(1.5.dp, ext.companionRose.copy(alpha = 0.45f)),
                    modifier = Modifier.size(76.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Solstice companion icon",
                            tint = ext.companionRose,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }

                Text(
                    text = "Welcome to Solstice",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Sign in with Google to create your private, uniquely adapted companion journey backed by secure cloud sync.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AuthFeatureRow(Icons.Rounded.Shield, "Isolated private companions with zero cross-user bleed")
                        AuthFeatureRow(Icons.Rounded.AutoAwesome, "Unique per-user model adaptation that evolves with you")
                        AuthFeatureRow(Icons.Rounded.Lock, "Transparent privacy controls & one-tap data deletion")
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Button(
                    onClick = {
                        if (isLoading) return@Button
                        isLoading = true
                        errorMessage = null
                        scope.launch {
                            val res = GoogleAuthHelper.signInInteractive(context)
                            isLoading = false
                            res.onSuccess { user ->
                                onSignedIn(user)
                            }.onFailure { err ->
                                errorMessage = err.message ?: "Google Sign-In failed. Please try again."
                            }
                        }
                    },
                    enabled = !isLoading,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ext.companionRose,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("google_sign_in_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Text("Continue with Google", fontWeight = FontWeight.Bold)
                    }
                }

                if (!errorMessage.isNullOrBlank() && onContinueLocalRecovery != null) {
                    OutlinedButton(
                        onClick = onContinueLocalRecovery,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("continue_local_recovery_button")
                    ) {
                        Text("Continue Locally & Restore Memories")
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthFeatureRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = LocalSolsticeColors.current.companionRose,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun PrivacyConsentDialog(
    initialAnalyticsConsent: Boolean,
    initialChatAdaptationConsent: Boolean,
    onSave: (analyticsConsent: Boolean, chatAdaptationConsent: Boolean) -> Unit
) {
    val ext = LocalSolsticeColors.current
    var analyticsEnabled by remember(initialAnalyticsConsent) { mutableStateOf(initialAnalyticsConsent) }
    var chatAdaptationEnabled by remember(initialChatAdaptationConsent) { mutableStateOf(initialChatAdaptationConsent) }

    AlertDialog(
        onDismissRequest = { /* Explicit choice required once */ },
        icon = {
            Icon(
                imageVector = Icons.Rounded.PrivacyTip,
                contentDescription = "Privacy & data preferences",
                tint = ext.companionRose
            )
        },
        title = {
            Text(
                text = "Your Privacy & Model Adaptation",
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Solstice protects your privacy with explicit, revocable controls. Your companion adapts uniquely to you, and you can export or erase cloud telemetry anytime in Settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "Usage & Reliability Analytics",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Anonymized latency, voice mode, and feature metrics to make calls and chat faster.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = analyticsEnabled,
                            onCheckedChange = { analyticsEnabled = it },
                            modifier = Modifier.testTag("consent_analytics_switch")
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "Personalized Chat Adaptation",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Saves redacted conversation signals in your private cloud space to personalize tone and progression. Emails, links, and phone numbers are scrubbed automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = chatAdaptationEnabled,
                            onCheckedChange = { chatAdaptationEnabled = it },
                            modifier = Modifier.testTag("consent_chat_adaptation_switch")
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(analyticsEnabled, chatAdaptationEnabled) },
                shape = CircleShape,
                modifier = Modifier.testTag("consent_save_button")
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text("Save Choices")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = { onSave(true, true) },
                shape = CircleShape,
                modifier = Modifier.testTag("consent_accept_all_button")
            ) {
                Text("Enable Both")
            }
        }
    )
}
