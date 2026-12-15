package io.github.efebilici.opensolar.ui.charts

import io.github.efebilici.opensolar.data.WorkoutPointEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class WorkoutSeries(
    val values: List<Float>,
    val labels: List<String>,
)

fun workoutHeartRateSeries(
    points: List<WorkoutPointEntity>,
    zone: ZoneId,
    locale: Locale,
    maxPoints: Int = 80,
): WorkoutSeries = series(
    samples = points
        .filter { it.bpm in 1 until 255 }
        .map { it.timeMillis to it.bpm.toFloat() },
    zone = zone,
    locale = locale,
    maxPoints = maxPoints,
)

fun workoutPaceSeries(
    points: List<WorkoutPointEntity>,
    zone: ZoneId,
    locale: Locale,
    maxPoints: Int = 80,
): WorkoutSeries = series(
    samples = points
        .filter { it.pace > 0 }
        .map { it.timeMillis to it.pace.toFloat() },
    zone = zone,
    locale = locale,
    maxPoints = maxPoints,
)

fun workoutSpeedSeries(
    points: List<WorkoutPointEntity>,
    zone: ZoneId,
    locale: Locale,
    maxPoints: Int = 80,
): WorkoutSeries = series(
    samples = points
        .filter { it.speed > 0 }
        .map { it.timeMillis to it.speed / 100f },
    zone = zone,
    locale = locale,
    maxPoints = maxPoints,
)

private fun series(
    samples: List<Pair<Long, Float>>,
    zone: ZoneId,
    locale: Locale,
    maxPoints: Int,
): WorkoutSeries {
    if (samples.isEmpty() || maxPoints <= 0) return WorkoutSeries(emptyList(), emptyList())
    val selected = when {
        samples.size <= maxPoints -> samples
        maxPoints == 1 -> listOf(samples.last())
        else -> (0 until maxPoints).map { index ->
            val position = index.toFloat() * (samples.size - 1) / (maxPoints - 1)
            samples[position.roundToInt().coerceIn(0, samples.lastIndex)]
        }
    }
    val format = DateTimeFormatter.ofPattern("HH:mm:ss", locale)
    return WorkoutSeries(
        values = selected.map { it.second },
        labels = selected.map { (timeMillis, _) ->
            Instant.ofEpochMilli(timeMillis).atZone(zone).format(format)
        },
    )
}
