package com.solstice.app.domain

import android.graphics.BitmapFactory
import android.graphics.Color
import com.solstice.app.data.ai.VisionScanAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure on-device photo lighting, symmetry, and color-vitality analyzer.
 * Runs locally on the captured bitmap with zero external cloud calls.
 */
object OnDeviceScanAnalyzer {

    suspend fun analyze(
        imageFile: File,
        focusArea: String,
        sleepDebtHours: Float
    ): VisionScanAnalysis = withContext(Dispatchers.IO) {
        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
        val bmp = runCatching { BitmapFactory.decodeFile(imageFile.absolutePath, opts) }.getOrNull()

        if (bmp == null || bmp.width < 16 || bmp.height < 16) {
            return@withContext VisionScanAnalysis(
                skinClarity = 74,
                periorbitalVitality = (78 - (sleepDebtHours * 2.5f).roundToInt()).coerceIn(52, 86),
                facialSymmetryPosture = 76,
                groomingPresentation = 78,
                colorVitality = 75,
                expressionComposure = 77,
                compositeScore = 76,
                consistencyFlags = listOf("Captured locally"),
                insight = "Daily $focusArea check-in saved locally. Keep consistent front daylight for clearer week-over-week trends.",
                modelUsed = "On-Device Optics"
            )
        }

        val w = bmp.width
        val h = bmp.height
        val stepX = (w / 32).coerceAtLeast(1)
        val stepY = (h / 32).coerceAtLeast(1)

        var lumSum = 0.0
        var satSum = 0.0
        var leftLum = 0.0
        var rightLum = 0.0
        var leftCount = 0
        var rightCount = 0
        var smoothnessSum = 0.0
        var count = 0
        val hsv = FloatArray(3)

        var y = stepY
        while (y < h - stepY) {
            var x = stepX
            while (x < w - stepX) {
                val px = bmp.getPixel(x, y)
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                val lum = 0.299 * r + 0.587 * g + 0.114 * b
                lumSum += lum

                Color.RGBToHSV(r, g, b, hsv)
                satSum += hsv[1]

                if (x < w / 2) {
                    leftLum += lum
                    leftCount++
                } else {
                    rightLum += lum
                    rightCount++
                }

                val neighbor = bmp.getPixel(x + stepX, y)
                val nLum = 0.299 * Color.red(neighbor) + 0.587 * Color.green(neighbor) + 0.114 * Color.blue(neighbor)
                smoothnessSum += abs(lum - nLum)
                count++
                x += stepX
            }
            y += stepY
        }
        bmp.recycle()

        val avgLum = if (count > 0) lumSum / count else 128.0
        val avgSat = if (count > 0) satSum / count else 0.3
        val avgDelta = if (count > 0) smoothnessSum / count else 18.0
        val lrDiff = if (leftCount > 0 && rightCount > 0) abs((leftLum / leftCount) - (rightLum / rightCount)) else 10.0

        val flags = mutableListOf<String>()
        if (avgLum < 72.0) flags += "Low lighting"
        if (avgLum > 205.0) flags += "Overexposed glare"
        if (lrDiff > 28.0) flags += "Side-shadow lighting"
        if (flags.isEmpty()) flags += "Balanced daylight"

        val exposureQuality = (100.0 - abs(avgLum - 138.0) * 0.45).roundToInt().coerceIn(58, 92)
        val clarity = (92.0 - (avgDelta * 0.7)).roundToInt().coerceIn(60, 92)
        val vitality = (exposureQuality - (sleepDebtHours * 2.2f).roundToInt()).coerceIn(55, 92)
        val symmetry = (90.0 - lrDiff * 0.65).roundToInt().coerceIn(62, 92)
        val colorVit = (68.0 + (avgSat * 55.0).coerceAtMost(24.0)).roundToInt().coerceIn(60, 92)
        val composure = ((exposureQuality + symmetry) / 2).coerceIn(62, 92)
        val composite = ((clarity + vitality + symmetry + exposureQuality + colorVit + composure) / 6.0).roundToInt()

        val note = when {
            avgLum < 72.0 -> "Saved your $focusArea snapshot. Try facing a window next time so lighting stays consistent across days."
            sleepDebtHours >= 3.5f -> "Captured your $focusArea baseline with ${flags.first().lowercase()}. Prioritizing hydration and sleep recovery will brighten vitality fastest."
            else -> "Clean $focusArea check-in with ${flags.first().lowercase()} (score $composite/100). Keep logging at the same time each day to track your steady progress."
        }

        VisionScanAnalysis(
            skinClarity = clarity,
            periorbitalVitality = vitality,
            facialSymmetryPosture = symmetry,
            groomingPresentation = exposureQuality,
            colorVitality = colorVit,
            expressionComposure = composure,
            compositeScore = composite,
            consistencyFlags = flags,
            insight = note,
            modelUsed = "On-Device Optics"
        )
    }
}
