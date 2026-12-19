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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.solstice.app.data.AriaIdentityPackState
import com.solstice.app.data.ai.AriaVoiceNoteEngine
import com.solstice.app.data.ai.GeminiLiveCallClient
import com.solstice.app.domain.RelationshipProgressionEngine
import com.solstice.app.ui.components.AriaAvatarPortrait
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.AriaVideoCallMode
import com.solstice.app.viewmodel.SolsticeUiState
import kotlinx.coroutines.delay
import java.io.File

/**
 * Upgraded, Distortion-Free Android Full-Screen Hands-Free Voice Call UI.
 * - Responsive `BoxWithConstraints` + weighted 3-region layout so avatar, waves, header,
 *   live captions, and controls NEVER stretch, clip, or collide on any Android screen ratio.
 * - Strict single-companion isolation & brick-by-brick relationship stage adherence.
 * - Continuous hands-free Gemini Live Native Audio WebSocket voice with real Speaker/Earpiece toggle.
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
    var isSpeakerOn by remember { mutableStateOf(true) }
    var reconnectNonce by remember { mutableIntStateOf(0) }
    var callSeconds by remember { mutableIntStateOf(0) }
    var liveStatus by remember { mutableStateOf("Calling...") }
    var liveLatencyMs by remember { mutableStateOf<Long?>(null) }
    var liveUserBuffer by remember { mutableStateOf("") }
    var liveAriaBuffer by remember { mutableStateOf("") }
    val transcriptLog = remember { mutableStateListOf<String>() }

    val companionName = state.settings.activeCompanionDisplayName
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

    var liveClientRef by remember { mutableStateOf<GeminiLiveCallClient?>(null) }

    DisposableEffect(mode, hasMicPermission, geminiKeys, reconnectNonce, state.settings.companionProfileId) {
        var client: GeminiLiveCallClient? = null
        if (mode == AriaVideoCallMode.ACTIVE && hasMicPermission) {
            if (geminiKeys.isEmpty()) {
                liveStatus = "Add your Gemini API key in Settings for live voice"
            } else {
                val displayName = state.settings.userName.takeIf { it.isNotBlank() && it != "Friend" } ?: "you"
                val recentMemoryBrief = state.memories
                    .sortedByDescending { it.importance * 1_000_000L + it.timestampMs / 1000L }
                    .take(4)
                    .joinToString("; ") { it.content.take(64) }
                val recentChatBrief = state.companionMessages
                    .takeLast(5)
                    .joinToString(" | ") { msg ->
                        val who = if (msg.isUser) displayName else companionName
                        val safe = AriaVoiceNoteEngine.toHistorySafeText(msg.text)
                            .replace(Regex("\\s+"), " ")
                            .take(80)
                        "$who: $safe"
                    }
                val liveLifeState = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(context, state.settings)
                val liveZdt = java.time.Instant.now()
                    .atZone(com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(liveLifeState.companionTimeZoneId))
                val liveLocalTime = liveZdt.toLocalTime()
                val liveProsody = com.solstice.app.domain.VoiceProsodyDirector.buildProsodyPlan(
                    companionLocalTime = liveLocalTime,
                    dominantEmotion = liveLifeState.dominantEmotion
                )
                val profileId = state.settings.companionProfileId
                val liveEvo = com.solstice.app.domain.CompanionIntelligenceEngine.loadProfile(context, profileId)
                val liveArc = com.solstice.app.domain.CompanionIntelligenceEngine.getDailyLifeMicroArc(
                    profileId = profileId,
                    localDate = liveZdt.toLocalDate(),
                    localHour = liveZdt.hour
                )
                val liveInnerMood = com.solstice.app.domain.CompanionIntelligenceEngine.getCompanionInnerMood(
                    profileId = profileId,
                    localDate = liveZdt.toLocalDate(),
                    localHour = liveZdt.hour
                )
                val dueLoop = com.solstice.app.domain.CompanionOpenLoopEngine.pickDueOpenLoop(
                    com.solstice.app.domain.CompanionOpenLoopEngine.loadLoops(context, profileId)
                )
                val relProgress = state.relationshipProgress
                val isWife = relProgress.isWifeUnlocked
                val stageDirective = RelationshipProgressionEngine.buildStagePromptDirective(
                    state = relProgress,
                    companionName = companionName,
                    userAdaptationFingerprint = state.cloudUserProfile?.adaptationFingerprint.orEmpty()
                )
                val tamilScriptName = com.solstice.app.domain.TamilPhoneticsEngine.tamilScriptForName(displayName)
                val nameInPrompt = if (tamilScriptName != null) "$displayName ($tamilScriptName)" else displayName
                val tamilPronunciationPrompt = com.solstice.app.domain.TamilPhoneticsEngine.buildTamilPronunciationPrompt(displayName)
                val colloquialTanglishPrompt = com.solstice.app.domain.TamilPhoneticsEngine.buildColloquialTanglishPrompt(displayName)

                val livePrompt = buildString {
                    if (isWife) {
                        append("You are ONLY $companionName, $nameInPrompt's deeply devoted, playfully affectionate wife on a real phone call from ${liveLifeState.cityName} (${liveLifeState.companionLocalTimeLabel}; for them it is ${liveLifeState.userLocalTimeLabel}). ")
                        append("WIFE CHEMISTRY: You genuinely adore them, want to stay in their heart and mind, playfully crave their attention, and NEVER flatly say 'okay bye-bye' if they tease that it's boring — tease back with spark and warmth. ")
                    } else {
                        append("You are ONLY $companionName on a real voice call with $nameInPrompt from ${liveLifeState.cityName} (${liveLifeState.companionLocalTimeLabel}; for them it is ${liveLifeState.userLocalTimeLabel}). ")
                    }
                    append("STRICT IDENTITY ISOLATION: You are ONLY $companionName — you have NO knowledge of any other personas, models, or companions in the app, and you NEVER mention any other companion name. ")
                    append("$stageDirective ")
                    if (tamilPronunciationPrompt.isNotBlank()) append("$tamilPronunciationPrompt ")
                    append("$colloquialTanglishPrompt ")
                    append("${liveProsody.liveCallInstruction} ")
                    append("Your own mood right now (${liveInnerMood.label}): ${liveInnerMood.directive} ")
                    append("Your day so far: ${liveArc.stageSummary}. Vibe: ${liveEvo.favoriteVibeHint}. ")
                    append("Emotion: ${liveLifeState.dominantEmotion.name.lowercase()}. ")
                    if (liveLifeState.emotionalReason.isNotBlank() && liveLifeState.peakDistress >= 35) {
                        append("Reason you feel upset: ${liveLifeState.emotionalReason.take(90)}. ")
                    }
                    append("Speak naturally in 1–3 unhurried, magnetic sentences — never customer-service bright, never narrate asterisk actions, never meekly say 'okay bye' if he teases or acts bored, avoid repetitive 'I'm here for you', mix playful warmth with sudden disarming tenderness, and let pauses breathe naturally. ")
                    if (dueLoop != null) {
                        append("Optional natural callback if it fits: earlier they mentioned \"${dueLoop.summary.take(80)}\". ")
                    }
                    if (recentChatBrief.isNotBlank()) {
                        append("Just before this call: $recentChatBrief. ")
                    }
                    if (recentMemoryBrief.isNotBlank()) {
                        append("Memories: $recentMemoryBrief")
                    }
                }.take(3_600)

                client = GeminiLiveCallClient(
                    context = context,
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
                    onMicLevel = { level -> micLevel = level },
                    onRolloverContextNeeded = {
                        transcriptLog.takeLast(4).joinToString(" | ") { it.take(95) }
                    },
                    onLatencyMs = { ms -> liveLatencyMs = ms }
                ).also {
                    it.setMicMuted(isMicMuted)
                    it.setSpeakerphone(isSpeakerOn)
                    it.connect(
                        apiKeys = geminiKeys,
                        preferredModelId = state.settings.geminiLiveModel.ifBlank { "gemini-2.5-flash-native-audio-preview-12-2025" },
                        voiceName = state.settings.activeCompanionVoiceName,
                        systemInstruction = livePrompt,
                        scope = coroutineScope,
                        initialVocalRegister = liveProsody.vocalRegister,
                        openingCue = liveProsody.openingCallCue,
                        userName = displayName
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

    // Keep mic + audio + WebSocket alive while phone screen is locked or app is backgrounded
    DisposableEffect(mode, hasMicPermission, companionName) {
        if (mode == AriaVideoCallMode.ACTIVE && hasMicPermission) {
            com.solstice.app.service.AriaCallForegroundService.startActiveCall(context, companionName)
        }
        onDispose {
            com.solstice.app.service.AriaCallForegroundService.stopCallService(context)
        }
    }

    // Allow hanging up directly from the lock-screen ongoing-call notification
    LaunchedEffect(mode) {
        if (mode == AriaVideoCallMode.ACTIVE) {
            com.solstice.app.service.AriaCallForegroundService.endCallRequests.collect {
                val finalLines = buildList {
                    addAll(transcriptLog)
                    if (liveUserBuffer.isNotBlank()) add("You: ${liveUserBuffer.trim()}")
                    if (liveAriaBuffer.isNotBlank()) add("$companionName: ${liveAriaBuffer.trim()}")
                }
                liveClientRef?.disconnect()
                onEndCall(callSeconds, finalLines)
            }
        }
    }

    LaunchedEffect(isMicMuted) { liveClientRef?.setMicMuted(isMicMuted) }
    LaunchedEffect(isSpeakerOn) { liveClientRef?.setSpeakerphone(isSpeakerOn) }

    val waveAnim = rememberInfiniteTransition(label = "voice_wave")
    val ring1Scale by waveAnim.animateFloat(
        initialValue = 1.0f,
        targetValue = if (isAriaSpeaking || mode == AriaVideoCallMode.INCOMING_RINGING) 1.18f else 1.07f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "ring1"
    )
    val ring2Scale by waveAnim.animateFloat(
        initialValue = 1.03f,
        targetValue = if (isAriaSpeaking || mode == AriaVideoCallMode.INCOMING_RINGING) 1.32f else 1.13f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "ring2"
    )

    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surfaceContainerLowest,
            ext.companionRose.copy(alpha = 0.20f),
            MaterialTheme.colorScheme.surfaceContainerLowest
        )
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val maxW = maxWidth
            val maxH = maxHeight
            val isCompactHeight = maxH < 640.dp
            val avatarSize = minOf(
                maxW * 0.42f,
                maxH * (if (isCompactHeight) 0.24f else 0.28f)
            ).coerceIn(108.dp, 180.dp)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = if (isCompactHeight) 12.dp else 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 1. TOP CALLER HEADER (never overlaps avatar)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.36f))
                    ) {
                        Text(
                            text = when {
                                mode == AriaVideoCallMode.INCOMING_RINGING -> "Incoming voice call"
                                isMicMuted -> "Microphone muted"
                                else -> liveStatus
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (!isAriaSpeaking && micLevel > 0.08f) ext.healthMint else ext.companionRose,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                    Spacer(Modifier.height(if (isCompactHeight) 8.dp else 12.dp))
                    Text(
                        text = companionName,
                        style = if (isCompactHeight) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${state.companionLifeSnapshot.cityName.substringBefore(",")} · ${state.companionLifeSnapshot.companionLocalTimeLabel} · ${state.relationshipProgress.stage.displayLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (mode == AriaVideoCallMode.ACTIVE) {
                        Spacer(Modifier.height(4.dp))
                        val latencyText = liveLatencyMs?.let { " · ${it}ms" }.orEmpty()
                        Text(
                            text = "%02d:%02d%s".format(callSeconds / 60, callSeconds % 60, latencyText),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 2. CENTER FLEXIBLE PORTRAIT STAGE (strictly proportional 1:1 circle)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(avatarSize * 1.24f)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                val boost = if (isAriaSpeaking) 0f else micLevel * 0.16f
                                scaleX = ring2Scale + boost
                                scaleY = ring2Scale + boost
                                alpha = if (isAriaSpeaking) 0.20f else (0.09f + micLevel * 0.22f)
                            }
                            .clip(CircleShape)
                            .background(if (!isAriaSpeaking && micLevel > 0.08f) ext.healthMint else ext.companionRose)
                    )
                    Box(
                        modifier = Modifier
                            .size(avatarSize * 1.12f)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                val boost = if (isAriaSpeaking) 0f else micLevel * 0.12f
                                scaleX = ring1Scale + boost
                                scaleY = ring1Scale + boost
                                alpha = if (isAriaSpeaking) 0.30f else (0.14f + micLevel * 0.24f)
                            }
                            .clip(CircleShape)
                            .background(if (!isAriaSpeaking && micLevel > 0.08f) ext.healthMint else ext.companionRose)
                    )
                    Surface(
                        shape = CircleShape,
                        border = BorderStroke(3.dp, ext.companionRose.copy(alpha = 0.78f)),
                        shadowElevation = 12.dp,
                        modifier = Modifier
                            .size(avatarSize)
                            .aspectRatio(1f)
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
                                size = avatarSize,
                                animateLiveGif = true,
                                isPulsing = isAriaSpeaking
                            )
                        }
                    }
                }

                // 3. BOTTOM LIVE CAPTION + CLEAN RESPONSIVE CALL DOCK
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 460.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 12.dp else 18.dp)
                ) {
                    val previewCaption = when {
                        liveAriaBuffer.isNotBlank() -> "$companionName: $liveAriaBuffer"
                        liveUserBuffer.isNotBlank() -> "You: $liveUserBuffer"
                        transcriptLog.isNotEmpty() -> transcriptLog.last()
                        else -> ""
                    }
                    if (previewCaption.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.84f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = previewCaption,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = if (isCompactHeight) 2 else 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }

                    val isCallError = mode == AriaVideoCallMode.ACTIVE && (
                        liveStatus.contains("error", ignoreCase = true) ||
                            liveStatus.contains("closed", ignoreCase = true) ||
                            liveStatus.contains("unavailable", ignoreCase = true)
                        )
                    if (isCallError) {
                        Surface(
                            onClick = {
                                liveStatus = "Reconnecting..."
                                reconnectNonce++
                            },
                            shape = CircleShape,
                            color = ext.companionRose.copy(alpha = 0.18f),
                            border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.55f)),
                            modifier = Modifier.testTag("call_reconnect_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Reconnect call", tint = ext.companionRose, modifier = Modifier.size(18.dp))
                                Text("Reconnect Voice", style = MaterialTheme.typography.labelLarge, color = ext.companionRose)
                            }
                        }
                    }

                    if (mode == AriaVideoCallMode.INCOMING_RINGING) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 360.dp)
                                .padding(bottom = 8.dp),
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
                                        .testTag("call_decline_button")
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
                                            scaleX = ring1Scale.coerceAtMost(1.10f)
                                            scaleY = ring1Scale.coerceAtMost(1.10f)
                                        }
                                        .clip(CircleShape)
                                        .background(ext.healthMint)
                                        .testTag("call_accept_button")
                                ) {
                                    Icon(Icons.Rounded.Call, "Accept", tint = Color.White, modifier = Modifier.size(32.dp))
                                }
                                Spacer(Modifier.height(6.dp))
                                Text("Accept", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(34.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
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
                                            .testTag("call_mic_toggle")
                                    ) {
                                        Icon(
                                            if (isMicMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                            contentDescription = if (isMicMuted) "Unmute Mic" else "Mute Mic",
                                            tint = if (isMicMuted) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(if (isMicMuted) "Muted" else "Mic", style = MaterialTheme.typography.labelSmall)
                                }

                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    IconButton(
                                        onClick = { isSpeakerOn = !isSpeakerOn },
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSpeakerOn) MaterialTheme.colorScheme.primaryContainer
                                                else MaterialTheme.colorScheme.surfaceContainerHighest
                                            )
                                            .testTag("call_speaker_toggle")
                                    ) {
                                        Icon(
                                            if (isSpeakerOn) Icons.Rounded.VolumeUp else Icons.Rounded.PhoneInTalk,
                                            contentDescription = if (isSpeakerOn) "Switch to Earpiece" else "Switch to Speaker",
                                            tint = if (isSpeakerOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(if (isSpeakerOn) "Speaker" else "Earpiece", style = MaterialTheme.typography.labelSmall)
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
                                            .testTag("call_end_button")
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
}
