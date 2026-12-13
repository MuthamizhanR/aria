package com.solstice.app.ui.components

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import com.solstice.app.R
import com.solstice.app.data.prefs.AriaAvatar
import com.solstice.app.ui.theme.LocalSolsticeColors
import kotlin.math.cos
import kotlin.math.sin

fun avatarDrawableRes(avatar: AriaAvatar): Int = when (avatar) {
    AriaAvatar.REAL_ARIA -> R.drawable.avatar_aria_real
    AriaAvatar.LUNA_REAL -> R.drawable.avatar_luna_real
    AriaAvatar.SUNSET_FAE -> R.drawable.avatar_aria_sunset
    AriaAvatar.STARLIGHT_MUSE -> R.drawable.avatar_aria_starlight
    AriaAvatar.WOODLAND_SPIRIT -> R.drawable.avatar_aria_woodland
    AriaAvatar.SCULTA_3D -> R.drawable.avatar_aria_sculta_3d
}

@Composable
fun AriaAvatarPortrait(
    avatar: AriaAvatar,
    size: Dp = 68.dp,
    animateLiveGif: Boolean = true,
    isPulsing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ext = LocalSolsticeColors.current
    val gifLoader = remember(context) {
        ImageLoader.Builder(context)
            .components {
                if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory())
                else add(GifDecoder.Factory())
            }
            .build()
    }
    val transition = rememberInfiniteTransition(label = "ariaHalo")
    val pulse by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "haloScale"
    )

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        if (isPulsing) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(
                            ext.looksGold.copy(alpha = 0.55f),
                            ext.companionRose.copy(alpha = 0.25f),
                            Color.Transparent
                        )
                    ),
                    radius = (this.size.minDimension / 2f) * pulse
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(ext.looksGold.copy(alpha = 0.42f), ext.companionRose.copy(alpha = 0.22f))
                    )
                )
                .border(
                    width = 2.dp,
                    brush = Brush.linearGradient(listOf(ext.looksGold, ext.companionRose)),
                    shape = CircleShape
                )
                .padding(2.dp)
        ) {
            val liveGifRes = when {
                avatar == AriaAvatar.REAL_ARIA && animateLiveGif -> R.drawable.avatar_aria_live
                avatar == AriaAvatar.LUNA_REAL && animateLiveGif -> R.drawable.avatar_luna_live
                else -> null
            }
            if (liveGifRes != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(liveGifRes)
                        .crossfade(true)
                        .build(),
                    imageLoader = gifLoader,
                    contentDescription = "${avatar.displayName} live animated portrait",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .clip(CircleShape)
                )
            } else {
                Image(
                    painter = painterResource(id = avatarDrawableRes(avatar)),
                    contentDescription = "${avatar.displayName} portrait",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .clip(CircleShape)
                )
            }
        }
    }
}

/**
 * Interactive 3D-turntable stage backed by the bundled Sculta `.glb` asset metadata.
 * Drag horizontally/vertically to orbit Aria's 3D Guardian sculpt with animated golden fireflies.
 */
@Composable
fun Sculta3DViewerCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val ext = LocalSolsticeColors.current
    var dragYaw by remember { mutableFloatStateOf(0f) }
    var dragPitch by remember { mutableFloatStateOf(0f) }

    val glbMeta = remember(context) {
        runCatching {
            context.assets.open("sculta/aria_fairytale_guardian.glb").use { stream ->
                val header = ByteArray(12)
                val read = stream.read(header)
                val totalBytes = stream.available() + read
                val magic = if (read >= 4) String(header, 0, 4) else "glTF"
                val version = if (read >= 8) {
                    (header[4].toInt() and 0xFF) or ((header[5].toInt() and 0xFF) shl 8)
                } else 2
                "$magic v$version · ${totalBytes / 1024} KB PBR Mesh"
            }
        }.getOrElse { "glTF v2 · Sculta PBR Mesh" }
    }

    val orbitTransition = rememberInfiniteTransition(label = "scultaOrbit")
    val orbitAngle by orbitTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.283185f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "fireflyAngle"
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, ext.looksGold.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.ViewInAr, contentDescription = "3D Orbit", tint = ext.looksGold, modifier = Modifier.size(18.dp))
                    Text("Sculta 3D Guardian Stage", style = MaterialTheme.typography.titleMedium)
                }
                Text(glbMeta, style = MaterialTheme.typography.labelMedium, color = ext.looksGold)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.radialGradient(
                            listOf(
                                ext.twilightGradientStart,
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            )
                        )
                    )
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            dragYaw = (dragYaw + dragAmount.x * 0.35f).coerceIn(-38f, 38f)
                            dragPitch = (dragPitch - dragAmount.y * 0.25f).coerceIn(-22f, 22f)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                // Orbiting golden firefly orbs matching the .sculta specification
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val rx = size.width * 0.34f
                    val ry = size.height * 0.16f
                    for (i in 0 until 5) {
                        val theta = orbitAngle + i * (6.283185f / 5f)
                        val x = cx + cos(theta) * rx
                        val y = cy + sin(theta) * ry - size.height * 0.08f
                        val depthAlpha = (0.35f + 0.55f * ((sin(theta) + 1f) / 2f)).coerceIn(0.2f, 0.95f)
                        drawCircle(
                            color = ext.looksGold.copy(alpha = depthAlpha),
                            radius = 5.dp.toPx() * (0.7f + 0.4f * depthAlpha),
                            center = Offset(x, y)
                        )
                    }
                }

                Image(
                    painter = painterResource(id = R.drawable.avatar_aria_sculta_3d),
                    contentDescription = "Interactive 3D Guardian Avatar",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(176.dp)
                        .graphicsLayer {
                            rotationY = dragYaw + sin(orbitAngle) * 8f
                            rotationX = dragPitch
                            cameraDistance = 12f * density
                        }
                )

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                ) {
                    Text(
                        text = "Drag to orbit 3D sculpt",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

/**
 * Smooth 60fps WhatsApp-style bouncing 3-dot typing indicator bubble.
 */
@Composable
fun WhatsAppTypingBubble(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "waTyping")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 6.283185f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Restart),
        label = "typingPhase"
    )
    val dotColor = LocalSolsticeColors.current.companionRose

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 6.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, LocalSolsticeColors.current.glassStroke)
    ) {
        Canvas(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .size(width = 38.dp, height = 14.dp)
        ) {
            val cy = size.height / 2f
            for (i in 0..2) {
                val x = 6.dp.toPx() + i * 13.dp.toPx()
                val offset = sin(phase - i * 0.9f) * 3.5.dp.toPx()
                val alpha = (0.45f + 0.55f * ((sin(phase - i * 0.9f) + 1f) / 2f)).coerceIn(0.3f, 1f)
                drawCircle(
                    color = dotColor.copy(alpha = alpha),
                    radius = 3.5.dp.toPx(),
                    center = Offset(x, cy + offset)
                )
            }
        }
    }
}

@Composable
fun PillarSummaryCard(
    title: String,
    primaryStat: String,
    subtitle: String,
    accentColor: Color,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.30f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = CircleShape,
                    color = accentColor.copy(alpha = 0.16f)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accentColor,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(18.dp)
                    )
                }
                Text(
                    text = primaryStat,
                    style = MaterialTheme.typography.titleMedium,
                    color = accentColor,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
}

@Composable
fun MetricScoreBar(
    label: String,
    score: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "$score / 100",
                style = MaterialTheme.typography.labelLarge,
                color = accentColor
            )
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { (score / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape),
            color = accentColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
        )
    }
}

@Composable
fun EvolutionTrendChart(
    title: String,
    points: List<Pair<String, Float>>,
    lineColor: Color,
    unitSuffix: String = "",
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val valueStyle = MaterialTheme.typography.labelMedium.copy(
        color = lineColor,
        fontWeight = FontWeight.Bold
    )
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val linePath = remember { Path() }
    val stroke = remember { Stroke(width = 5f, cap = StrokeCap.Round) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, LocalSolsticeColors.current.glassStroke)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(10.dp))

            if (points.size < 2) {
                Text(
                    text = "Log at least 2 daily scans or sleep nights to plot your personal evolution curve.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val maxVal = points.maxOf { it.second }.coerceAtLeast(10f)
                val minVal = 0f

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(165.dp)
                ) {
                    val leftPad = 56f
                    val rightPad = 24f
                    val topPad = 26f
                    val bottomPad = 32f
                    val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                    val ticks = listOf(minVal, (maxVal + minVal) / 2f, maxVal)
                    ticks.forEach { tick ->
                        val frac = if (maxVal > minVal) (tick - minVal) / (maxVal - minVal) else 0f
                        val y = topPad + chartH * (1f - frac)
                        drawLine(
                            color = gridColor,
                            start = Offset(leftPad, y),
                            end = Offset(size.width - rightPad, y),
                            strokeWidth = 1.5f
                        )
                        val tickText = "${tick.toInt()}$unitSuffix"
                        val measured = textMeasurer.measure(tickText, labelStyle)
                        drawText(
                            textLayoutResult = measured,
                            topLeft = Offset(4f, y - measured.size.height / 2f)
                        )
                    }

                    linePath.reset()
                    val stepX = chartW / (points.size - 1)
                    val coords = points.mapIndexed { idx, (_, v) ->
                        val frac = ((v - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
                        Offset(leftPad + idx * stepX, topPad + chartH * (1f - frac))
                    }

                    coords.forEachIndexed { idx, pt ->
                        if (idx == 0) linePath.moveTo(pt.x, pt.y) else linePath.lineTo(pt.x, pt.y)
                    }
                    drawPath(path = linePath, color = lineColor, style = stroke)

                    coords.forEachIndexed { idx, pt ->
                        drawCircle(color = lineColor, radius = 8f, center = pt)
                        val valLabel = "${points[idx].second.toInt()}$unitSuffix"
                        val valMeasured = textMeasurer.measure(valLabel, valueStyle)
                        drawText(
                            textLayoutResult = valMeasured,
                            topLeft = Offset(
                                (pt.x - valMeasured.size.width / 2f).coerceIn(leftPad, size.width - valMeasured.size.width),
                                (pt.y - valMeasured.size.height - 8f).coerceAtLeast(0f)
                            )
                        )
                        val xMeasured = textMeasurer.measure(points[idx].first, labelStyle)
                        drawText(
                            textLayoutResult = xMeasured,
                            topLeft = Offset(
                                (pt.x - xMeasured.size.width / 2f).coerceIn(leftPad, size.width - xMeasured.size.width),
                                size.height - xMeasured.size.height
                            )
                        )
                    }
                }
            }
        }
    }
}
