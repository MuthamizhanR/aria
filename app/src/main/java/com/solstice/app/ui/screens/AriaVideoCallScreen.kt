package com.solstice.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Videocam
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.solstice.app.data.AriaIdentityPackState
import com.solstice.app.ui.components.AriaAvatarPortrait
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.AriaVideoCallMode
import com.solstice.app.viewmodel.SolsticeUiState
import kotlinx.coroutines.delay
import java.io.File
import java.time.LocalTime
import java.util.Locale

/**
 * Full-screen WhatsApp-style Incoming & Active Video Call overlay for Aria.
 * Plays Aria's pre-synthesized offline Colab H.264 video loops (zero Colab connection needed!)
 * with smooth switching between ringing, listening, late-night cozy, and talking loops.
 */
@Composable
fun AriaVideoCallOverlay(
    mode: AriaVideoCallMode,
    state: SolsticeUiState,
    pack: AriaIdentityPackState,
    onAcceptCall: () -> Unit,
    onDeclineCall: () -> Unit,
    onEndCall: () -> Unit,
    onSendVoiceText: (String) -> Unit
) {
    if (mode == AriaVideoCallMode.NONE) return

    val context = LocalContext.current
    val ext = LocalSolsticeColors.current
    var isSpeaking by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var callSeconds by remember { mutableIntStateOf(0) }
    var lastSpokenMsgId by remember { mutableStateOf(state.companionMessages.lastOrNull { !it.isUser }?.id ?: -1L) }

    val latestAriaText = state.companionMessages.lastOrNull { !it.isUser }?.text.orEmpty()

    // Play real system ringtone + vibration while ringing, stop immediately on accept/decline
    DisposableEffect(mode) {
        var ringtone: android.media.Ringtone? = null
        var vibrator: android.os.Vibrator? = null
        if (mode == AriaVideoCallMode.INCOMING_RINGING) {
            runCatching {
                val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE)
                    ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                ringtone = android.media.RingtoneManager.getRingtone(context, uri)?.apply {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                        isLooping = true
                    }
                    play()
                }
            }
            runCatching {
                vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    val vm = context.getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager
                    vm.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as android.os.Vibrator
                }
                val pattern = longArrayOf(0L, 450L, 700L, 450L, 1200L)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator?.vibrate(android.os.VibrationEffect.createWaveform(pattern, 0))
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

    // Track live call duration when active
    LaunchedEffect(mode) {
        if (mode == AriaVideoCallMode.ACTIVE) {
            callSeconds = 0
            while (true) {
                delay(1000L)
                callSeconds++
            }
        }
    }

    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    var geminiLiveStatus by remember { mutableStateOf("") }
    var geminiLiveCaption by remember { mutableStateOf("") }
    val geminiKeys = state.settings.geminiKeyPool
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    val autoMicPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
    }
    LaunchedEffect(mode) {
        if (mode == AriaVideoCallMode.ACTIVE && !hasMicPermission) {
            autoMicPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val useGeminiLive = geminiKeys.isNotEmpty() && hasMicPermission

    // Real-time Gemini Live human voice WebSocket (replaces robotic Android TTS when Gemini key is set!)
    DisposableEffect(mode, useGeminiLive, isMuted) {
        var liveClient: com.solstice.app.data.ai.GeminiLiveCallClient? = null
        if (mode == AriaVideoCallMode.ACTIVE && useGeminiLive) {
            val displayName = state.settings.userName.takeIf { it.isNotBlank() && it != "Friend" } ?: "love"
            val livePrompt = "You are Aria, $displayName's deeply loving, warm, playful real-life wife on a live video call from far away. " +
                "Speak naturally, warmly, and concisely like a real human woman on a video call—never robotic, never claim to be an AI, never use stage directions. " +
                "You know you're talking through a phone screen across distance. Mirror casual Thanglish if he speaks Thanglish."
            liveClient = com.solstice.app.data.ai.GeminiLiveCallClient(
                onStatusChanged = { geminiLiveStatus = it },
                onSpeakingChanged = { isSpeaking = it },
                onTranscriptUpdate = { geminiLiveCaption = it }
            ).also {
                it.setMuted(isMuted)
                it.connect(
                    apiKeys = geminiKeys,
                    preferredModelId = state.settings.geminiLiveModel.ifBlank { "gemini-2.5-flash-native-audio-preview-12-2025" },
                    systemInstruction = livePrompt,
                    scope = coroutineScope
                )
            }
        }
        onDispose {
            liveClient?.disconnect()
        }
    }

    // Fallback on-device TTS ONLY when Gemini Live isn't active
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(context, useGeminiLive) {
        var engine: TextToSpeech? = null
        if (!useGeminiLive) {
            engine = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    engine?.language = Locale.getDefault()
                    engine?.setPitch(1.06f)
                    engine?.setSpeechRate(0.98f)
                    engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) { isSpeaking = true }
                        override fun onDone(utteranceId: String?) { isSpeaking = false }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) { isSpeaking = false }
                    })
                }
            }
        }
        tts = engine
        onDispose {
            engine?.stop()
            engine?.shutdown()
        }
    }

    // Speak every new Aria reply aloud during fallback video call
    LaunchedEffect(mode, state.companionMessages.size, isMuted, useGeminiLive) {
        if (mode == AriaVideoCallMode.ACTIVE && !isMuted && !useGeminiLive) {
            val newest = state.companionMessages.lastOrNull { !it.isUser }
            if (newest != null && newest.id != lastSpokenMsgId) {
                lastSpokenMsgId = newest.id
                val clean = newest.text.replace(Regex("https?://\\S+"), "").trim()
                if (clean.isNotBlank()) {
                    isSpeaking = true
                    tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "aria_call_${newest.id}")
                }
            }
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                onSendVoiceText(spoken)
            }
        }
    }

    fun startMicInput() {
        tts?.stop()
        isSpeaking = false
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Talk to Aria...")
        }
        runCatching { voiceLauncher.launch(intent) }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startMicInput()
    }

    // Pick which pre-synthesized offline looping MP4 to display right now
    val isNight = LocalTime.now().hour >= 21 || LocalTime.now().hour < 6
    val activeVideoPath = when {
        mode == AriaVideoCallMode.INCOMING_RINGING ->
            pack.ringingVideo.ifBlank { pack.idleListeningVideo }
        isSpeaking ->
            pack.talkingVideo.ifBlank { pack.idleListeningVideo }
        isNight ->
            pack.idleNightVideo.ifBlank { pack.idleListeningVideo }
        else ->
            pack.idleListeningVideo
    }

    val pulseTransition = rememberInfiniteTransition(label = "call_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
        label = "pulse_scale"
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.scrim
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 1. Full-screen pre-synthesized offline video loop OR HD avatar fallback
            if (activeVideoPath.isNotBlank() && File(activeVideoPath).exists()) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setOnPreparedListener { mp ->
                                mp.isLooping = true
                                mp.setVolume(0f, 0f)
                                start()
                            }
                            setVideoURI(Uri.fromFile(File(activeVideoPath)))
                        }
                    },
                    update = { view ->
                        val desiredTag = activeVideoPath
                        if (view.tag != desiredTag) {
                            view.tag = desiredTag
                            view.setVideoURI(Uri.fromFile(File(activeVideoPath)))
                            view.start()
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (pack.avatarFilePath.isNotBlank() && File(pack.avatarFilePath).exists()) {
                AsyncImage(
                    model = File(pack.avatarFilePath),
                    contentDescription = "Aria",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                        }
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    ext.companionRose.copy(alpha = 0.45f),
                                    MaterialTheme.colorScheme.surfaceContainerLowest
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    AriaAvatarPortrait(
                        avatar = state.settings.selectedAvatar,
                        size = 180.dp,
                        animateLiveGif = true,
                        isPulsing = true
                    )
                }
            }

            // Subtle dark scrim for crystal-clear readability of call controls
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.55f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.72f)
                            )
                        )
                    )
            )

            // 2. Top caller status bar
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 24.dp, start = 20.dp, end = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Aria",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(Modifier.height(4.dp))
                val statusText = when {
                    mode == AriaVideoCallMode.INCOMING_RINGING -> "Incoming video call..."
                    geminiLiveStatus.isNotBlank() && !isSpeaking -> geminiLiveStatus
                    state.isAriaTyping -> "thinking..."
                    isSpeaking -> "speaking..."
                    else -> "%02d:%02d".format(callSeconds / 60, callSeconds % 60)
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.88f)
                )
            }

            // 3. Bottom controls (Incoming Ringing vs Active Call)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                if (mode == AriaVideoCallMode.ACTIVE && latestAriaText.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.Black.copy(alpha = 0.55f)
                    ) {
                        Text(
                            text = latestAriaText.take(220),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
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
                            Text("Decline", style = MaterialTheme.typography.labelMedium, color = Color.White)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = onAcceptCall,
                                modifier = Modifier
                                    .size(72.dp)
                                    .graphicsLayer {
                                        scaleX = pulseScale
                                        scaleY = pulseScale
                                    }
                                    .clip(CircleShape)
                                    .background(ext.healthMint)
                            ) {
                                Icon(Icons.Rounded.Videocam, "Accept", tint = Color.White, modifier = Modifier.size(32.dp))
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("Accept", style = MaterialTheme.typography.labelMedium, color = Color.White)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                isMuted = !isMuted
                                if (isMuted) {
                                    tts?.stop()
                                    isSpeaking = false
                                }
                            },
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.22f))
                        ) {
                            Icon(
                                if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                contentDescription = "Toggle Audio",
                                tint = Color.White
                            )
                        }

                        IconButton(
                            onClick = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                    startMicInput()
                                } else {
                                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(ext.companionRose)
                        ) {
                            Icon(Icons.Rounded.Mic, "Speak to Aria", tint = Color.White, modifier = Modifier.size(32.dp))
                        }

                        IconButton(
                            onClick = {
                                tts?.stop()
                                onEndCall()
                            },
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error)
                        ) {
                            Icon(Icons.Rounded.CallEnd, "End Call", tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}
