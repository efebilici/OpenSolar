package io.github.efebilici.opensolar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efebilici.opensolar.MainViewModel
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.data.WorkoutEntity
import io.github.efebilici.opensolar.data.WorkoutPointEntity
import io.github.efebilici.opensolar.domain.WorkoutType
import io.github.efebilici.opensolar.ui.charts.WorkoutSeries
import io.github.efebilici.opensolar.ui.charts.workoutHeartRateSeries
import io.github.efebilici.opensolar.ui.charts.workoutPaceSeries
import io.github.efebilici.opensolar.ui.charts.workoutSpeedSeries
import io.github.efebilici.opensolar.ui.components.DetailHeader
import io.github.efebilici.opensolar.ui.components.MetricChart
import io.github.efebilici.opensolar.ui.components.SectionTitle
import io.github.efebilici.opensolar.ui.components.formatWorkoutCalories
import io.github.efebilici.opensolar.ui.components.formatWorkoutCount
import io.github.efebilici.opensolar.ui.components.formatWorkoutDistance
import io.github.efebilici.opensolar.ui.components.formatWorkoutDuration
import io.github.efebilici.opensolar.ui.components.formatWorkoutPace
import io.github.efebilici.opensolar.ui.components.formatWorkoutPaceValue
import io.github.efebilici.opensolar.ui.components.formatWorkoutSpeed
import io.github.efebilici.opensolar.ui.components.workoutTypeIcon
import io.github.efebilici.opensolar.ui.components.workoutTypeLabel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val WorkoutHrColor = Color(0xFFFF8A65)
private val WorkoutPaceColor = Color(0xFF2EC4B6)
private val WorkoutSpeedColor = Color(0xFFF2B84B)

@Composable
fun WorkoutDetailScreen(
    vm: MainViewModel,
    startTimeMillis: Long,
    onBack: () -> Unit,
) {
    val workoutFlow = remember(startTimeMillis) { vm.workout(startTimeMillis) }
    val pointsFlow = remember(startTimeMillis) { vm.workoutPoints(startTimeMillis) }
    val workout by workoutFlow.collectAsStateWithLifecycle(initialValue = null)
    val points by pointsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val current = workout
    val type = WorkoutType.fromCode(current?.typeCode)
    val hasExtraMetrics = current?.let { hasExtraWorkoutMetrics(it) } == true

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 12.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            DetailHeader(title = workoutTypeLabel(type), onBack = onBack)
        }
        if (current == null) {
            item {
                WorkoutMissingCard(modifier = Modifier.padding(horizontal = 8.dp))
            }
        } else {
            item {
                WorkoutSummaryCard(
                    workout = current,
                    type = type,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            item {
                WorkoutChartsSection(
                    workout = current,
                    points = points,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            if (hasExtraMetrics) {
                item {
                    WorkoutDetailsSection(
                        workout = current,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkoutSummaryCard(
    workout: WorkoutEntity,
    type: WorkoutType,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val zone = remember { ZoneId.systemDefault() }
    val accent = MaterialTheme.colorScheme.primary
    val start = Instant.ofEpochMilli(workout.startTimeMillis).atZone(zone)
    val end = Instant.ofEpochMilli(workout.endTimeMillis).atZone(zone)
    val dateText = start.format(DateTimeFormatter.ofPattern("d MMMM EEEE", locale))
    val timePattern = DateTimeFormatter.ofPattern("HH:mm", locale)
    val timeRange = if (workout.endTimeMillis > workout.startTimeMillis) {
        stringResource(
            R.string.dash_range,
            start.format(timePattern),
            end.format(timePattern),
        )
    } else {
        start.format(timePattern)
    }
    val paceText = when {
        workout.paceRaw > 0 -> formatWorkoutPace(workout.paceRaw)
        workout.speedRaw > 0 -> formatWorkoutSpeed(workout.speedRaw / 100f, locale)
        else -> null
    }
    val paceLabel = if (workout.paceRaw > 0) {
        stringResource(R.string.workout_pace)
    } else {
        stringResource(R.string.workout_speed)
    }

    val tiles = ArrayList<Pair<String, String>>()
    tiles.add(
        stringResource(R.string.distance) to formatWorkoutDistance(workout.distanceMeters, locale),
    )
    tiles.add(
        stringResource(R.string.calories) to
            formatWorkoutCalories(workout.caloriesMilliKcal, locale),
    )
    if (workout.avgBpm > 0) {
        tiles.add(
            stringResource(R.string.workout_avg_bpm) to
                stringResource(R.string.heart_rate_unit, workout.avgBpm),
        )
    }
    if (workout.steps > 0) {
        tiles.add(
            stringResource(R.string.steps) to formatWorkoutCount(workout.steps, locale),
        )
    }
    if (workout.cadence > 0) {
        tiles.add(
            stringResource(R.string.workout_cadence) to
                stringResource(R.string.workout_per_min, workout.cadence),
        )
    }
    if (paceText != null) {
        tiles.add(paceLabel to paceText)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = workoutTypeIcon(type),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = workoutTypeLabel(type),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "$dateText · $timeRange",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.workout_duration),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatWorkoutDuration(workout.durationSeconds),
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (row in tiles.chunked(2)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for ((label, value) in row) {
                            SummaryTile(
                                label = label,
                                value = value,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (row.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WorkoutChartsSection(
    workout: WorkoutEntity,
    points: List<WorkoutPointEntity>,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val zone = remember { ZoneId.systemDefault() }
    val hrSeries = remember(points, zone, locale) {
        workoutHeartRateSeries(points, zone, locale)
    }
    val paceSeries = remember(points, zone, locale) {
        workoutPaceSeries(points, zone, locale)
    }
    val speedSeries = remember(points, zone, locale) {
        workoutSpeedSeries(points, zone, locale)
    }
    val hasData = hrSeries.values.isNotEmpty() ||
        paceSeries.values.isNotEmpty() ||
        speedSeries.values.isNotEmpty()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionTitle(text = stringResource(R.string.workout_charts))
        if (!hasData) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Text(
                    text = stringResource(R.string.workout_point_data_missing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
        } else {
            if (hrSeries.values.isNotEmpty()) {
                val avgBpm = workout.avgBpm.takeIf { it > 0 }
                    ?: hrSeries.values.average().roundToInt()
                WorkoutChartCard(
                    title = stringResource(R.string.heart_rate),
                    headline = stringResource(R.string.heart_rate_unit, avgBpm),
                    subtitle = stringResource(R.string.samples, hrSeries.values.size),
                    series = hrSeries,
                    color = WorkoutHrColor,
                    valueFormatter = { value ->
                        stringResource(R.string.heart_rate_unit, value.roundToInt())
                    },
                )
            }
            if (paceSeries.values.isNotEmpty()) {
                val avgPace = workout.paceRaw.takeIf { it > 0 }
                    ?: paceSeries.values.average().roundToLong()
                WorkoutChartCard(
                    title = stringResource(R.string.workout_pace),
                    headline = formatWorkoutPace(avgPace),
                    subtitle = stringResource(R.string.samples, paceSeries.values.size),
                    series = paceSeries,
                    color = WorkoutPaceColor,
                    valueFormatter = { value -> formatWorkoutPaceValue(value) },
                )
            }
            if (speedSeries.values.isNotEmpty()) {
                val avgSpeed = workout.speedRaw.takeIf { it > 0 }?.div(100f)
                    ?: speedSeries.values.average().toFloat()
                WorkoutChartCard(
                    title = stringResource(R.string.workout_speed),
                    headline = formatWorkoutSpeed(avgSpeed, locale),
                    subtitle = stringResource(R.string.samples, speedSeries.values.size),
                    series = speedSeries,
                    color = WorkoutSpeedColor,
                    valueFormatter = { value -> formatWorkoutSpeed(value, locale) },
                )
            }
        }
    }
}

@Composable
private fun WorkoutChartCard(
    title: String,
    headline: String,
    subtitle: String,
    series: WorkoutSeries,
    color: Color,
    valueFormatter: @Composable (Float) -> String,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = headline,
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            MetricChart(
                points = series.values,
                labels = series.labels,
                color = color,
                tooltipTitle = title,
                valueFormatter = valueFormatter,
            )
        }
    }
}

@Composable
private fun WorkoutDetailsSection(
    workout: WorkoutEntity,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val rows = ArrayList<Pair<String, String>>()
    if (workout.minBpm > 0) {
        rows.add(
            stringResource(R.string.workout_min_bpm) to
                stringResource(R.string.heart_rate_unit, workout.minBpm),
        )
    }
    if (workout.maxBpm > 0) {
        rows.add(
            stringResource(R.string.workout_max_bpm) to
                stringResource(R.string.heart_rate_unit, workout.maxBpm),
        )
    }
    if (workout.laps > 0) {
        rows.add(
            stringResource(R.string.workout_laps) to
                formatWorkoutCount(workout.laps.toLong(), locale),
        )
    }
    if (workout.warmupDuration > 0) {
        rows.add(
            stringResource(R.string.workout_warmup) to
                formatWorkoutDuration(workout.warmupDuration),
        )
    }
    if (workout.restingDuration > 0) {
        rows.add(
            stringResource(R.string.workout_resting) to
                formatWorkoutDuration(workout.restingDuration),
        )
    }
    if (workout.elevationGain != 0) {
        rows.add(
            stringResource(R.string.workout_elevation_gain) to
                "${formatWorkoutCount(abs(workout.elevationGain).toLong(), locale)} m",
        )
    }
    if (workout.elevationLoss != 0) {
        rows.add(
            stringResource(R.string.workout_elevation_loss) to
                "${formatWorkoutCount(abs(workout.elevationLoss).toLong(), locale)} m",
        )
    }
    if (workout.aerobicTrainingEffect > 0) {
        rows.add(
            stringResource(R.string.workout_aerobic_effect) to
                formatWorkoutCount(workout.aerobicTrainingEffect.toLong(), locale),
        )
    }
    if (workout.anaerobicTrainingEffect > 0) {
        rows.add(
            stringResource(R.string.workout_anaerobic_effect) to
                formatWorkoutCount(workout.anaerobicTrainingEffect.toLong(), locale),
        )
    }
    if (workout.recoveryTime > 0) {
        rows.add(
            stringResource(R.string.workout_recovery_time) to
                formatWorkoutCount(workout.recoveryTime.toLong(), locale),
        )
    }
    if (workout.vo2maxRaw > 0) {
        rows.add(
            stringResource(R.string.workout_vo2max) to
                String.format(locale, "%.2f", workout.vo2maxRaw / 100.0),
        )
    }
    if (workout.poolLength > 0) {
        rows.add(
            stringResource(R.string.workout_pool_length) to
                "${formatWorkoutCount(workout.poolLength.toLong(), locale)} m",
        )
    }
    if (workout.swolf > 0) {
        rows.add(
            stringResource(R.string.workout_swolf) to
                formatWorkoutCount(workout.swolf.toLong(), locale),
        )
    }
    if (workout.actionCount > 0) {
        rows.add(
            stringResource(R.string.workout_actions) to
                formatWorkoutCount(workout.actionCount.toLong(), locale),
        )
    }
    if (workout.strike > 0) {
        rows.add(
            stringResource(R.string.workout_strikes) to
                formatWorkoutCount(workout.strike.toLong(), locale),
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionTitle(text = stringResource(R.string.workout_details))
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                for ((label, value) in rows) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkoutMissingCard(modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Text(
            text = stringResource(R.string.workout_not_found),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
        )
    }
}

private fun hasExtraWorkoutMetrics(workout: WorkoutEntity): Boolean =
    workout.minBpm > 0 ||
        workout.maxBpm > 0 ||
        workout.laps > 0 ||
        workout.warmupDuration > 0 ||
        workout.restingDuration > 0 ||
        workout.elevationGain != 0 ||
        workout.elevationLoss != 0 ||
        workout.aerobicTrainingEffect > 0 ||
        workout.anaerobicTrainingEffect > 0 ||
        workout.recoveryTime > 0 ||
        workout.vo2maxRaw > 0 ||
        workout.poolLength > 0 ||
        workout.swolf > 0 ||
        workout.actionCount > 0 ||
        workout.strike > 0
