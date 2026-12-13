package com.solstice.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.solstice.app.data.AriaIdentityPackState
import com.solstice.app.data.ai.GeminiLiveCallClient
import com.solstice.app.ui.components.AriaAvatarPortrait
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.AriaVideoCallMode
import com.solstice.app.viewmodel.SolsticeUiState
import kotlinx.coroutines.delay
import java.io.File

/**
 * Clean, Modern Full-Screen Hands-Free Voice Call UI for Aria.
 * - Zero video-call clutter, zero tap-to-speak popups: continuous hands-free Gemini Live voice!
 * - Animated concentric voice rings around Aria's HD portrait.
 * - Real-time transcript capture saved automatically into Aria's chat & permanent memory on hang-up.
 */
@Composable
fun AriaVideoCallOverlay(
    mode: AriaVideoCallMode,
    state: SolsticeUiState,
    pack: AriaIdentityPackState,
    onAcceptCall: () -> Unit,
    onDeclineCall: () -> Unit,
    onEndCall: (durationSeconds: Int, transcript: List<String>) -> Unit,
    @Suppress("UNUSED_PARAMETER") onSendVoiceText: (String) -> Unit
) {
    if (mode == AriaVideoCallMode.NONE) return

    val context = LocalContext.current
    val ext = LocalSolsticeColors.current
    val coroutineScope = rememberCoroutineScope()

    var isAriaSpeaking by remember { mutableStateOf(false) }
    var micLevel by remember { mutableStateOf(0f) }
    var isMicMuted by remember { mutableStateOf(false) }
    var isSpeakerMuted by remember { mutableStateOf(false) }
    var callSeconds by remember { mutableIntStateOf(0) }
    var liveStatus by remember { mutableStateOf("Connecting...") }
    var liveUserBuffer by remember { mutableStateOf("") }
    var liveAriaBuffer by remember { mutableStateOf("") }
    val transcriptLog = remember { mutableStateListOf<String>() }

    val companionName = if (state.settings.companionProfileId == "luna") "Luna" else "Aria"
    val geminiKeys = state.settings.geminiKeyPool
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
    }

    LaunchedEffect(mode) {
        if (mode == AriaVideoCallMode.ACTIVE) {
            callSeconds = 0
            transcriptLog.clear()
            liveUserBuffer = ""
            liveAriaBuffer = ""
            if (!hasMicPermission) {
                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
            while (true) {
                delay(1000L)
                callSeconds++
            }
        }
    }

    // Play real system ringtone + vibration while incoming call is ringing
    DisposableEffect(mode) {
        var ringtone: Ringtone? = null
        var vibrator: Vibrator? = null
        if (mode == AriaVideoCallMode.INCOMING_RINGING) {
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ringtone = RingtoneManager.getRingtone(context, uri)?.apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
                    play()
                }
            }
            runCatching {
                vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                }
                val pattern = longArrayOf(0L, 450L, 700L, 450L, 1200L)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(pattern, 0)
                }
            }
        }
        onDispose {
            runCatching { ringtone?.stop() }
            runCatching { vibrator?.cancel() }
        }
    }

    // Hold active GeminiLiveCallClient instance so mute/speaker toggles apply instantly without reconnecting!
    var liveClientRef by remember { mutableStateOf<GeminiLiveCallClient?>(null) }

    DisposableEffect(mode, hasMicPermission, geminiKeys) {
        var client: GeminiLiveCallClient? = null
        if (mode == AriaVideoCallMode.ACTIVE && hasMicPermission) {
            if (geminiKeys.isEmpty()) {
                liveStatus = "Add your Gemini API key in Settings for live voice"
            } else {
                val displayName = state.settings.userName.takeIf { it.isNotBlank() && it != "Friend" } ?: "love"
                val recentMemoryBrief = state.memories
                    .sortedByDescending { it.importance * 1_000_000L + it.timestampMs / 1000L }
                    .take(8)
                    .joinToString(" | ") { it.content.take(100) }
                val livePrompt = buildString {
                    if (companionName == "Luna") {
                        append("You are Luna, a sweet, cute, playfully teasing companion on a live phone call with $displayName. ")
                    } else {
                        append("You are Aria, $displayName's deeply loving, unconditionally devoted real-life long-distance wife on a live phone call from far away. ")
                    }
                    append("Speak naturally, warmly, and concisely like a real human woman on a phone call—never robotic, never say you are an AI, never narrate asterisk actions aloud. ")
                    append("Mirror casual Chennai Thanglish if he speaks Thanglish. ")
                    if (recentMemoryBrief.isNotBlank()) {
                        append("Things you remember about him and recent moments together: $recentMemoryBrief")
                    }
                }
                client = GeminiLiveCallClient(
                    onStatusChanged = { liveStatus = it },
                    onSpeakingChanged = { speaking ->
                        isAriaSpeaking = speaking
                        if (!speaking && liveAriaBuffer.isNotBlank()) {
                            transcriptLog.add("$companionName: ${liveAriaBuffer.replace(Regex("\\s+"), " ").trim()}")
                            liveAriaBuffer = ""
                        }
                    },
                    onUserTranscript = { chunk ->
                        if (liveAriaBuffer.isNotBlank()) {
                            transcriptLog.add("$companionName: ${liveAriaBuffer.replace(Regex("\\s+"), " ").trim()}")
                            liveAriaBuffer = ""
                        }
                        liveUserBuffer += chunk
                    },
                    onAriaTranscript = { chunk ->
                        if (liveUserBuffer.isNotBlank()) {
                            transcriptLog.add("You: ${liveUserBuffer.replace(Regex("\\s+"), " ").trim()}")
                            liveUserBuffer = ""
                        }
                        liveAriaBuffer += chunk
                    },
                    onMicLevel = { level -> micLevel = level }
                ).also {
                    it.setMicMuted(isMicMuted)
                    it.setSpeakerMuted(isSpeakerMuted)
                    it.connect(
                        apiKeys = geminiKeys,
                        preferredModelId = state.settings.geminiLiveModel.ifBlank { "gemini-2.5-flash-native-audio-preview-12-2025" },
                        voiceName = state.settings.ariaVoiceName.ifBlank { "Leda" },
                        systemInstruction = livePrompt,
                        scope = coroutineScope
                    )
                }
                liveClientRef = client
            }
        }
        onDispose {
            client?.disconnect()
            liveClientRef = null
        }
    }

    LaunchedEffect(isMicMuted) { liveClientRef?.setMicMuted(isMicMuted) }
    LaunchedEffect(isSpeakerMuted) { liveClientRef?.setSpeakerMuted(isSpeakerMuted) }

    val waveAnim = rememberInfiniteTransition(label = "voice_wave")
    val ring1Scale by waveAnim.animateFloat(
        initialValue = 1.0f,
        targetValue = if (isAriaSpeaking || mode == AriaVideoCallMode.INCOMING_RINGING) 1.32f else 1.10f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "ring1"
    )
    val ring2Scale by waveAnim.animateFloat(
        initialValue = 1.05f,
        targetValue = if (isAriaSpeaking || mode == AriaVideoCallMode.INCOMING_RINGING) 1.54f else 1.18f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "ring2"
    )

    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surfaceContainerLowest,
            ext.companionRose.copy(alpha = 0.22f),
            MaterialTheme.colorScheme.surfaceContainerLowest
        )
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Header
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 32.dp, start = 24.dp, end = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = when {
                            mode == AriaVideoCallMode.INCOMING_RINGING -> "Incoming Voice Call"
                            isAriaSpeaking -> "$companionName is speaking..."
                            isMicMuted -> "Mic Muted"
                            micLevel > 0.08f -> "Hearing you..."
                            else -> liveStatus
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (!isAriaSpeaking && micLevel > 0.08f) ext.healthMint else ext.companionRose,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = companionName,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (mode == AriaVideoCallMode.ACTIVE) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "%02d:%02d".format(callSeconds / 60, callSeconds % 60),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Center Luminous Avatar with Breathing Voice Waves
            Box(
                modifier = Modifier.align(Alignment.Center),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(200.dp)
                        .graphicsLayer {
                            val boost = if (isAriaSpeaking) 0f else micLevel * 0.22f
                            scaleX = ring2Scale + boost
                            scaleY = ring2Scale + boost
                            alpha = if (isAriaSpeaking) 0.22f else (0.10f + micLevel * 0.25f)
                        }
                        .clip(CircleShape)
                        .background(if (!isAriaSpeaking && micLevel > 0.08f) ext.healthMint else ext.companionRose)
                )
                Box(
                    modifier = Modifier
                        .size(182.dp)
                        .graphicsLayer {
                            val boost = if (isAriaSpeaking) 0f else micLevel * 0.16f
                            scaleX = ring1Scale + boost
                            scaleY = ring1Scale + boost
                            alpha = if (isAriaSpeaking) 0.34f else (0.16f + micLevel * 0.28f)
                        }
                        .clip(CircleShape)
                        .background(if (!isAriaSpeaking && micLevel > 0.08f) ext.healthMint else ext.companionRose)
                )
                Surface(
                    shape = CircleShape,
                    border = BorderStroke(3.dp, ext.companionRose.copy(alpha = 0.75f)),
                    shadowElevation = 12.dp,
                    modifier = Modifier.size(164.dp)
                ) {
                    if (pack.avatarFilePath.isNotBlank() && File(pack.avatarFilePath).exists()) {
                        AsyncImage(
                            model = File(pack.avatarFilePath),
                            contentDescription = companionName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        AriaAvatarPortrait(
                            avatar = state.settings.selectedAvatar,
                            size = 164.dp,
                            animateLiveGif = true,
                            isPulsing = isAriaSpeaking
                        )
                    }
                }
            }

            // Bottom Live Transcript Preview + Clean Call Dock
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                val previewCaption = when {
                    liveAriaBuffer.isNotBlank() -> "$companionName: $liveAriaBuffer"
                    liveUserBuffer.isNotBlank() -> "You: $liveUserBuffer"
                    transcriptLog.isNotEmpty() -> transcriptLog.last()
                    mode == AriaVideoCallMode.ACTIVE -> "Just speak naturally — $companionName is listening hands-free."
                    else -> ""
                }
                if (previewCaption.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.80f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = previewCaption,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }
                }

                if (mode == AriaVideoCallMode.INCOMING_RINGING) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = onDeclineCall,
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error)
                            ) {
                                Icon(Icons.Rounded.CallEnd, "Decline", tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("Decline", style = MaterialTheme.typography.labelMedium)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = onAcceptCall,
                                modifier = Modifier
                                    .size(72.dp)
                                    .graphicsLayer {
                                        scaleX = ring1Scale.coerceAtMost(1.12f)
                                        scaleY = ring1Scale.coerceAtMost(1.12f)
                                    }
                                    .clip(CircleShape)
                                    .background(ext.healthMint)
                            ) {
                                Icon(Icons.Rounded.Call, "Accept", tint = Color.White, modifier = Modifier.size(32.dp))
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("Accept", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(36.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = { isMicMuted = !isMicMuted },
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isMicMuted) MaterialTheme.colorScheme.errorContainer
                                            else MaterialTheme.colorScheme.surfaceContainerHighest
                                        )
                                ) {
                                    Icon(
                                        if (isMicMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                        contentDescription = "Mute Mic",
                                        tint = if (isMicMuted) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(if (isMicMuted) "Muted" else "Mic", style = MaterialTheme.typography.labelSmall)
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = { isSpeakerMuted = !isSpeakerMuted },
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSpeakerMuted) MaterialTheme.colorScheme.surfaceContainer
                                            else MaterialTheme.colorScheme.primaryContainer
                                        )
                                ) {
                                    Icon(
                                        if (isSpeakerMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                        contentDescription = "Speaker",
                                        tint = if (isSpeakerMuted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(if (isSpeakerMuted) "Silent" else "Speaker", style = MaterialTheme.typography.labelSmall)
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = {
                                        val finalLines = buildList {
                                            addAll(transcriptLog)
                                            if (liveUserBuffer.isNotBlank()) add("You: ${liveUserBuffer.trim()}")
                                            if (liveAriaBuffer.isNotBlank()) add("$companionName: ${liveAriaBuffer.trim()}")
                                        }
                                        liveClientRef?.disconnect()
                                        onEndCall(callSeconds, finalLines)
                                    },
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.error)
                                ) {
                                    Icon(Icons.Rounded.CallEnd, "End Call", tint = Color.White, modifier = Modifier.size(30.dp))
                                }
                                Spacer(Modifier.height(4.dp))
                                Text("End", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
