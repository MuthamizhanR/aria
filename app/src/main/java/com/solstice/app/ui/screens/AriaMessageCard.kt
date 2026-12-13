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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.solstice.app.SolsticeApplication
import com.solstice.app.data.ai.AriaVoiceNoteEngine
import com.solstice.app.data.ai.AriaVoiceNotePlayer
import com.solstice.app.data.db.CompanionMessageEntity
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
    onSpeak: (String) -> Unit,
    onRetry: (CompanionMessageEntity) -> Unit,
    onDelete: (CompanionMessageEntity) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val ext = LocalSolsticeColors.current
    val scope = rememberCoroutineScope()

    var actionsVisible by remember(msg.id) { mutableStateOf(false) }
    var isGeneratingVoice by remember(msg.id) { mutableStateOf(false) }

    val voiceNote = remember(msg.text) {
        AriaVoiceNoteEngine.parseVoiceMarker(msg.text)
    }
    val displayRawText = voiceNote?.third ?: msg.text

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
                Toast.makeText(context, "Add your Gemini API key in Settings for voice notes", Toast.LENGTH_SHORT).show()
            }
            return
        }
        val script = displayRawText.ifBlank { "Hey love, just wanted to send you a quick voice note." }
        withContext(Dispatchers.Main) { isGeneratingVoice = true }
        val vn = AriaVoiceNoteEngine.generateVoiceNote(
            context = context,
            apiKeys = settings.geminiKeyPool,
            spokenScript = script,
            voiceName = settings.ariaVoiceName.ifBlank { "Leda" }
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
            AriaVoiceNotePlayer.togglePlay(vn.filePath)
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
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "Could not generate voice note right now — try again in a moment", Toast.LENGTH_SHORT).show()
            }
        }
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

                if (voiceNote != null) {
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
                            text = "Recording voice note...",
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.companionRose
                        )
                    }
                }

                val parsedParts = remember(displayRawText) {
                    val exprRegex = Regex("\\*([^*\\n]+)\\*")
                    val expressions = exprRegex.findAll(displayRawText).map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.toList()
                    val spoken = displayRawText.replace(exprRegex, "").replace(Regex("\\n{3,}"), "\n\n").trim()
                    expressions to spoken
                }
                val (expressions, spokenText) = parsedParts
                if (expressions.isNotEmpty() && !msg.isUser) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ext.companionRose.copy(alpha = 0.12f),
                        modifier = Modifier.padding(bottom = if (spokenText.isNotBlank()) 6.dp else 0.dp)
                    ) {
                        Text(
                            text = expressions.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                            color = ext.companionRose,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                if (spokenText.isNotBlank() || (msg.isUser && voiceNote == null)) {
                    Text(
                        text = if (msg.isUser) displayRawText else spokenText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor
                    )
                }

                if (reelLink != null) {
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
                } else if (generalLink != null) {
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
                        Icon(Icons.Rounded.DoneAll, "Delivered", tint = ext.mindSky, modifier = Modifier.size(14.dp))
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
                                    if (saved != null) "Saved to Downloads: $saved" else "Redownloading voice...",
                                    Toast.LENGTH_SHORT
                                ).show()
                                if (saved == null) synthesizeAndAttachVoice(saveToDownloadsToo = true)
                            }
                        }
                    }
                    QuickMessageChip(Icons.Rounded.VolumeUp, "Speak") { onSpeak(displayRawText) }
                    QuickMessageChip(Icons.Rounded.Refresh, "Retry") {
                        actionsVisible = false
                        onRetry(msg)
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
                        AriaVoiceNotePlayer.togglePlay(audioPath)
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
                modifier = Modifier.size(32.dp)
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
