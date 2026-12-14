package com.solstice.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.prefs.AriaAvatar
import com.solstice.app.domain.AriaLiveMood
import com.solstice.app.ui.components.AriaAvatarPortrait
import com.solstice.app.ui.components.WhatsAppTypingBubble
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.SolsticeUiState
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun CompanionScreen(
    state: SolsticeUiState,
    onSendMessage: (String) -> Unit,
    onSendPhotoMessage: (Uri, String) -> Unit,
    onRetryMessage: (CompanionMessageEntity) -> Unit,
    onDeleteMessage: (CompanionMessageEntity) -> Unit,
    onClearChat: () -> Unit,
    onTriggerCheckIn: () -> Unit,
    onSelectAvatar: (AriaAvatar) -> Unit,
    onToggleVoiceAutoSpeak: (Boolean) -> Unit,
    onConsumeSpeech: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleTheme: () -> Unit,
    onSelectModel: (String) -> Unit = {},
    onToggleSmartRouting: (Boolean) -> Unit = {},
    onFetchNimModels: () -> Unit = {},
    identityPack: com.solstice.app.data.AriaIdentityPackState = com.solstice.app.data.AriaIdentityPackState(),
    onImportIdentityPack: (Uri) -> Unit = {},
    onStartVideoCall: () -> Unit = {},
    onTestIncomingCall: () -> Unit = {},
    onSendDocumentMessage: (Uri) -> Unit = {},
    onImportExternalMemory: (Uri) -> Unit = {},
    onLoadOlderMessages: () -> Unit = {},
    onSelectVoice: (String) -> Unit = {},
    onPreviewVoice: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ext = LocalSolsticeColors.current
    var inputText by remember { mutableStateOf("") }
    var showStudio by remember { mutableStateOf(false) }
    val activeVoicePath by com.solstice.app.data.ai.AriaVoiceNotePlayer.playingPath.collectAsStateWithLifecycle()
    val isSpeaking = activeVoicePath != null
    val listState = rememberLazyListState()
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val prewarmScope = androidx.compose.runtime.rememberCoroutineScope()

    LaunchedEffect(state.settings.geminiApiKeysRaw) {
        if (state.settings.geminiKeyPool.isNotEmpty()) {
            com.solstice.app.data.ai.GeminiLiveCallClient.prewarmConnection(prewarmScope)
        }
    }

    val moodAccent = when (state.ariaMood.mood) {
        AriaLiveMood.DEVOTED_WARM -> ext.companionRose
        AriaLiveMood.TENDER_COMFORTING -> ext.sleepViolet
        AriaLiveMood.PROTECTIVE_CARING -> ext.looksGold
        AriaLiveMood.COZY_SERENE -> ext.mindSky
        AriaLiveMood.BRIGHT_PROUD -> ext.healthMint
    }

    // Auto-play genuine Gemini API voice messages only (never robotic on-device Android TTS)
    LaunchedEffect(state.lastAriaReplyForSpeech) {
        val voiceFilePath = state.lastAriaReplyForSpeech
        if (!voiceFilePath.isNullOrBlank()) {
            if (java.io.File(voiceFilePath).exists()) {
                com.solstice.app.data.ai.AriaVoiceNotePlayer.togglePlay(voiceFilePath, context)
            }
            onConsumeSpeech()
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
                inputText = if (inputText.isBlank()) spoken else "$inputText $spoken"
            }
        }
    }

    fun launchVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Talk to Aria...")
        }
        runCatching { voiceLauncher.launch(intent) }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchVoiceInput()
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onSendPhotoMessage(uri, inputText)
            inputText = ""
        }
    }

    val docPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onSendDocumentMessage(uri)
        }
    }

    val reversedMessages = remember(state.companionMessages) {
        state.companionMessages.asReversed()
    }
    val showJumpToLatest by remember {
        derivedStateOf { listState.firstVisibleItemIndex >= 2 }
    }
    val latestMessageId = state.companionMessages.lastOrNull()?.id
    val latestMessageIsUser = state.companionMessages.lastOrNull()?.isUser == true

    // Always snap to the latest message (index 0 in reverseLayout) on new messages/typing when near bottom or user sends
    LaunchedEffect(latestMessageId, state.isAriaTyping) {
        if (reversedMessages.isNotEmpty() || state.isAriaTyping) {
            if (latestMessageIsUser || listState.firstVisibleItemIndex <= 3) {
                listState.animateScrollToItem(0)
            }
        }
    }

    val shouldLoadMoreOlder by remember(reversedMessages.size, state.hasMoreCompanionMessages, state.isLoadingOlderMessages) {
        derivedStateOf {
            if (!state.hasMoreCompanionMessages || state.isLoadingOlderMessages || reversedMessages.isEmpty()) {
                false
            } else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= (reversedMessages.lastIndex - 8).coerceAtLeast(0)
            }
        }
    }
    LaunchedEffect(shouldLoadMoreOlder) {
        if (shouldLoadMoreOlder) {
            onLoadOlderMessages()
        }
    }

    if (showStudio) {
        AriaStudioSheet(
            state = state,
            onDismiss = { showStudio = false },
            onSelectAvatar = onSelectAvatar,
            onToggleVoiceAutoSpeak = onToggleVoiceAutoSpeak,
            onToggleTheme = onToggleTheme,
            onTriggerCheckIn = onTriggerCheckIn,
            onClearChat = onClearChat,
            onSelectModel = onSelectModel,
            onToggleSmartRouting = onToggleSmartRouting,
            onFetchNimModels = onFetchNimModels,
            onOpenSettings = {
                showStudio = false
                onOpenSettings()
            },
            identityPack = identityPack,
            onImportIdentityPack = onImportIdentityPack,
            onStartVideoCall = onStartVideoCall,
            onTestIncomingCall = onTestIncomingCall,
            onImportExternalMemory = onImportExternalMemory,
            onSelectVoice = onSelectVoice,
            onPreviewVoice = onPreviewVoice
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            moodAccent.copy(alpha = 0.12f),
                            ext.ariaAuraGlow.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.25f, 110f),
                        radius = size.width * 0.85f
                    ),
                    radius = size.width * 0.85f,
                    center = Offset(size.width * 0.25f, 110f)
                )
            }
            .imePadding()
    ) {
        // Pure, Minimal Messenger Header — zero programmatic mood tags or signal chips
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.96f),
            tonalElevation = 1.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { showStudio = true }
                            .padding(vertical = 2.dp, horizontal = 2.dp)
                            .testTag("aria_header_studio_trigger"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val lifeState = state.companionLifeSnapshot
                        val headerName = state.settings.activeCompanionDisplayName
                        val presenceDotColor = when {
                            state.isAriaTyping -> ext.looksGold
                            lifeState.isAsleep -> MaterialTheme.colorScheme.outline
                            lifeState.isOfflineBusy -> ext.looksGold.copy(alpha = 0.72f)
                            lifeState.presence == com.solstice.app.domain.AriaPresenceMode.ONLINE -> ext.healthMint
                            else -> ext.looksGold.copy(alpha = 0.7f)
                        }
                        Box {
                            AriaAvatarPortrait(
                                avatar = state.settings.selectedAvatar,
                                size = 46.dp,
                                animateLiveGif = true,
                                isPulsing = state.isAriaTyping || isSpeaking
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(presenceDotColor)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = headerName,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            val isRecordingAudio = state.isAriaTyping && (
                                state.statusBanner?.contains("Recording", ignoreCase = true) == true ||
                                    state.statusBanner?.contains("Gemini voice", ignoreCase = true) == true ||
                                    state.statusBanner?.contains("native audio", ignoreCase = true) == true
                                )
                            Text(
                                text = when {
                                    isRecordingAudio -> "recording voice note..."
                                    state.isAriaTyping -> "typing..."
                                    else -> lifeState.statusLabel
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (state.isAriaTyping) ext.looksGold else presenceDotColor,
                                maxLines = 1
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = onStartVideoCall,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("start_aria_video_call_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Call,
                                contentDescription = "Voice Call Aria",
                                tint = ext.companionRose
                            )
                        }
                        IconButton(
                            onClick = { showStudio = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("open_aria_studio_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Open Aria Studio",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("open_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Open Settings",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f))
            }
        }

        // Pure Message Stream — reverseLayout anchors instantaneously to the latest message above the composer
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp)
                    .testTag("companion_message_list"),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom)
            ) {
                if (state.isAriaTyping) {
                    item(key = "aria_typing_indicator") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start
                        ) {
                            WhatsAppTypingBubble()
                        }
                    }
                }

                items(reversedMessages, key = { it.id }) { msg ->
                    AriaMessageCard(
                        msg = msg,
                        timeFmt = timeFmt,
                        onRetry = onRetryMessage,
                        onDelete = onDeleteMessage,
                        isReadByCompanion = !msg.isUser || msg.timestampMs <= state.lastReadByCompanionMs
                    )
                }

                if (state.hasMoreCompanionMessages) {
                    item(key = "load_older_messages_header") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                onClick = onLoadOlderMessages,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, ext.glassStroke),
                                modifier = Modifier.testTag("load_older_messages_pill")
                            ) {
                                Text(
                                    text = if (state.isLoadingOlderMessages) {
                                        "Loading earlier messages..."
                                    } else {
                                        "Load earlier messages (${state.totalCompanionMessageCount - state.companionMessages.size} more)"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = showJumpToLatest,
                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                exit = fadeOut() + scaleOut(targetScale = 0.85f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 12.dp)
            ) {
                Surface(
                    onClick = {
                        prewarmScope.launch { listState.animateScrollToItem(0) }
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
                    tonalElevation = 4.dp,
                    shadowElevation = 4.dp,
                    border = BorderStroke(1.dp, ext.glassStroke),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("jump_to_latest_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Scroll to latest message",
                            tint = ext.companionRose,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Latest",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Cleanly Aligned Single-Baseline Composer Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, ext.glassStroke)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("chat_attach_photo_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = "Send photo to Aria",
                            tint = ext.looksGold
                        )
                    }
                    IconButton(
                        onClick = {
                            docPicker.launch(arrayOf("text/*", "application/json", "application/pdf", "*/*"))
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("chat_attach_doc_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AttachFile,
                            contentDescription = "Share document with Aria",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    TextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("Message Aria...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("aria_message_input"),
                        maxLines = 4,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            disabledContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent
                        )
                    )

                    IconButton(
                        onClick = {
                            val hasMic = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasMic) launchVoiceInput() else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chat_voice_input_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Speak message to Aria",
                            tint = ext.companionRose
                        )
                    }
                }
            }

            IconButton(
                onClick = {
                    val text = inputText.trim()
                    if (text.isNotEmpty()) {
                        onSendMessage(text)
                        inputText = ""
                    }
                },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier
                    .size(50.dp)
                    .testTag("send_aria_message_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send message")
            }
        }
    }
}
