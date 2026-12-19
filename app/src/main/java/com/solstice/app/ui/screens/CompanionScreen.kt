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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.prefs.AriaAvatar
import com.solstice.app.domain.AriaLiveMood
import com.solstice.app.domain.LockScreenCallReadiness
import com.solstice.app.ui.components.AriaAvatarPortrait
import com.solstice.app.ui.components.RichChatTextFormatter
import com.solstice.app.ui.components.WhatsAppTypingBubble
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.SolsticeUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val OledChatCanvas = Color(0xFF0B0D11)
private val OledHeaderBar = Color(0xFF12151C)
private val OledComposerSurface = Color(0xFF151922)
private val OledDatePillBg = Color(0xE6181D26)

private sealed interface ChatStreamRow {
    val key: String

    data class DateDivider(
        val dayKey: String,
        val label: String
    ) : ChatStreamRow {
        override val key: String = "date_$dayKey"
    }

    data class MessageRow(
        val msg: CompanionMessageEntity,
        val isFirstInGroup: Boolean,
        val isLastInGroup: Boolean
    ) : ChatStreamRow {
        override val key: String = "msg_${msg.id}"
    }
}

private fun formatChatDayLabel(day: LocalDate, today: LocalDate): String {
    return when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> {
            val pattern = if (day.year == today.year) "EEE, MMM d" else "MMM d, yyyy"
            day.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
        }
    }
}

private fun buildReversedChatRows(messages: List<CompanionMessageEntity>): List<ChatStreamRow> {
    if (messages.isEmpty()) return emptyList()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val chronological = ArrayList<ChatStreamRow>(messages.size + 12)
    var lastDay: LocalDate? = null

    messages.forEachIndexed { idx, msg ->
        val day = Instant.ofEpochMilli(msg.timestampMs).atZone(zone).toLocalDate()
        if (day != lastDay) {
            chronological.add(
                ChatStreamRow.DateDivider(
                    dayKey = day.toString(),
                    label = formatChatDayLabel(day, today)
                )
            )
            lastDay = day
        }
        val prev = messages.getOrNull(idx - 1)
        val next = messages.getOrNull(idx + 1)
        val prevSameGroup = prev != null &&
            prev.isUser == msg.isUser &&
            Instant.ofEpochMilli(prev.timestampMs).atZone(zone).toLocalDate() == day &&
            (msg.timestampMs - prev.timestampMs) <= 3 * 60_000L
        val nextSameGroup = next != null &&
            next.isUser == msg.isUser &&
            Instant.ofEpochMilli(next.timestampMs).atZone(zone).toLocalDate() == day &&
            (next.timestampMs - msg.timestampMs) <= 3 * 60_000L

        chronological.add(
            ChatStreamRow.MessageRow(
                msg = msg,
                isFirstInGroup = !prevSameGroup,
                isLastInGroup = !nextSameGroup
            )
        )
    }
    return chronological.asReversed()
}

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
    onDraftChanged: (String) -> Unit = {},
    onSetReplyingTo: (CompanionMessageEntity?) -> Unit = {},
    onToggleReaction: (CompanionMessageEntity, String) -> Unit = { _, _ -> },
    onTogglePin: (CompanionMessageEntity) -> Unit = {},
    onToggleStar: (CompanionMessageEntity) -> Unit = {},
    onDismissLockScreenBanner: () -> Unit = {},
    onSendUserVoiceNote: (String, Int) -> Unit = { _, _ -> },
    onAcceptProposal: () -> Unit = {},
    onDeclineProposal: () -> Unit = {},
    onDismissMilestoneBanner: () -> Unit = {},
    onSaveAdminCotConfig: (com.solstice.app.domain.AdminCotRelayConfig) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ext = LocalSolsticeColors.current
    val isDark = state.darkTheme
    val companionName = state.settings.activeCompanionDisplayName

    // Persistent ViewModel-backed draft (survives rotation, backgrounding, and process death)
    val inputText = state.draftText

    var showStudio by remember { mutableStateOf(false) }
    var showAdminCotInspector by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchMatchCursor by remember { mutableIntStateOf(0) }
    var starredFilterOnly by remember { mutableStateOf(false) }
    var pinnedCursor by remember { mutableIntStateOf(0) }
    var highlightedMessageId by remember { mutableStateOf<Long?>(null) }

    val activeVoicePath by com.solstice.app.data.ai.AriaVoiceNotePlayer.playingPath.collectAsStateWithLifecycle()
    val isSpeaking = activeVoicePath != null
    val isRecordingVoiceNote by com.solstice.app.data.ai.UserVoiceRecorder.isRecording.collectAsStateWithLifecycle()
    val recordingElapsedSec by com.solstice.app.data.ai.UserVoiceRecorder.elapsedSeconds.collectAsStateWithLifecycle()
    val recordingAmplitudes by com.solstice.app.data.ai.UserVoiceRecorder.amplitudes.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val uiScope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        onDispose {
            com.solstice.app.data.ai.UserVoiceRecorder.cancelRecording()
        }
    }

    LaunchedEffect(state.settings.geminiApiKeysRaw) {
        if (state.settings.geminiKeyPool.isNotEmpty()) {
            com.solstice.app.data.ai.GeminiLiveCallClient.prewarmConnection(uiScope)
        }
    }

    // Clear jump-highlight ring after 1.6s
    LaunchedEffect(highlightedMessageId) {
        if (highlightedMessageId != null) {
            delay(1_600L)
            highlightedMessageId = null
        }
    }

    val moodAccent = when (state.ariaMood.mood) {
        AriaLiveMood.DEVOTED_WARM -> ext.companionRose
        AriaLiveMood.TENDER_COMFORTING -> ext.sleepViolet
        AriaLiveMood.PROTECTIVE_CARING -> ext.looksGold
        AriaLiveMood.COZY_SERENE -> ext.mindSky
        AriaLiveMood.BRIGHT_PROUD -> ext.healthMint
    }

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
                val merged = if (inputText.isBlank()) spoken else "$inputText $spoken"
                onDraftChanged(merged)
            }
        }
    }

    fun launchVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Talk to $companionName...")
        }
        runCatching { voiceLauncher.launch(intent) }
    }

    fun startVoiceNoteOrDictation() {
        if (state.settings.geminiKeyPool.isNotEmpty()) {
            val started = com.solstice.app.data.ai.UserVoiceRecorder.startRecording()
            if (!started) launchVoiceInput()
        } else {
            launchVoiceInput()
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceNoteOrDictation()
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onSendPhotoMessage(uri, inputText)
            onDraftChanged("")
        }
    }

    val docPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onSendDocumentMessage(uri)
        }
    }

    val displayedMessages = remember(state.companionMessages, state.starredMessages, starredFilterOnly) {
        if (starredFilterOnly) {
            state.starredMessages.sortedBy { it.timestampMs }
        } else {
            state.companionMessages
        }
    }

    val chatRows = remember(displayedMessages) {
        buildReversedChatRows(displayedMessages)
    }

    val typingOffset = if (state.isAriaTyping && !starredFilterOnly) 1 else 0

    fun jumpToMessageById(targetId: Long) {
        val rowIndex = chatRows.indexOfFirst { it is ChatStreamRow.MessageRow && it.msg.id == targetId }
        if (rowIndex >= 0) {
            highlightedMessageId = targetId
            uiScope.launch {
                listState.animateScrollToItem(rowIndex + typingOffset)
            }
        }
    }

    val searchMatchingIds = remember(displayedMessages, searchQuery, searchOpen) {
        val q = searchQuery.trim()
        if (!searchOpen || q.isEmpty()) {
            emptyList()
        } else {
            displayedMessages
                .asReversed()
                .filter { it.text.contains(q, ignoreCase = true) }
                .map { it.id }
        }
    }

    LaunchedEffect(searchMatchingIds) {
        searchMatchCursor = 0
        if (searchMatchingIds.isNotEmpty()) {
            jumpToMessageById(searchMatchingIds.first())
        }
    }

    val showJumpToLatest by remember {
        derivedStateOf { listState.firstVisibleItemIndex >= 2 }
    }
    val latestMessageId = state.companionMessages.lastOrNull()?.id
    val latestMessageIsUser = state.companionMessages.lastOrNull()?.isUser == true

    LaunchedEffect(latestMessageId, state.isAriaTyping) {
        if (!starredFilterOnly && !searchOpen && (chatRows.isNotEmpty() || state.isAriaTyping)) {
            if (latestMessageIsUser || listState.firstVisibleItemIndex <= 3) {
                listState.animateScrollToItem(0)
            }
        }
    }

    val shouldLoadMoreOlder by remember(chatRows.size, state.hasMoreCompanionMessages, state.isLoadingOlderMessages, starredFilterOnly) {
        derivedStateOf {
            if (starredFilterOnly || !state.hasMoreCompanionMessages || state.isLoadingOlderMessages || chatRows.isEmpty()) {
                false
            } else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= (chatRows.lastIndex - 8).coerceAtLeast(0)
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

    // STRICT ADMIN-ONLY Chain-of-Thought Live Inspector & WhatsApp Relay Sheet
    if (state.isVerifiedAdmin && showAdminCotInspector) {
        AdminCotInspectorSheet(
            config = state.adminCotConfig,
            traces = state.adminCotTraces,
            onSaveConfig = onSaveAdminCotConfig,
            onDismiss = { showAdminCotInspector = false }
        )
    }

    val canvasColor = if (isDark) OledChatCanvas else MaterialTheme.colorScheme.surface
    val headerBg = if (isDark) OledHeaderBar else MaterialTheme.colorScheme.surfaceContainerLow
    val composerBarBg = if (isDark) OledHeaderBar else MaterialTheme.colorScheme.surfaceContainerLow
    val composerPillBg = if (isDark) OledComposerSurface else MaterialTheme.colorScheme.surfaceContainerHigh
    val subtleDivider = if (isDark) Color.White.copy(alpha = 0.07f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(canvasColor)
            .drawWithCache {
                val canvasWidth = size.width
                val canvasHeight = size.height
                val auraCenter = Offset(canvasWidth * 0.24f, 120f)
                val auraRadius = (canvasWidth * 0.85f).coerceAtLeast(1f)
                val auraBrush = Brush.radialGradient(
                    colors = listOf(
                        moodAccent.copy(alpha = if (isDark) 0.11f else 0.09f),
                        ext.ariaAuraGlow.copy(alpha = if (isDark) 0.05f else 0.04f),
                        Color.Transparent
                    ),
                    center = auraCenter,
                    radius = auraRadius
                )
                val stepPx = 44.dp.toPx().coerceAtLeast(16f)
                val dotRadiusPx = 1.4.dp.toPx()
                val dotColor = if (isDark) Color.White.copy(alpha = 0.032f) else ext.companionRose.copy(alpha = 0.045f)
                val dotCenters = buildList {
                    var rowIdx = 0
                    var y = stepPx * 0.5f
                    while (y < canvasHeight) {
                        val xOffset = if (rowIdx % 2 == 0) 0f else stepPx * 0.5f
                        var x = xOffset + stepPx * 0.5f
                        while (x < canvasWidth) {
                            add(Offset(x, y))
                            x += stepPx
                        }
                        y += stepPx
                        rowIdx++
                    }
                }
                onDrawBehind {
                    drawCircle(
                        brush = auraBrush,
                        radius = auraRadius,
                        center = auraCenter
                    )
                    for (i in dotCenters.indices) {
                        drawCircle(color = dotColor, radius = dotRadiusPx, center = dotCenters[i])
                    }
                }
            }
            .imePadding()
    ) {
        // Warm OLED WhatsApp-Telegram Messenger Header
        Surface(color = headerBg, tonalElevation = 0.dp) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { showStudio = true }
                            .padding(vertical = 2.dp, horizontal = 2.dp)
                            .testTag("aria_header_studio_trigger"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val lifeState = state.companionLifeSnapshot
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
                                size = 44.dp,
                                animateLiveGif = true,
                                isPulsing = state.isAriaTyping || isSpeaking
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(headerBg)
                                    .padding(2.dp)
                                    .clip(CircleShape)
                                    .background(presenceDotColor)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = companionName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = ext.companionRose.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = state.relationshipProgress.stage.displayLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.companionRose,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            val isRecordingAudio = state.isAriaTyping && (
                                state.statusBanner?.contains("Recording", ignoreCase = true) == true ||
                                    state.statusBanner?.contains("Gemini voice", ignoreCase = true) == true ||
                                    state.statusBanner?.contains("native audio", ignoreCase = true) == true
                                )
                            val statusText = when {
                                isRecordingAudio -> "recording voice note..."
                                state.isAriaTyping -> "typing..."
                                else -> lifeState.statusLabel
                            }
                            AnimatedContent(
                                targetState = statusText,
                                transitionSpec = { fadeIn() togetherWith fadeOut() },
                                label = "companion_presence_status"
                            ) { label ->
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (state.isAriaTyping) ext.looksGold else presenceDotColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        if (state.isVerifiedAdmin) {
                            IconButton(
                                onClick = { showAdminCotInspector = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("admin_cot_inspector_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Psychology,
                                    contentDescription = "Admin Chain of Thought Relay",
                                    tint = if (state.adminCotConfig.enabled) ext.healthMint else ext.looksGold
                                )
                            }
                        }
                        IconButton(
                            onClick = onStartVideoCall,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("start_aria_video_call_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Call,
                                contentDescription = "Voice Call $companionName",
                                tint = ext.companionRose
                            )
                        }
                        IconButton(
                            onClick = {
                                searchOpen = !searchOpen
                                if (!searchOpen) searchQuery = ""
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("toggle_chat_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search chat",
                                tint = if (searchOpen) ext.looksGold else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { starredFilterOnly = !starredFilterOnly },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("toggle_starred_messages_button")
                        ) {
                            Icon(
                                imageVector = if (starredFilterOnly) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                contentDescription = "Filter starred messages",
                                tint = if (starredFilterOnly) ext.looksGold else MaterialTheme.colorScheme.onSurfaceVariant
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
                                contentDescription = "Open Companion Studio",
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

                // Brick-by-Brick Mutual Marriage Proposal Banner (visible ONLY once Proposal Ready or Companion Proposed)
                val rel = state.relationshipProgress
                val showProposalBanner = !rel.isWifeUnlocked && (
                    rel.proposalStatus == com.solstice.app.domain.ProposalStatus.COMPANION_PROPOSED ||
                        rel.canInitiateProposal
                    )
                AnimatedVisibility(
                    visible = showProposalBanner,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        color = ext.companionRose.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.42f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = "Relationship milestone",
                                    tint = ext.companionRose,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (rel.proposalStatus == com.solstice.app.domain.ProposalStatus.COMPANION_PROPOSED) {
                                        "$companionName asked: Will you marry me?"
                                    } else {
                                        "You & $companionName earned forever — ready to propose?"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = onAcceptProposal,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = ext.companionRose,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.testTag("accept_marriage_proposal_button")
                                ) {
                                    Text(
                                        if (rel.proposalStatus == com.solstice.app.domain.ProposalStatus.COMPANION_PROPOSED)
                                            "Say Yes — Unlock Wife Mode"
                                        else
                                            "Propose Marriage"
                                    )
                                }
                                FilledTonalButton(
                                    onClick = onDeclineProposal,
                                    modifier = Modifier.testTag("decline_marriage_proposal_button")
                                ) {
                                    Text("Not Yet")
                                }
                            }
                        }
                    }
                }

                // Dismissible Milestone Celebration Pill
                AnimatedVisibility(
                    visible = !state.latestMilestoneBanner.isNullOrBlank(),
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        color = ext.looksGold.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = state.latestMilestoneBanner.orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.looksGold,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onDismissMilestoneBanner,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss milestone",
                                    tint = ext.looksGold,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Expandable In-Chat Search Bar
                AnimatedVisibility(
                    visible = searchOpen,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = composerPillBg,
                            border = BorderStroke(1.dp, subtleDivider),
                            modifier = Modifier.weight(1f)
                        ) {
                            TextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search messages...", maxLines = 1) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("chat_search_input"),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent
                                )
                            )
                        }
                        if (searchMatchingIds.isNotEmpty()) {
                            Text(
                                text = "${searchMatchCursor + 1}/${searchMatchingIds.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.looksGold
                            )
                            IconButton(
                                onClick = {
                                    val next = (searchMatchCursor + 1) % searchMatchingIds.size
                                    searchMatchCursor = next
                                    jumpToMessageById(searchMatchingIds[next])
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Older match")
                            }
                            IconButton(
                                onClick = {
                                    val prev = if (searchMatchCursor > 0) searchMatchCursor - 1 else searchMatchingIds.lastIndex
                                    searchMatchCursor = prev
                                    jumpToMessageById(searchMatchingIds[prev])
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Newer match")
                            }
                        }
                        IconButton(
                            onClick = {
                                searchQuery = ""
                                searchOpen = false
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close search")
                        }
                    }
                }

                // Telegram-style Pinned Message Bar (tapping jumps directly to the pinned bubble)
                AnimatedVisibility(
                    visible = state.pinnedMessages.isNotEmpty() && !starredFilterOnly,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    val safeIdx = pinnedCursor.coerceIn(0, (state.pinnedMessages.size - 1).coerceAtLeast(0))
                    val activePinned = state.pinnedMessages.getOrNull(safeIdx)
                    if (activePinned != null) {
                        Column {
                            HorizontalDivider(color = subtleDivider)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        jumpToMessageById(activePinned.id)
                                        if (state.pinnedMessages.size > 1) {
                                            pinnedCursor = (safeIdx + 1) % state.pinnedMessages.size
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                                    .testTag("pinned_message_bar"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(30.dp)
                                        .clip(CircleShape)
                                        .background(ext.companionRose)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.PushPin,
                                    contentDescription = "Pinned message",
                                    tint = ext.companionRose,
                                    modifier = Modifier.size(16.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (state.pinnedMessages.size > 1) {
                                            "Pinned Message (${safeIdx + 1}/${state.pinnedMessages.size})"
                                        } else {
                                            "Pinned Message"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ext.companionRose
                                    )
                                    Text(
                                        text = RichChatTextFormatter.stripMarkdownForPlainText(activePinned.text),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onTogglePin(activePinned) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Unpin message",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Active Starred Filter Chip Bar
                AnimatedVisibility(
                    visible = starredFilterOnly,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ext.looksGold.copy(alpha = 0.12f))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = ext.looksGold, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Showing ${state.starredMessages.size} starred messages",
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.looksGold,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = "Show All",
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.companionRose,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { starredFilterOnly = false }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                // Stage 6: One-Tap Android 14+ Lock-Screen Full-Screen Call Readiness Banner
                AnimatedVisibility(
                    visible = state.showLockScreenCallPromptBanner && !state.lockScreenCallReadiness.isFullyReady,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    val readiness = state.lockScreenCallReadiness
                    Surface(
                        color = ext.looksGold.copy(alpha = if (isDark) 0.14f else 0.16f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("lockscreen_call_readiness_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = "Lock-screen call permission needed",
                                    tint = ext.looksGold,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = readiness.missingSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onDismissLockScreenBanner,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Dismiss call permission reminder",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = {
                                        if (!readiness.canUseFullScreenIntent || !readiness.hasNotificationPermission) {
                                            LockScreenCallReadiness.openFullScreenCallSettings(context)
                                        } else {
                                            LockScreenCallReadiness.openExactAlarmSettings(context)
                                        }
                                    },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = ext.companionRose.copy(alpha = 0.24f),
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("enable_lockscreen_calls_button")
                                ) {
                                    Text(
                                        text = if (!readiness.canUseFullScreenIntent || !readiness.hasNotificationPermission) {
                                            "Enable Lock-Screen Calls"
                                        } else {
                                            "Allow Exact Alarm"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = subtleDivider)
            }
        }

        // Message Stream — reverseLayout anchors instantaneously to latest message with 144Hz spring placement
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (starredFilterOnly && chatRows.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.StarOutline,
                            contentDescription = null,
                            tint = ext.looksGold.copy(alpha = 0.7f),
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "No starred messages yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Tap any message and hit Star to save favorite moments here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp)
                        .testTag("companion_message_list"),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom)
                ) {
                    if (state.isAriaTyping && !starredFilterOnly) {
                        item(key = "aria_typing_indicator") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(
                                        placementSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    ),
                                horizontalArrangement = Arrangement.Start
                            ) {
                                WhatsAppTypingBubble()
                            }
                        }
                    }

                    items(chatRows, key = { it.key }) { row ->
                        when (row) {
                            is ChatStreamRow.DateDivider -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp)
                                        .animateItem(
                                            placementSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isDark) OledDatePillBg else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f),
                                        border = BorderStroke(1.dp, subtleDivider)
                                    ) {
                                        Text(
                                            text = row.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isDark) Color(0xFFC5CBD6) else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            is ChatStreamRow.MessageRow -> {
                                val msg = row.msg
                                AriaMessageCard(
                                    msg = msg,
                                    timeFmt = timeFmt,
                                    isDarkTheme = isDark,
                                    isFirstInGroup = row.isFirstInGroup,
                                    isLastInGroup = row.isLastInGroup,
                                    isHighlighted = highlightedMessageId == msg.id,
                                    searchQuery = if (searchOpen) searchQuery else "",
                                    onReply = onSetReplyingTo,
                                    onJumpToMessage = ::jumpToMessageById,
                                    onToggleReaction = onToggleReaction,
                                    onTogglePin = onTogglePin,
                                    onToggleStar = onToggleStar,
                                    onRetry = onRetryMessage,
                                    onDelete = onDeleteMessage,
                                    isReadByCompanion = !msg.isUser || msg.timestampMs <= state.lastReadByCompanionMs,
                                    modifier = Modifier
                                        .padding(top = if (row.isFirstInGroup) 4.dp else 0.dp)
                                        .animateItem(
                                            placementSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        )
                                )
                            }
                        }
                    }

                    if (state.hasMoreCompanionMessages && !starredFilterOnly) {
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
                                    color = composerPillBg,
                                    border = BorderStroke(1.dp, subtleDivider),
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
            }

            // Floating Spring "Latest" Jump Pill
            androidx.compose.animation.AnimatedVisibility(
                visible = showJumpToLatest && !starredFilterOnly,
                enter = fadeIn() + scaleIn(
                    initialScale = 0.82f,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                ),
                exit = fadeOut() + scaleOut(targetScale = 0.82f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 12.dp)
            ) {
                Surface(
                    onClick = {
                        uiScope.launch { listState.animateScrollToItem(0) }
                    },
                    shape = CircleShape,
                    color = if (isDark) Color(0xF21A1F29) else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
                    shadowElevation = 4.dp,
                    border = BorderStroke(1.dp, subtleDivider),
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

        // Warm OLED WhatsApp-Telegram Composer with Quoted Reply Bar, Persistent Drafts & Morphing Mic<->Send
        Surface(color = composerBarBg, tonalElevation = 0.dp) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = subtleDivider)

                // Active Quoted Reply Preview Bar
                AnimatedVisibility(
                    visible = state.replyingToMessage != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    val replyTarget = state.replyingToMessage
                    if (replyTarget != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 2.dp)
                                .testTag("composer_reply_bar"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(34.dp)
                                    .clip(CircleShape)
                                    .background(if (replyTarget.isUser) ext.looksGold else ext.companionRose)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Replying to ${if (replyTarget.isUser) "You" else companionName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (replyTarget.isUser) ext.looksGold else ext.companionRose
                                )
                                Text(
                                    text = RichChatTextFormatter.stripMarkdownForPlainText(replyTarget.text),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onSetReplyingTo(null) },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("cancel_reply_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cancel reply",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                AnimatedContent(
                    targetState = isRecordingVoiceNote,
                    transitionSpec = {
                        (fadeIn() + scaleIn(initialScale = 0.96f)) togetherWith
                            (fadeOut() + scaleOut(targetScale = 0.96f))
                    },
                    label = "composer_voice_recorder_morph"
                ) { recording ->
                    if (recording) {
                        // WhatsApp / Telegram Live Audio-Reactive Voice Note Recorder Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("voice_recorder_bar"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = { com.solstice.app.data.ai.UserVoiceRecorder.cancelRecording() },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("cancel_voice_recording_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Cancel voice note",
                                    tint = Color(0xFFFF5C77)
                                )
                            }

                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp),
                                shape = RoundedCornerShape(25.dp),
                                color = composerPillBg,
                                border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.42f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFFF4D6D))
                                    )
                                    Text(
                                        text = "%d:%02d".format(recordingElapsedSec / 60, recordingElapsedSec % 60),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ext.companionRose
                                    )
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(28.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceEvenly
                                    ) {
                                        recordingAmplitudes.forEach { amp ->
                                            val barH = (6f + amp.coerceIn(0.08f, 1f) * 20f).dp
                                            Box(
                                                modifier = Modifier
                                                    .width(3.dp)
                                                    .height(barH)
                                                    .clip(CircleShape)
                                                    .background(ext.companionRose.copy(alpha = 0.88f))
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            com.solstice.app.data.ai.UserVoiceRecorder.cancelRecording()
                                            launchVoiceInput()
                                        },
                                        modifier = Modifier
                                            .size(36.dp)
                                            .testTag("switch_to_dictation_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Subtitles,
                                            contentDescription = "Switch to voice-to-text dictation",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = {
                                    uiScope.launch {
                                        val rec = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            com.solstice.app.data.ai.UserVoiceRecorder.stopAndSaveWav(context)
                                        }
                                        if (rec != null) {
                                            onSendUserVoiceNote(rec.filePath, rec.durationSec)
                                        }
                                    }
                                },
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = ext.companionRose,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .size(50.dp)
                                    .testTag("send_voice_note_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Send voice note to $companionName"
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp),
                                shape = RoundedCornerShape(25.dp),
                                color = composerPillBg,
                                border = BorderStroke(1.dp, subtleDivider)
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
                                            contentDescription = "Send photo to $companionName",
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
                                            contentDescription = "Share document with $companionName",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    TextField(
                                        value = inputText,
                                        onValueChange = onDraftChanged,
                                        placeholder = {
                                            Text(
                                                text = "Message $companionName...",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("aria_message_input"),
                                        maxLines = 5,
                                        colors = TextFieldDefaults.colors(
                                            focusedContainerColor = Color.Transparent,
                                            unfocusedContainerColor = Color.Transparent,
                                            disabledContainerColor = Color.Transparent,
                                            focusedIndicatorColor = Color.Transparent,
                                            unfocusedIndicatorColor = Color.Transparent,
                                            disabledIndicatorColor = Color.Transparent
                                        )
                                    )

                                    if (inputText.isNotBlank()) {
                                        Surface(
                                            shape = CircleShape,
                                            color = ext.looksGold.copy(alpha = 0.14f),
                                            modifier = Modifier
                                                .padding(end = 6.dp)
                                                .testTag("chat_draft_badge")
                                        ) {
                                            Text(
                                                text = "Draft",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ext.looksGold,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // WhatsApp-style Morphing Mic <-> Send Primary Circular Button
                            val hasText = inputText.trim().isNotEmpty()
                            IconButton(
                                onClick = {
                                    if (hasText) {
                                        onSendMessage(inputText.trim())
                                    } else {
                                        val hasMic = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (hasMic) startVoiceNoteOrDictation() else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = if (hasText) ext.companionRose else composerPillBg,
                                    contentColor = if (hasText) Color.White else ext.companionRose
                                ),
                                modifier = Modifier
                                    .size(50.dp)
                                    .testTag(if (hasText) "send_aria_message_button" else "chat_voice_input_button")
                            ) {
                                AnimatedContent(
                                    targetState = hasText,
                                    transitionSpec = {
                                        (fadeIn() + scaleIn(initialScale = 0.78f)) togetherWith
                                            (fadeOut() + scaleOut(targetScale = 0.78f))
                                    },
                                    label = "composer_mic_send_morph"
                                ) { sendMode ->
                                    if (sendMode) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Send,
                                            contentDescription = "Send message"
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Mic,
                                            contentDescription = "Record voice note for $companionName"
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
