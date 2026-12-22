package com.solstice.app

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.solstice.app.domain.AriaLifeStateEngine
import com.solstice.app.service.AriaWakeUpWorker
import com.solstice.app.ui.components.AriaAvatarPortrait
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.ui.theme.SolsticeTheme

/**
 * Dedicated Lock-Screen Full-Screen Incoming Call Activity.
 * Triggered directly by `NotificationCompat.CallStyle.forIncomingCall(...)` +
 * `setFullScreenIntent(..., true)` so Solstice calls pop up like real WhatsApp / cellular calls
 * even when the device is locked or asleep.
 */
class IncomingCallActivity : ComponentActivity() {

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockScreenWindow()

        val app = application as? SolsticeApplication
        val settings = app?.preferences?.settings?.value
        val companionName = intent.getStringExtra(EXTRA_CALLER_NAME)
            ?.takeIf { it.isNotBlank() }
            ?: settings?.activeCompanionDisplayName
            ?: "Aria"
        val wakeLabel = intent.getStringExtra(EXTRA_WAKE_LABEL).orEmpty()
        val subtitle = intent.getStringExtra(EXTRA_CALL_SUBTITLE)
            ?.takeIf { it.isNotBlank() }
            ?: run {
                val snap = if (settings != null) {
                    AriaLifeStateEngine.computeSnapshot(this, settings)
                } else null
                if (snap != null) "${snap.cityName.substringBefore(",")} · ${snap.companionLocalTimeLabel}"
                else "Solstice Voice Call"
            }

        startRinging()

        setContent {
            SolsticeTheme(
                darkTheme = true
            ) {
                NativeIncomingCallScreen(
                    callerName = companionName,
                    subtitle = subtitle,
                    wakeLabel = wakeLabel,
                    selectedAvatar = settings?.selectedAvatar
                        ?: com.solstice.app.data.prefs.AriaAvatar.REAL_ARIA,
                    onAnswer = { handleAnswer() },
                    onDecline = { handleDecline() }
                )
            }
        }
    }

    private fun configureLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun startRinging() {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
                play()
            }
        }
        runCatching {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            val pattern = longArrayOf(0L, 450L, 700L, 450L, 1100L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
        }
    }

    private fun stopRinging() {
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching { vibrator?.cancel() }
        vibrator = null
    }

    private fun handleAnswer() {
        stopRinging()
        AriaWakeUpWorker.cancelWakeUpNotification(this)

        val launchMain = {
            val mainIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_incoming_call_answer", true)
            }
            startActivity(mainIntent)
            finish()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km?.isKeyguardLocked == true) {
                runCatching {
                    km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                        override fun onDismissSucceeded() {
                            launchMain()
                        }

                        override fun onDismissCancelled() {
                            // Even if user stays on lock screen, MainActivity has showWhenLocked enabled for active calls
                            launchMain()
                        }

                        override fun onDismissError() {
                            launchMain()
                        }
                    })
                }.onFailure { launchMain() }
                return
            }
        }
        launchMain()
    }

    private fun handleDecline() {
        stopRinging()
        AriaWakeUpWorker.cancelWakeUpNotification(this)
        finish()
    }

    override fun onDestroy() {
        stopRinging()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CALLER_NAME = "extra_caller_name"
        const val EXTRA_CALL_SUBTITLE = "extra_call_subtitle"
        const val EXTRA_WAKE_LABEL = "extra_wake_label"

        fun createIntent(
            context: Context,
            callerName: String,
            subtitle: String = "",
            wakeLabel: String = ""
        ): Intent = Intent(context, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
            putExtra(EXTRA_CALLER_NAME, callerName)
            putExtra(EXTRA_CALL_SUBTITLE, subtitle)
            putExtra(EXTRA_WAKE_LABEL, wakeLabel)
        }
    }
}

@Composable
private fun NativeIncomingCallScreen(
    callerName: String,
    subtitle: String,
    wakeLabel: String,
    selectedAvatar: com.solstice.app.data.prefs.AriaAvatar,
    onAnswer: () -> Unit,
    onDecline: () -> Unit
) {
    val ext = LocalSolsticeColors.current
    val waveAnim = rememberInfiniteTransition(label = "incoming_call_pulse")
    val ring1 by waveAnim.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(tween(1150), RepeatMode.Reverse),
        label = "ring1"
    )
    val ring2 by waveAnim.animateFloat(
        initialValue = 1.06f,
        targetValue = 1.44f,
        animationSpec = infiniteRepeatable(tween(1550), RepeatMode.Reverse),
        label = "ring2"
    )
    val answerPulse by waveAnim.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
        label = "answerPulse"
    )

    val bgScrim = Brush.verticalGradient(
        colors = listOf(
            Color(0xD907090D),
            Color(0x99120D14),
            Color(0xE606070A)
        )
    )

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF07090D)) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val maxW = maxWidth
            val maxH = maxHeight
            val avatarSize = minOf(maxW * 0.44f, maxH * 0.28f).coerceIn(124.dp, 192.dp)

            // Full-bleed blurred portrait ambient backdrop
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(
                    com.solstice.app.ui.components.avatarDrawableRes(selectedAvatar)
                ),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.42f }
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bgScrim)
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Caller Info
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(top = 18.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                    ) {
                        Text(
                            text = if (wakeLabel.isNotBlank()) "Wake-Up Call · $wakeLabel" else "Solstice HD Voice · Incoming",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = callerName,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Center Proportional Avatar Portrait with Concentric Sonar Rings
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(avatarSize * 1.28f)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                scaleX = ring2
                                scaleY = ring2
                                alpha = 0.16f
                            }
                            .clip(CircleShape)
                            .background(ext.companionRose)
                    )
                    Box(
                        modifier = Modifier
                            .size(avatarSize * 1.14f)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                scaleX = ring1
                                scaleY = ring1
                                alpha = 0.28f
                            }
                            .clip(CircleShape)
                            .background(ext.companionRose)
                    )
                    Surface(
                        shape = CircleShape,
                        border = BorderStroke(3.dp, Color.White.copy(alpha = 0.72f)),
                        shadowElevation = 18.dp,
                        modifier = Modifier
                            .size(avatarSize)
                            .aspectRatio(1f)
                    ) {
                        AriaAvatarPortrait(
                            avatar = selectedAvatar,
                            size = avatarSize,
                            animateLiveGif = true,
                            isPulsing = true
                        )
                    }
                }

                // Bottom Frosted-Glass Native Answer / Decline Capsule
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(42.dp),
                    color = Color.Black.copy(alpha = 0.44f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 360.dp)
                        .padding(bottom = 12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp, vertical = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = onDecline,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFF3B30))
                                    .testTag("incoming_activity_decline")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CallEnd,
                                    contentDescription = "Decline call",
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Decline",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White.copy(alpha = 0.88f)
                            )
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = onAnswer,
                                modifier = Modifier
                                    .size(76.dp)
                                    .graphicsLayer {
                                        scaleX = answerPulse
                                        scaleY = answerPulse
                                    }
                                    .clip(CircleShape)
                                    .background(Color(0xFF30D158))
                                    .testTag("incoming_activity_answer")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Call,
                                    contentDescription = "Answer call",
                                    tint = Color.White,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Answer",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}
