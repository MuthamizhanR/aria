package com.solstice.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.domain.WebSearchAndReelsEngine
import com.solstice.app.ui.theme.LocalSolsticeColors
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

    var actionsVisible by remember(msg.id) { mutableStateOf(false) }

    val reelLink = remember(msg.text) { WebSearchAndReelsEngine.extractFirstReelUrl(msg.text) }
    val generalLink = remember(msg.text, reelLink) {
        if (reelLink != null) null else WEB_LINK_PATTERN.find(msg.text)?.value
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

                val voiceNote = remember(msg.text) {
                    com.solstice.app.data.ai.AriaVoiceNoteEngine.parseVoiceMarker(msg.text)
                }
                val displayRawText = voiceNote?.third ?: msg.text

                if (voiceNote != null) {
                    AriaVoiceNotePlayerRow(
                        audioPath = voiceNote.first,
                        durationSec = voiceNote.second,
                        accentColor = ext.companionRose
                    )
                    if (displayRawText.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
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
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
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
                    QuickMessageChip(Icons.Rounded.VolumeUp, "Speak") { onSpeak(msg.text) }
                    QuickMessageChip(Icons.Rounded.Refresh, "Retry") {
                        actionsVisible = false
                        onRetry(msg)
                    }
                }
                QuickMessageChip(Icons.Rounded.ContentCopy, "Copy") {
                    clipboard.setText(AnnotatedString(msg.text))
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
    accentColor: androidx.compose.ui.graphics.Color
) {
    var isPlaying by remember(audioPath) { mutableStateOf(false) }
    var mediaPlayer by remember(audioPath) { mutableStateOf<android.media.MediaPlayer?>(null) }

    androidx.compose.runtime.DisposableEffect(audioPath) {
        onDispose {
            runCatching { mediaPlayer?.stop(); mediaPlayer?.release() }
            mediaPlayer = null
        }
    }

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
                    val file = File(audioPath)
                    if (!file.exists()) return@clickable
                    if (isPlaying) {
                        runCatching { mediaPlayer?.pause() }
                        isPlaying = false
                    } else {
                        runCatching {
                            val mp = mediaPlayer ?: android.media.MediaPlayer().apply {
                                setDataSource(file.absolutePath)
                                prepare()
                                setOnCompletionListener { isPlaying = false }
                            }.also { mediaPlayer = it }
                            mp.start()
                            isPlaying = true
                        }
                    }
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = accentColor,
                modifier = Modifier.size(36.dp)
            ) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.VolumeUp else Icons.Rounded.PlayCircleOutline,
                        contentDescription = if (isPlaying) "Pause voice note" else "Play voice note",
                        tint = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                bars.forEachIndexed { idx, h ->
                    val active = isPlaying || idx % 3 == 0
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(h.dp)
                            .clip(CircleShape)
                            .clickable(enabled = false) {}
                            .let { mod ->
                                mod.then(
                                    Modifier.padding(vertical = 0.dp)
                                )
                            }
                    ) {
                        Surface(
                            color = if (active) accentColor else accentColor.copy(alpha = 0.35f),
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth().height(h.dp)
                        ) {}
                    }
                }
            }
            Text(
                text = "0:%02d".format(durationSec.coerceIn(1, 59)),
                style = MaterialTheme.typography.labelMedium,
                color = accentColor
            )
        }
    }
}

