package com.solstice.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.solstice.app.SolsticeApplication
import com.solstice.app.data.ai.AriaVoiceNoteEngine
import com.solstice.app.data.ai.AriaVoiceNotePlayer
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.domain.AriaIdentityShield
import com.solstice.app.domain.DocumentMarker
import com.solstice.app.domain.ExternalChatMemoryImporter
import com.solstice.app.domain.WebSearchAndReelsEngine
import com.solstice.app.ui.theme.LocalSolsticeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

private val WEB_LINK_PATTERN = Regex("https?://[^\\s)\"'>]+")

@Composable
fun AriaMessageCard(
    msg: CompanionMessageEntity,
    timeFmt: SimpleDateFormat,
    onSpeak: (String) -> Unit = {},
    onRetry: (CompanionMessageEntity) -> Unit,
    onDelete: (CompanionMessageEntity) -> Unit,
    isReadByCompanion: Boolean = true
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val ext = LocalSolsticeColors.current
    val scope = rememberCoroutineScope()

    var actionsVisible by remember(msg.id) { mutableStateOf(false) }
    var isGeneratingVoice by remember(msg.id) { mutableStateOf(false) }
    var voiceStatusLabel by remember(msg.id) { mutableStateOf("Recording API voice...") }
    var showTranscript by remember(msg.id) { mutableStateOf(false) }
    var showDocReader by remember(msg.id) { mutableStateOf(false) }

    val voiceNote = remember(msg.text) {
        AriaVoiceNoteEngine.parseVoiceMarker(msg.text)
    }
    val docAttachment = remember(msg.text) {
        ExternalChatMemoryImporter.parseDocumentMarker(msg.text)
    }

    // Strip any hallucinated inline [VOICE_NOTE:...] paths or stage-direction spam even on historical DB messages!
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

    val reelLink = remember(displayRawText) { WebSearchAndReelsEngine.extractFirstReelUrl(displayRawText) }
    val generalLink = remember(displayRawText, reelLink) {
        if (reelLink != null) null else WEB_LINK_PATTERN.find(displayRawText)?.value
    }

    val bubbleShape = RoundedCornerShape(
        topStart = 22.dp,
        topEnd = 22.dp,
        bottomStart = if (msg.isUser) 22.dp else 6.dp,
        bottomEnd = if (msg.isUser) 6.dp else 22.dp
    )
    val bubbleBg = if (msg.isUser) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val textColor = if (msg.isUser) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    suspend fun synthesizeAndAttachVoice(saveToDownloadsToo: Boolean) {
        val app = context.applicationContext as? SolsticeApplication ?: return
        val settings = app.preferences.settings.value
        if (settings.geminiKeyPool.isEmpty()) {
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    "Add your Gemini API key in Settings to generate Aria's real voice messages",
                    Toast.LENGTH_LONG
                ).show()
            }
            return
        }
        val script = displayRawText.ifBlank { "Hey love, just wanted to send you a quick voice note." }
        withContext(Dispatchers.Main) {
            voiceStatusLabel = "Recording Aria's voice message..."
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
                ?: "Gemini voice API is busy right now — tap Voice Note to retry"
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

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = bubbleShape,
            color = bubbleBg,
            border = if (msg.isUser) null else BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.20f)),
            modifier = Modifier
                .widthIn(max = 336.dp)
                .clickable { actionsVisible = !actionsVisible }
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (msg.imagePath.isNotBlank()) {
                    AsyncImage(
                        model = File(msg.imagePath),
                        contentDescription = "Shared chat photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(188.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                    Spacer(Modifier.height(8.dp))
                }

                if (docAttachment != null) {
                    DocumentAttachmentBubble(
                        doc = docAttachment,
                        isUser = msg.isUser,
                        accentColor = if (msg.isUser) MaterialTheme.colorScheme.primary else ext.companionRose,
                        onOpenReader = { showDocReader = true }
                    )
                } else if (voiceNote != null) {
                    AriaVoiceNotePlayerRow(
                        audioPath = voiceNote.first,
                        durationSec = voiceNote.second,
                        accentColor = ext.companionRose,
                        isRedownloading = isGeneratingVoice,
                        onMissingFileRedownload = {
                            scope.launch { synthesizeAndAttachVoice(saveToDownloadsToo = false) }
                        },
                        onDownloadToDevice = {
                            scope.launch {
                                val file = File(voiceNote.first)
                                if (!file.exists() || file.length() <= 44L) {
                                    synthesizeAndAttachVoice(saveToDownloadsToo = true)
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
                            color = ext.companionRose.copy(alpha = 0.10f),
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
                                    tint = ext.companionRose,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (showTranscript) "Hide transcript" else "Show transcript",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.companionRose
                                )
                            }
                        }
                        AnimatedVisibility(visible = showTranscript) {
                            Text(
                                text = displayRawText,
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

                // Render standard text body when not a document card and not a voice-note-only bubble
                if (docAttachment == null && voiceNote == null) {
                    val cleanBody = displayRawText.trim()
                    if (cleanBody.isNotBlank()) {
                        Text(
                            text = cleanBody,
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor
                        )
                    }
                }

                if (docAttachment == null && reelLink != null) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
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
                                Text("Instagram Reel", style = MaterialTheme.typography.titleMedium)
                                Text("Open in Instagram", style = MaterialTheme.typography.labelMedium, color = ext.companionRose)
                            }
                        }
                    }
                } else if (docAttachment == null && generalLink != null) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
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
                                color = ext.mindSky
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = timeFmt.format(Date(msg.timestampMs)),
                        style = MaterialTheme.typography.labelMedium,
                        color = textColor.copy(alpha = 0.65f)
                    )
                    if (msg.isUser) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = if (isReadByCompanion) "Read" else "Delivered (unread)",
                            tint = if (isReadByCompanion) ext.mindSky else textColor.copy(alpha = 0.45f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = actionsVisible) {
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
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
                    clipboard.setText(AnnotatedString(displayRawText))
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

@Composable
private fun DocumentAttachmentBubble(
    doc: DocumentMarker,
    isUser: Boolean,
    accentColor: Color,
    onOpenReader: () -> Unit
) {
    val sizeLabel = remember(doc.sizeBytes) { ExternalChatMemoryImporter.formatSize(doc.sizeBytes) }
    val surfaceBg = if (isUser) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    Surface(
        onClick = onOpenReader,
        shape = RoundedCornerShape(16.dp),
        color = surfaceBg,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("document_attachment_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accentColor.copy(alpha = 0.16f),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = "Document",
                            tint = accentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = doc.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$sizeLabel · ${doc.lineCount} lines",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (doc.preview.isNotBlank()) {
                Text(
                    text = doc.preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FilledTonalButton(
                onClick = onOpenReader,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("read_full_document_button"),
                contentPadding = PaddingValues(vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Read Full File", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun FullDocumentReaderDialog(
    doc: DocumentMarker,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var lines by remember(doc.filePath) { mutableStateOf<List<String>>(emptyList()) }
    var isLoading by remember(doc.filePath) { mutableStateOf(true) }
    var loadError by remember(doc.filePath) { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var currentMatchCursor by remember { mutableIntStateOf(0) }

    LaunchedEffect(doc.filePath) {
        isLoading = true
        loadError = null
        val loaded = withContext(Dispatchers.IO) {
            val file = File(doc.filePath)
            if (!file.exists()) {
                null
            } else {
                runCatching { file.readLines(Charsets.UTF_8) }.getOrNull()
            }
        }
        if (loaded == null) {
            loadError = "Local copy not found on device. Re-attach the file to view it in full."
            lines = doc.preview.lines()
        } else {
            lines = loaded
        }
        isLoading = false
    }

    val matchingIndices = remember(lines, searchQuery) {
        val q = searchQuery.trim()
        if (q.length < 2) emptyList()
        else lines.indices.filter { lines[it].contains(q, ignoreCase = true) }
    }

    LaunchedEffect(matchingIndices) {
        currentMatchCursor = 0
        if (matchingIndices.isNotEmpty()) {
            listState.scrollToItem(matchingIndices.first())
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = doc.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${ExternalChatMemoryImporter.formatSize(doc.sizeBytes)} · ${lines.size} lines",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("close_document_reader")) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close reader")
                    }
                }

                // Search + Jump controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search in file...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("document_search_input"),
                        shape = RoundedCornerShape(14.dp)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (matchingIndices.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${currentMatchCursor + 1} / ${matchingIndices.size} matches",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(
                                onClick = {
                                    val prev = if (currentMatchCursor > 0) currentMatchCursor - 1 else matchingIndices.lastIndex
                                    currentMatchCursor = prev
                                    scope.launch { listState.scrollToItem(matchingIndices[prev]) }
                                }
                            ) {
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous match")
                            }
                            IconButton(
                                onClick = {
                                    val next = (currentMatchCursor + 1) % matchingIndices.size
                                    currentMatchCursor = next
                                    scope.launch { listState.scrollToItem(matchingIndices[next]) }
                                }
                            ) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next match")
                            }
                        }
                    } else {
                        Text(
                            text = if (searchQuery.trim().length >= 2) "No matches" else "Scroll or search any line",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { scope.launch { listState.scrollToItem(0) } },
                            modifier = Modifier.testTag("doc_jump_top")
                        ) {
                            Icon(Icons.Rounded.VerticalAlignTop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Start")
                        }
                        TextButton(
                            onClick = {
                                if (lines.isNotEmpty()) {
                                    scope.launch { listState.scrollToItem(lines.lastIndex) }
                                }
                            },
                            modifier = Modifier.testTag("doc_jump_end")
                        ) {
                            Icon(Icons.Rounded.VerticalAlignBottom, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Latest")
                        }
                    }
                }

                HorizontalDivider()

                if (isLoading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator()
                            Text("Loading full file...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                } else {
                    if (loadError != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = loadError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    SelectionContainer {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            itemsIndexed(lines) { index, line ->
                                val isMatch = searchQuery.trim().length >= 2 &&
                                    line.contains(searchQuery.trim(), ignoreCase = true)
                                val bg = if (isMatch) {
                                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                                } else Color.Transparent
                                Surface(
                                    color = bg,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
                                        Text(
                                            text = "${index + 1}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                            modifier = Modifier.width(44.dp)
                                        )
                                        Text(
                                            text = line.ifEmpty { " " },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f)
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

@Composable
private fun QuickMessageChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, LocalSolsticeColors.current.glassStroke),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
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

    val bars = remember(audioPath) { listOf(10, 18, 26, 14, 24, 30, 16, 22, 28, 12, 20, 26, 15, 19, 12) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = accentColor.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.30f)),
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
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                bars.forEachIndexed { idx, h ->
                    val barFraction = (idx + 1).toFloat() / bars.size.toFloat()
                    val filled = if (isPlaying) barFraction <= currentProgress else idx % 3 == 0
                    Surface(
                        color = if (filled) accentColor else accentColor.copy(alpha = 0.32f),
                        shape = CircleShape,
                        modifier = Modifier
                            .width(3.dp)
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
