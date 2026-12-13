package com.solstice.app.domain

import com.solstice.app.data.db.SleepLogEntity
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class FocusMode(
    val label: String,
    val workMinutes: Int,
    val breakMinutes: Int,
    val maxBlocks: Int,
    val guidance: String
) {
    PEAK(
        label = "Peak Flow",
        workMinutes = 50,
        breakMinutes = 10,
        maxBlocks = 3,
        guidance = "Low sleep debt & steady mood. Great window for deep learning and creative synthesis."
    ),
    MODERATE(
        label = "Steady Rhythm",
        workMinutes = 25,
        breakMinutes = 5,
        maxBlocks = 2,
        guidance = "Moderate fatigue. Stick to structured 25/5 Pomodoro sprints with hydration breaks."
    ),
    SURVIVAL(
        label = "Post-All-Nighter Survival",
        workMinutes = 10,
        breakMinutes = 2,
        maxBlocks = 1,
        guidance = "High sleep debt detected. Protect your nervous system: 10-min light review + mandatory 20-min NSDR."
    )
}

data class CircadianSummary(
    val rollingDebt7dHours: Float,
    val rollingDebt14dHours: Float,
    val isHighDebt: Boolean,
    val recentAllNighter: Boolean,
    val caffeineCutoffHour: Int,
    val recommendedFocusMode: FocusMode,
    val sunsetCountdownLabel: String,
    val recoveryGuidance: String
)

object CircadianEngine {

    fun analyze(
        recentLogs: List<SleepLogEntity>,
        latestMoodScore: Int?,
        targetBedHour: Int,
        sunsetHour: Int,
        sunsetMinute: Int,
        now: LocalTime = LocalTime.now()
    ): CircadianSummary {
        val last7 = recentLogs.take(7)
        val last14 = recentLogs.take(14)

        val debt7d = last7.sumOf { max(0.0, 8.0 - it.hoursSlept.toDouble()) }.toFloat()
        val debt14dRaw = last14.mapIndexed { idx, log ->
            val nightly = max(0.0, 8.0 - log.hoursSlept.toDouble())
            val decay = 0.95.pow(idx.toDouble())
            nightly * decay
        }.sum().toFloat()
        val debt14d = min(56f, debt14dRaw)

        val recentAllNighter = recentLogs.take(2).any { it.isAllNighter || it.hoursSlept < 3.5f }
        val caffeineCutoff = ((targetBedHour - 10) + 24) % 24

        val mode = when {
            recentAllNighter || debt7d >= 4.0f -> FocusMode.SURVIVAL
            debt7d >= 2.0f || (latestMoodScore != null && latestMoodScore <= 3) -> FocusMode.MODERATE
            else -> FocusMode.PEAK
        }

        val sunsetTime = LocalTime.of(sunsetHour.coerceIn(0, 23), sunsetMinute.coerceIn(0, 59))
        val minsUntilSunset = ChronoUnit.MINUTES.between(now, sunsetTime)
        val sunsetLabel = when {
            minsUntilSunset in 1..180 -> "Golden Hour in ${minsUntilSunset}m"
            minsUntilSunset in -30..0 -> "Golden Hour Now — step outside for 10m"
            minsUntilSunset > 180 -> "Sunset anchor at %02d:%02d".format(sunsetHour, sunsetMinute)
            else -> "Evening dim-light window (<50 lux)"
        }

        val guidance = when {
            recentAllNighter ->
                "All-nighter recovery active: take a 20m NSDR before 15:30, keep wake anchor within ±60m tomorrow, and skip caffeine after %02d:00.".format(caffeineCutoff)
            debt7d > 10f ->
                "Sleep debt is elevated (%.1fh). Prioritize 10m outdoor sunset light and an early wind-down tonight.".format(debt7d)
            debt7d > 3f ->
                "Gentle recovery day: bank +45m earlier bedtime tonight and catch 10m of golden hour light."
            else ->
                "Circadian rhythm is stabilizing beautifully. Keep your morning + sunset light anchors steady."
        }

        return CircadianSummary(
            rollingDebt7dHours = debt7d,
            rollingDebt14dHours = debt14d,
            isHighDebt = debt7d > 10f,
            recentAllNighter = recentAllNighter,
            caffeineCutoffHour = caffeineCutoff,
            recommendedFocusMode = mode,
            sunsetCountdownLabel = sunsetLabel,
            recoveryGuidance = guidance
        )
    }

    fun formatHoursMinutes(hours: Float): String {
        val totalMins = (hours * 60).toInt().coerceAtLeast(0)
        val h = totalMins / 60
        val m = totalMins % 60
        return "${h}h ${m}m"
    }
}
