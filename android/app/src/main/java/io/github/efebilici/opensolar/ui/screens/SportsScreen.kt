package io.github.efebilici.opensolar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efebilici.opensolar.MainViewModel
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.data.WorkoutEntity
import io.github.efebilici.opensolar.domain.WorkoutType
import io.github.efebilici.opensolar.ui.components.ChoiceChips
import io.github.efebilici.opensolar.ui.components.formatWorkoutCalories
import io.github.efebilici.opensolar.ui.components.formatWorkoutCount
import io.github.efebilici.opensolar.ui.components.formatWorkoutDistance
import io.github.efebilici.opensolar.ui.components.formatWorkoutDuration
import io.github.efebilici.opensolar.ui.components.workoutTypeIcon
import io.github.efebilici.opensolar.ui.components.workoutTypeLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun SportsScreen(
    vm: MainViewModel,
    onOpenWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val workouts by remember { vm.workouts() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val locale = LocalConfiguration.current.locales[0]
    val zone = remember { ZoneId.systemDefault() }
    var filterName by rememberSaveable { mutableStateOf<String?>(null) }
    val filterType = filterName?.let { name ->
        WorkoutType.entries.firstOrNull { it.name == name }
    }
    val presentTypes = remember(workouts) {
        workouts
            .map { WorkoutType.fromCode(it.typeCode) }
            .distinct()
            .sortedBy { it.ordinal }
    }
    val activeType = filterType?.takeIf { it in presentTypes }
    val filtered = remember(workouts, activeType) {
        if (activeType == null) {
            workouts
        } else {
            workouts.filter { WorkoutType.fromCode(it.typeCode) == activeType }
        }
    }
    val grouped = remember(filtered, zone) {
        filtered
            .sortedByDescending { it.startTimeMillis }
            .groupBy {
                Instant.ofEpochMilli(it.startTimeMillis).atZone(zone).toLocalDate()
            }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(
                text = stringResource(R.string.sports_title),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        if (workouts.isEmpty()) {
            item {
                EmptySportsCard()
            }
        } else {
            item {
                SportsSummaryCard(
                    count = filtered.size,
                    durationSeconds = filtered.sumOf { it.durationSeconds },
                    distanceMeters = filtered.sumOf { it.distanceMeters },
                    caloriesMilliKcal = filtered.sumOf { it.caloriesMilliKcal },
                    locale = locale,
                )
            }
            if (presentTypes.size > 1) {
                item {
                    ChoiceChips(
                        options = listOf<WorkoutType?>(null) + presentTypes,
                        selected = activeType,
                        label = { type ->
                            if (type == null) {
                                stringResource(R.string.sports_filter_all)
                            } else {
                                workoutTypeLabel(type)
                            }
                        },
                        onSelect = { filterName = it?.name },
                    )
                }
            }
            grouped.forEach { (date, dayWorkouts) ->
                item(key = "sports-date-$date") {
                    Text(
                        text = workoutDateHeader(date, zone),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, start = 2.dp),
                    )
                }
                items(dayWorkouts, key = { it.startTimeMillis }) { workout ->
                    WorkoutListCard(
                        workout = workout,
                        locale = locale,
                        zone = zone,
                        onClick = { onOpenWorkout(workout.startTimeMillis) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SportsSummaryCard(
    count: Int,
    durationSeconds: Long,
    distanceMeters: Long,
    caloriesMilliKcal: Long,
    locale: Locale,
) {
    val shape = MaterialTheme.shapes.large
    val accent = MaterialTheme.colorScheme.primary
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        listOf(
                            accent.copy(alpha = 0.18f),
                            MaterialTheme.colorScheme.surface,
                        ),
                    ),
                )
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f),
                    shape = shape,
                )
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.sports_total_workouts),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = stringResource(R.string.workout_total_time),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = formatWorkoutDuration(durationSeconds),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                SummaryStat(
                    label = stringResource(R.string.distance),
                    value = formatWorkoutDistance(distanceMeters, locale),
                )
                SummaryStat(
                    label = stringResource(R.string.calories),
                    value = formatWorkoutCalories(caloriesMilliKcal, locale),
                )
            }
        }
    }
}

@Composable
private fun SummaryStat(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun WorkoutListCard(
    workout: WorkoutEntity,
    locale: Locale,
    zone: ZoneId,
    onClick: () -> Unit,
) {
    val type = WorkoutType.fromCode(workout.typeCode)
    val shape = MaterialTheme.shapes.medium
    val accent = MaterialTheme.colorScheme.primary
    val timePattern = DateTimeFormatter.ofPattern("HH:mm", locale)
    val start = Instant.ofEpochMilli(workout.startTimeMillis).atZone(zone)
    val end = Instant.ofEpochMilli(workout.endTimeMillis).atZone(zone)
    val timeRange = if (workout.endTimeMillis > workout.startTimeMillis) {
        stringResource(
            R.string.dash_range,
            start.format(timePattern),
            end.format(timePattern),
        )
    } else {
        start.format(timePattern)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = workoutTypeIcon(type),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = workoutTypeLabel(type),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = timeRange,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CardStat(
                    label = stringResource(R.string.workout_duration),
                    value = formatWorkoutDuration(workout.durationSeconds),
                    modifier = Modifier.weight(1f),
                )
                CardStat(
                    label = stringResource(R.string.distance),
                    value = formatWorkoutDistance(workout.distanceMeters, locale),
                    modifier = Modifier.weight(1f),
                )
                CardStat(
                    label = stringResource(R.string.calories),
                    value = formatWorkoutCalories(workout.caloriesMilliKcal, locale),
                    modifier = Modifier.weight(1f),
                )
                if (workout.avgBpm > 0) {
                    CardStat(
                        label = stringResource(R.string.workout_avg_bpm),
                        value = stringResource(R.string.heart_rate_unit, workout.avgBpm),
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    CardStat(
                        label = stringResource(R.string.steps),
                        value = formatWorkoutCount(workout.steps, locale),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CardStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptySportsCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.FitnessCenter,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.sports_empty_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.sports_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun workoutDateHeader(date: LocalDate, zone: ZoneId): String {
    val today = LocalDate.now(zone)
    return when (date) {
        today -> stringResource(R.string.workout_today)
        today.minusDays(1) -> stringResource(R.string.workout_yesterday)
        else -> date.format(
            DateTimeFormatter.ofPattern(
                "EEEE, d MMMM",
                LocalConfiguration.current.locales[0],
            ),
        )
    }
}
