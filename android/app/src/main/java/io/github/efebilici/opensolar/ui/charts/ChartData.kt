package io.github.efebilici.opensolar.ui.charts

import androidx.compose.ui.graphics.Color
import io.github.efebilici.opensolar.data.HeartRateEntity
import io.github.efebilici.opensolar.data.SleepRecordEntity
import io.github.efebilici.opensolar.data.Spo2Entity
import io.github.efebilici.opensolar.data.SportRecordEntity
import io.github.efebilici.opensolar.data.StressEntity
import io.github.efebilici.opensolar.domain.aggregateSleep
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ChartMetric { STEPS, HEART_RATE, SPO2, SLEEP, STRESS }

enum class ChartRange { TODAY, WEEK, MONTH }

data class ChartSpec(
    val points: List<Float>,
    val labels: List<String>,
    val color: Color,
    val bars: Boolean,
    val headline: Float? = null,
    val percent: Boolean = false,
    val suffix: String? = null,
    val duration: Boolean = false,
    val total: Float? = null,
    val average: Float? = null,
    val minimum: Float? = null,
    val maximum: Float? = null,
)

fun ChartRange.startMillis(zone: ZoneId): Long {
    val days = when (this) {
        ChartRange.TODAY -> 0
        ChartRange.WEEK -> 6
        ChartRange.MONTH -> 29
    }
    return LocalDate.now(zone)
        .minusDays(days.toLong())
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()
}

fun stepsSpec(
    records: List<SportRecordEntity>,
    range: ChartRange,
    zone: ZoneId,
    locale: Locale,
): ChartSpec {
    val stepRecords = records.filter { it.steps > 0 }
    val total = stepRecords.sumOf { it.steps }.toFloat()
    val color = Color(0xFFF2B84B)
    if (stepRecords.isEmpty()) {
        return ChartSpec(emptyList(), emptyList(), color, true)
    }
    return if (range == ChartRange.TODAY) {
        val endHour = LocalTime.now(zone).hour
        val hours = (0..endHour).toList()
        val byHour = stepRecords.groupBy {
            Instant.ofEpochSecond(it.timeSeconds).atZone(zone).hour
        }
        ChartSpec(
            points = hours.map { hour ->
                (byHour[hour]?.sumOf { it.steps } ?: 0L).toFloat()
            },
            labels = hours.map { "%02d:00".format(it) },
            color = color,
            bars = true,
            headline = total,
            total = total,
        )
    } else {
        val days = if (range == ChartRange.WEEK) 7 else 30
        val today = LocalDate.now(zone)
        val dates = (0 until days).map { today.minusDays((days - 1 - it).toLong()) }
        val byDate = stepRecords.groupBy {
            Instant.ofEpochSecond(it.timeSeconds).atZone(zone).toLocalDate()
        }
        val pattern = if (range == ChartRange.WEEK) "EEE" else "d MMM"
        ChartSpec(
            points = dates.map { date ->
                (byDate[date]?.sumOf { it.steps } ?: 0L).toFloat()
            },
            labels = dates.map { it.format(DateTimeFormatter.ofPattern(pattern, locale)) },
            color = color,
            bars = true,
            headline = total,
            total = total,
            average = total / days,
        )
    }
}

fun heartRateSpec(
    records: List<HeartRateEntity>,
    zone: ZoneId,
    locale: Locale,
): ChartSpec {
    val samples = records.filter { it.bpm > 0 }
    if (samples.isEmpty()) {
        return ChartSpec(emptyList(), emptyList(), Color(0xFFFF8A65), false)
    }
    val downsampled = samples.downsample(80)
    val values = downsampled.map { it.bpm.toFloat() }
    return ChartSpec(
        points = values,
        labels = downsampled.map { timeLabel(it.timeSeconds, zone, locale) },
        color = Color(0xFFFF8A65),
        bars = false,
        headline = values.last(),
        suffix = "bpm",
        average = values.average().toFloat(),
        minimum = values.min(),
        maximum = values.max(),
    )
}

fun spo2Spec(
    records: List<Spo2Entity>,
    zone: ZoneId,
    locale: Locale,
): ChartSpec {
    val samples = records.filter { it.spo2 > 0 }
    if (samples.isEmpty()) {
        return ChartSpec(emptyList(), emptyList(), Color(0xFF2EC4B6), false)
    }
    val downsampled = samples.downsample(80)
    val values = downsampled.map { it.spo2.toFloat() }
    return ChartSpec(
        points = values,
        labels = downsampled.map { timeLabel(it.timeSeconds, zone, locale) },
        color = Color(0xFF2EC4B6),
        bars = false,
        headline = values.last(),
        percent = true,
        average = values.average().toFloat(),
        minimum = values.min(),
        maximum = values.max(),
    )
}

fun stressSpec(
    records: List<StressEntity>,
    zone: ZoneId,
    locale: Locale,
): ChartSpec {
    val samples = records.filter { it.stress >= 0 }
    if (samples.isEmpty()) {
        return ChartSpec(emptyList(), emptyList(), Color(0xFF8B7CF6), false)
    }
    val downsampled = samples.downsample(80)
    val values = downsampled.map { it.stress.toFloat() }
    return ChartSpec(
        points = values,
        labels = downsampled.map { timeLabel(it.timeSeconds, zone, locale) },
        color = Color(0xFF8B7CF6),
        bars = false,
        headline = values.last(),
        average = values.average().toFloat(),
        minimum = values.min(),
        maximum = values.max(),
    )
}

fun sleepSpec(
    records: List<SleepRecordEntity>,
    range: ChartRange,
    zone: ZoneId,
    locale: Locale,
): ChartSpec {
    val color = Color(0xFF8B7CF6)
    val sessions = aggregateSleep(records).filter { it.asleepSeconds > 0 }
    if (sessions.isEmpty()) {
        return ChartSpec(emptyList(), emptyList(), color, true, duration = true)
    }
    val days = when (range) {
        ChartRange.TODAY -> 1
        ChartRange.WEEK -> 7
        ChartRange.MONTH -> 30
    }
    val today = LocalDate.now(zone)
    val dates = (0 until days).map { today.minusDays((days - 1 - it).toLong()) }
    val minutesByDate = sessions.groupBy {
        Instant.ofEpochSecond(it.endSeconds).atZone(zone).toLocalDate()
    }.mapValues { (_, daySessions) ->
        daySessions.sumOf { it.asleepSeconds } / 60f
    }
    val latestMinutes = sessions.maxByOrNull { it.endSeconds }?.asleepSeconds?.div(60f) ?: 0f
    val total = minutesByDate.values.sum()
    val pattern = when (range) {
        ChartRange.TODAY -> "HH:mm"
        ChartRange.WEEK -> "EEE"
        ChartRange.MONTH -> "d MMM"
    }
    return ChartSpec(
        points = dates.map { minutesByDate[it] ?: 0f },
        labels = dates.map { it.format(DateTimeFormatter.ofPattern(pattern, locale)) },
        color = color,
        bars = true,
        headline = latestMinutes,
        duration = true,
        total = total,
        average = if (days > 0) total / days else null,
    )
}

private fun timeLabel(seconds: Long, zone: ZoneId, locale: Locale): String =
    Instant.ofEpochSecond(seconds)
        .atZone(zone)
        .format(DateTimeFormatter.ofPattern("d MMM HH:mm", locale))

private fun <T> List<T>.downsample(max: Int): List<T> {
    if (size <= max) return this
    val step = size.toFloat() / max
    return (0 until max).map { this[(it * step).toInt().coerceAtMost(lastIndex)] }
}
