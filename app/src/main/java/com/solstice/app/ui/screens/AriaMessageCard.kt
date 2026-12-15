package com.solstice.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.solstice.app.SolsticeApplication
import com.solstice.app.data.ai.AriaVoiceNoteEngine
import com.solstice.app.data.ai.AriaVoiceNotePlayer
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.domain.AriaIdentityShield
import com.solstice.app.domain.WebSearchAndReelsEngine
import com.solstice.app.domain.ExternalChatMemoryImporter
import com.solstice.app.ui.components.RichChatTextFormatter
import com.solstice.app.ui.theme.LocalSolsticeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.roundToInt

private val WEB_LINK_PATTERN = Regex("https?://[^\\s)\"'>]+")
private val QUICK_REACTIONS = listOf("❤️", "😂", "😮", "😢", "🔥", "👍")

// Warm OLED Dark WhatsApp-Telegram hybrid bubble colors
private val OledIncomingBubble = Color(0xFF171B22)
private val OledIncomingText = Color(0xFFF3F5F8)
private val OledOutgoingBubble = Color(0xFF3A1E2E)
private val OledOutgoingText = Color(0xFFFFF4F7)
private val OledQuoteContainer = Color(0xFF0E1117)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AriaMessageCard(
    msg: CompanionMessageEntity,
    timeFmt: SimpleDateFormat,
    isDarkTheme: Boolean = true,
    isFirstInGroup: Boolean = true,
    isLastInGroup: Boolean = true,
    isHighlighted: Boolean = false,
    searchQuery: String = "",
    onSpeak: (String) -> Unit = {},
    onReply: (CompanionMessageEntity) -> Unit = {},
    onJumpToMessage: (Long) -> Unit = {},
    onToggleReaction: (CompanionMessageEntity, String) -> Unit = { _, _ -> },
    onTogglePin: (CompanionMessageEntity) -> Unit = {},
    onToggleStar: (CompanionMessageEntity) -> Unit = {},
    onRetry: (CompanionMessageEntity) -> Unit,
    onDelete: (CompanionMessageEntity) -> Unit,
    isReadByCompanion: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val ext = LocalSolsticeColors.current
    val scope = rememberCoroutineScope()

    var actionsVisible by remember(msg.id) { mutableStateOf(false) }
    var isGeneratingVoice by remember(msg.id) { mutableStateOf(false) }
    var voiceStatusLabel by remember(msg.id) { mutableStateOf("Recording voice note...") }
    var showTranscript by remember(msg.id) { mutableStateOf(false) }
    var showDocReader by remember(msg.id) { mutableStateOf(false) }
    var showPhotoLightbox by remember(msg.id) { mutableStateOf(false) }

    // Swipe-to-reply elastic drag state (144Hz spring physics)
    val swipeOffsetX = remember(msg.id) { Animatable(0f) }
    val maxSwipePx = remember(density) { with(density) { 64.dp.toPx() } }
    val triggerSwipePx = remember(density) { with(density) { 42.dp.toPx() } }
    var hapticTriggeredThisDrag by remember(msg.id) { mutableStateOf(false) }

    val voiceNote = remember(msg.text) {
        AriaVoiceNoteEngine.parseVoiceMarker(msg.text)
    }
    val docAttachment = remember(msg.text) {
        ExternalChatMemoryImporter.parseDocumentMarker(msg.text)
    }

    val displayRawText = remember(msg.text, voiceNote, docAttachment, msg.isUser) {
        val base = when {
            voiceNote != null -> voiceNote.third
            docAttachment != null -> docAttachment.preview
            else -> msg.text
        }
        val noMarkers = AriaVoiceNoteEngine.stripAnyInlineVoiceMarkers(base)
        if (msg.isUser) {
            noMarkers
        } else {
            AriaIdentityShield.sanitizeOutboundReply(
                rawReply = noMarkers,
                userMessage = "",
                userName = "",
                personaMode = com.solstice.app.domain.CompanionPersonaMode.UNCONDITIONAL_PARTNER,
                fallbackGenerator = { noMarkers }
            )
        }
    }

    val reactions = remember(msg.reactionsCsv) {
        msg.reactionsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }

    val reelLink = remember(displayRawText) { WebSearchAndReelsEngine.extractFirstReelUrl(displayRawText) }
    val generalLink = remember(displayRawText, reelLink) {
        if (reelLink != null) null else WEB_LINK_PATTERN.find(displayRawText)?.value
    }

    // Telegram/WhatsApp grouped bubble geometry
    val bubbleShape = RoundedCornerShape(
        topStart = if (!msg.isUser && !isFirstInGroup) 7.dp else 20.dp,
        topEnd = if (msg.isUser && !isFirstInGroup) 7.dp else 20.dp,
        bottomStart = if (!msg.isUser) 6.dp else 20.dp,
        bottomEnd = if (msg.isUser) 6.dp else 20.dp
    )

    val bubbleBg = when {
        isDarkTheme && msg.isUser -> OledOutgoingBubble
        isDarkTheme && !msg.isUser -> OledIncomingBubble
        msg.isUser -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val textColor = when {
        isDarkTheme && msg.isUser -> OledOutgoingText
        isDarkTheme && !msg.isUser -> OledIncomingText
        msg.isUser -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val bubbleBorder = when {
        isHighlighted -> BorderStroke(1.8.dp, ext.looksGold)
        isDarkTheme && msg.isUser -> BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.24f))
        isDarkTheme && !msg.isUser -> BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
        !msg.isUser -> BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.20f))
        else -> null
    }

    val codeBgColor = if (isDarkTheme) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.07f)
    val highlightBgColor = ext.looksGold.copy(alpha = 0.42f)
    val richBody = remember(displayRawText, searchQuery, isDarkTheme) {
        RichChatTextFormatter.parseRichChatAnnotatedString(
            rawText = displayRawText.trim(),
            codeBackground = codeBgColor,
            codeTextColor = textColor,
            highlightQuery = searchQuery,
            highlightBackground = highlightBgColor,
            highlightTextColor = if (isDarkTheme) Color(0xFF0B0D11) else Color.Black
        )
    }

    suspend fun synthesizeAndAttachVoice(saveToDownloadsToo: Boolean) {
        val app = context.applicationContext as? SolsticeApplication ?: return
        val settings = app.preferences.settings.value
        if (settings.geminiKeyPool.isEmpty()) {
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    "Add your Gemini API key in Settings to generate real voice messages",
                    Toast.LENGTH_LONG
                ).show()
            }
            return
        }
        val script = RichChatTextFormatter.stripMarkdownForPlainText(displayRawText)
            .ifBlank { "Hey love, just wanted to send you a quick voice note." }
        withContext(Dispatchers.Main) {
            voiceStatusLabel = "Recording voice message..."
            isGeneratingVoice = true
        }
        val lifeSnap = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(context, settings)
        val localTime = java.time.Instant.now()
            .atZone(com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(lifeSnap.companionTimeZoneId))
            .toLocalTime()
        val prosody = com.solstice.app.domain.VoiceProsodyDirector.buildProsodyPlan(
            companionLocalTime = localTime,
            dominantEmotion = lifeSnap.dominantEmotion,
            messageText = script
        )
        val vn = AriaVoiceNoteEngine.generateVoiceNote(
            context = context,
            apiKeys = settings.geminiKeyPool,
            spokenScript = script,
            voiceName = settings.activeCompanionVoiceName,
            prosodyInstruction = prosody.voiceNoteInstruction,
            preferredModelId = settings.geminiLiveModel,
            userName = settings.userName,
            onStatusUpdate = { status ->
                scope.launch(Dispatchers.Main) { voiceStatusLabel = status }
            }
        )
        withContext(Dispatchers.Main) { isGeneratingVoice = false }
        if (vn != null) {
            val updatedText = AriaVoiceNoteEngine.formatVoiceMessageText(
                filePath = vn.filePath,
                durationSec = vn.durationSec,
                caption = displayRawText
            )
            withContext(Dispatchers.IO) {
                app.database.dao().insertCompanionMessage(msg.copy(text = updatedText))
            }
            AriaVoiceNotePlayer.togglePlay(vn.filePath, context)
            if (saveToDownloadsToo) {
                val saved = AriaVoiceNoteEngine.exportToDownloads(context, vn.filePath)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        if (saved != null) "Saved to Downloads: $saved" else "Voice note ready",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        } else {
            val reason = AriaVoiceNoteEngine.lastApiFailureReason
                ?: "Couldn't record voice note right now — tap Voice Note to retry"
            withContext(Dispatchers.Main) {
                Toast.makeText(context, reason, Toast.LENGTH_LONG).show()
            }
        }
    }

    if (showDocReader && docAttachment != null) {
        FullDocumentReaderDialog(
            doc = docAttachment,
            onDismiss = { showDocReader = false }
        )
    }

    if (showPhotoLightbox && msg.imagePath.isNotBlank()) {
        FullScreenPhotoLightboxDialog(
            imagePath = msg.imagePath,
            caption = displayRawText.takeIf { it.isNotBlank() && !it.equals("Shared a photo", ignoreCase = true) },
            onDismiss = { showPhotoLightbox = false }
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(msg.id) {
                detectHorizontalDragGestures(
                    onDragStart = { hapticTriggeredThisDrag = false },
                    onHorizontalDrag = { _, dragAmount ->
                        val next = (swipeOffsetX.value + dragAmount * 0.65f).coerceIn(0f, maxSwipePx)
                        if (next >= triggerSwipePx && !hapticTriggeredThisDrag) {
                            hapticTriggeredThisDrag = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        scope.launch { swipeOffsetX.snapTo(next) }
                    },
                    onDragEnd = {
                        val shouldReply = swipeOffsetX.value >= triggerSwipePx
                        scope.launch {
                            swipeOffsetX.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                )
                            )
                        }
                        if (shouldReply) onReply(msg)
                    },
                    onDragCancel = {
                        scope.launch {
                            swipeOffsetX.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                )
                            )
                        }
                    }
                )
            }
    ) {
        // Revealed swipe-to-reply indicator icon
        val swipeFraction = (swipeOffsetX.value / triggerSwipePx).coerceIn(0f, 1f)
        if (swipeFraction > 0.06f) {
            Surface(
                shape = CircleShape,
                color = ext.companionRose.copy(alpha = 0.22f * swipeFraction),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .size(34.dp)
                    .scale(0.65f + 0.35f * swipeFraction)
                    .alpha(swipeFraction)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = "Swipe to reply",
                        tint = ext.companionRose,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(swipeOffsetX.value.roundToInt(), 0) },
            horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start
        ) {
            Surface(
                shape = bubbleShape,
                color = bubbleBg,
                border = bubbleBorder,
                shadowElevation = if (isDarkTheme) 0.dp else 1.dp,
                modifier = Modifier
                    .widthIn(min = 84.dp, max = 334.dp)
                    .clip(bubbleShape)
                    .combinedClickable(
                        onClick = { actionsVisible = !actionsVisible },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            actionsVisible = true
                        },
                        onDoubleClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleReaction(msg, "❤️")
                        }
                    )
                    .testTag("chat_message_bubble_${msg.id}")
            ) {
                Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                    // Quoted Reply Block inside bubble (WhatsApp / Telegram style)
                    if (msg.replyPreviewText.isNotBlank()) {
                        val quoteAccent = if (msg.isUser) ext.looksGold else ext.companionRose
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isDarkTheme) OledQuoteContainer.copy(alpha = 0.62f)
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = msg.replyToId > 0L) {
                                    if (msg.replyToId > 0L) onJumpToMessage(msg.replyToId)
                                }
                                .testTag("quoted_reply_preview_${msg.id}")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(38.dp)
                                        .background(quoteAccent)
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = msg.replySenderName.ifBlank { "Reply" },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = quoteAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = RichChatTextFormatter.stripMarkdownForPlainText(msg.replyPreviewText),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = textColor.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    if (msg.imagePath.isNotBlank()) {
                        AsyncImage(
                            model = File(msg.imagePath),
                            contentDescription = "Shared chat photo — tap to expand",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(188.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { showPhotoLightbox = true }
                                .testTag("chat_photo_thumb_${msg.id}")
                        )
                        Spacer(Modifier.height(7.dp))
                    }

                    if (docAttachment != null) {
                        DocumentAttachmentBubble(
                            doc = docAttachment,
                            isUser = msg.isUser,
                            accentColor = if (msg.isUser) ext.looksGold else ext.companionRose,
                            onOpenReader = { showDocReader = true }
                        )
                    } else if (voiceNote != null) {
                        val voiceAccent = if (msg.isUser) ext.looksGold else ext.companionRose
                        AriaVoiceNotePlayerRow(
                            audioPath = voiceNote.first,
                            durationSec = voiceNote.second,
                            accentColor = voiceAccent,
                            isRedownloading = isGeneratingVoice,
                            onMissingFileRedownload = {
                                if (msg.isUser) {
                                    Toast.makeText(context, "Voice recording file no longer exists on device", Toast.LENGTH_SHORT).show()
                                } else {
                                    scope.launch { synthesizeAndAttachVoice(saveToDownloadsToo = false) }
                                }
                            },
                            onDownloadToDevice = {
                                scope.launch {
                                    val file = File(voiceNote.first)
                                    if (!file.exists() || file.length() <= 44L) {
                                        if (msg.isUser) {
                                            Toast.makeText(context, "Voice recording file missing", Toast.LENGTH_SHORT).show()
                                        } else {
                                            synthesizeAndAttachVoice(saveToDownloadsToo = true)
                                        }
                                    } else {
                                        val saved = AriaVoiceNoteEngine.exportToDownloads(context, voiceNote.first)
                                        Toast.makeText(
                                            context,
                                            if (saved != null) "Saved to Downloads: $saved" else "Failed to save voice note",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        )
                        if (displayRawText.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Surface(
                                onClick = { showTranscript = !showTranscript },
                                shape = CircleShape,
                                color = voiceAccent.copy(alpha = 0.14f),
                                modifier = Modifier.testTag("voice_transcript_toggle")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Subtitles,
                                        contentDescription = "Toggle transcript",
                                        tint = voiceAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (showTranscript) "Hide transcript" else "Show transcript",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = voiceAccent
                                    )
                                }
                            }
                            AnimatedVisibility(visible = showTranscript) {
                                Text(
                                    text = richBody,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = textColor.copy(alpha = 0.90f),
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                    } else if (isGeneratingVoice) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = ext.companionRose
                            )
                            Text(
                                text = voiceStatusLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.companionRose
                            )
                        }
                    }

                    // Crisp rich-formatted text body (zero raw *asterisks*)
                    if (docAttachment == null && voiceNote == null && richBody.text.isNotBlank()) {
                        Text(
                            text = richBody,
                            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                            color = textColor
                        )
                    }

                    if (docAttachment == null && reelLink != null) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isDarkTheme) OledQuoteContainer else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(reelLink))) }
                                }
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.PlayCircleOutline, "Watch Reel", tint = ext.companionRose, modifier = Modifier.size(26.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Instagram Reel", style = MaterialTheme.typography.titleSmall, color = textColor)
                                    Text("Open in Instagram", style = MaterialTheme.typography.labelMedium, color = ext.companionRose)
                                }
                            }
                        }
                    } else if (docAttachment == null && generalLink != null) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isDarkTheme) OledQuoteContainer else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, ext.mindSky.copy(alpha = 0.4f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(generalLink))) }
                                }
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.OpenInNew, "Open link", tint = ext.mindSky, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = generalLink.removePrefix("https://").removePrefix("http://").take(42),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ext.mindSky,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(3.dp))
                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (msg.isPinned) {
                            Icon(
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = "Pinned message",
                                tint = ext.companionRose.copy(alpha = 0.85f),
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        if (msg.isStarred) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = "Starred message",
                                tint = ext.looksGold,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = timeFmt.format(Date(msg.timestampMs)),
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor.copy(alpha = 0.58f)
                        )
                        if (msg.isUser) {
                            Icon(
                                imageVector = Icons.Rounded.DoneAll,
                                contentDescription = if (isReadByCompanion) "Read" else "Delivered",
                                tint = if (isReadByCompanion) ext.mindSky else textColor.copy(alpha = 0.42f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            // Attached Emoji Reactions tucked cleanly beneath the bubble
            if (reactions.isNotEmpty()) {
                Row(
                    modifier = Modifier.padding(top = 2.dp, start = 6.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    reactions.forEach { emoji ->
                        Surface(
                            onClick = { onToggleReaction(msg, emoji) },
                            shape = CircleShape,
                            color = if (isDarkTheme) Color(0xFF1D222B) else MaterialTheme.colorScheme.surfaceContainerHighest,
                            border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.35f)),
                            modifier = Modifier.testTag("reaction_badge_${msg.id}_$emoji")
                        ) {
                            Text(
                                text = emoji,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            // WhatsApp/Telegram floating reaction pill + quick action bar on tap / long-press
            AnimatedVisibility(
                visible = actionsVisible,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.padding(top = 5.dp),
                    horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    // Quick Emoji Reaction Pill
                    Surface(
                        shape = CircleShape,
                        color = if (isDarkTheme) Color(0xFF1A1F28) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = if (isDarkTheme) 0.10f else 0.0f)),
                        shadowElevation = 3.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            QUICK_REACTIONS.forEach { emoji ->
                                val active = emoji in reactions
                                Surface(
                                    onClick = {
                                        onToggleReaction(msg, emoji)
                                        actionsVisible = false
                                    },
                                    shape = CircleShape,
                                    color = if (active) ext.companionRose.copy(alpha = 0.24f) else Color.Transparent,
                                    modifier = Modifier.testTag("react_pick_${msg.id}_$emoji")
                                ) {
                                    Text(
                                        text = emoji,
                                        fontSize = 18.sp,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Action Chips Row (horizontally scrollable so nothing ever clips on narrow phones)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QuickMessageChip(Icons.AutoMirrored.Rounded.Reply, "Reply") {
                            actionsVisible = false
                            onReply(msg)
                        }
                        QuickMessageChip(
                            icon = Icons.Rounded.PushPin,
                            label = if (msg.isPinned) "Unpin" else "Pin"
                        ) {
                            actionsVisible = false
                            onTogglePin(msg)
                        }
                        QuickMessageChip(
                            icon = if (msg.isStarred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            label = if (msg.isStarred) "Unstar" else "Star"
                        ) {
                            actionsVisible = false
                            onToggleStar(msg)
                        }
                        if (!msg.isUser) {
                            if (voiceNote == null) {
                                QuickMessageChip(Icons.Rounded.GraphicEq, "Voice Note") {
                                    actionsVisible = false
                                    scope.launch { synthesizeAndAttachVoice(saveToDownloadsToo = false) }
                                }
                            } else {
                                QuickMessageChip(Icons.Rounded.Download, "Save Audio") {
                                    actionsVisible = false
                                    scope.launch {
                                        val saved = AriaVoiceNoteEngine.exportToDownloads(context, voiceNote.first)
                                        Toast.makeText(
                                            context,
                                            if (saved != null) "Saved to Downloads: $saved" else "Regenerating voice...",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        if (saved == null) synthesizeAndAttachVoice(saveToDownloadsToo = true)
                                    }
                                }
                            }
                            QuickMessageChip(Icons.Rounded.Refresh, "Retry") {
                                actionsVisible = false
                                onRetry(msg)
                            }
                        }
                        if (docAttachment != null) {
                            QuickMessageChip(Icons.Rounded.Description, "Read File") {
                                actionsVisible = false
                                showDocReader = true
                            }
                        }
                        QuickMessageChip(Icons.Rounded.ContentCopy, "Copy") {
                            clipboard.setText(AnnotatedString(RichChatTextFormatter.stripMarkdownForPlainText(displayRawText)))
                            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                            actionsVisible = false
                        }
                        QuickMessageChip(Icons.Rounded.DeleteOutline, "Delete") {
                            actionsVisible = false
                            onDelete(msg)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickMessageChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, LocalSolsticeColors.current.glassStroke),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AriaVoiceNotePlayerRow(
    audioPath: String,
    durationSec: Int,
    accentColor: Color,
    isRedownloading: Boolean,
    onMissingFileRedownload: () -> Unit,
    onDownloadToDevice: () -> Unit
) {
    val context = LocalContext.current
    val activePlayingPath by AriaVoiceNotePlayer.playingPath.collectAsStateWithLifecycle()
    val liveProgress by AriaVoiceNotePlayer.progress.collectAsStateWithLifecycle()
    val isPlaying = activePlayingPath == audioPath
    val currentProgress = if (isPlaying) liveProgress else 0f

    val bars = remember(audioPath) {
        val rng = kotlin.random.Random(audioPath.hashCode())
        List(20) { idx ->
            val centerBias = 1f - (kotlin.math.abs(idx - 9.5f) / 11f) * 0.42f
            ((8 + rng.nextInt(22)) * centerBias).roundToInt().coerceIn(7, 30)
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.32f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    if (isRedownloading) return@clickable
                    val file = File(audioPath)
                    if (!file.exists() || file.length() <= 44L) {
                        onMissingFileRedownload()
                    } else {
                        AriaVoiceNotePlayer.togglePlay(audioPath, context)
                    }
                }
                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = accentColor,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isRedownloading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause voice note" else "Play voice note",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                bars.forEachIndexed { idx, h ->
                    val barFraction = (idx + 1).toFloat() / bars.size.toFloat()
                    val filled = if (isPlaying) barFraction <= currentProgress else idx % 3 == 0
                    Surface(
                        color = if (filled) accentColor else accentColor.copy(alpha = 0.32f),
                        shape = CircleShape,
                        modifier = Modifier
                            .width(2.5.dp)
                            .height(h.dp)
                    ) {}
                }
            }
            val displaySec = if (isPlaying) {
                (durationSec * (1f - currentProgress)).toInt().coerceAtLeast(0)
            } else {
                durationSec
            }
            Text(
                text = "%d:%02d".format(displaySec / 60, displaySec % 60),
                style = MaterialTheme.typography.labelMedium,
                color = accentColor
            )
            IconButton(
                onClick = onDownloadToDevice,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "Save voice note to Downloads",
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun FullScreenPhotoLightboxDialog(
    imagePath: String,
    caption: String?,
    onDismiss: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF507090D))
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        offset = if (nextScale > 1.02f) {
                            Offset(
                                x = (offset.x + pan.x).coerceIn(-600f, 600f),
                                y = (offset.y + pan.y).coerceIn(-800f, 800f)
                            )
                        } else {
                            Offset.Zero
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.15f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                }
                .testTag("photo_lightbox_dialog")
        ) {
            AsyncImage(
                model = File(imagePath),
                contentDescription = "Full-screen chat photo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )

            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = Color(0xB3151922),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 42.dp, end = 16.dp)
                    .size(48.dp)
                    .testTag("close_photo_lightbox_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close photo viewer",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            if (!caption.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xCC12151C),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 28.dp)
                ) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFF3F5F8),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
