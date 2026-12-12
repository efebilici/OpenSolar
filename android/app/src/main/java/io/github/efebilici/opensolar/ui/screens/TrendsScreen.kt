package io.github.efebilici.opensolar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efebilici.opensolar.MainViewModel
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.data.HeartRateEntity
import io.github.efebilici.opensolar.data.Spo2Entity
import io.github.efebilici.opensolar.data.SportRecordEntity
import io.github.efebilici.opensolar.data.StressEntity
import io.github.efebilici.opensolar.ui.components.ChoiceChips
import io.github.efebilici.opensolar.ui.components.MetricChart
import io.github.efebilici.opensolar.ui.theme.SolarTeal
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class TrendMetric { STEPS, HEART_RATE, SPO2, STRESS }
private enum class TrendRange { TODAY, WEEK, MONTH }

private data class ChartSpec(
    val points: List<Float>,
    val labels: List<String>,
    val color: Color,
    val bars: Boolean,
    val headline: Float? = null,
    val percent: Boolean = false,
    val suffix: String? = null,
    val total: Float? = null,
    val average: Float? = null,
    val minimum: Float? = null,
    val maximum: Float? = null,
)

@Composable
fun TrendsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    var metric by rememberSaveable { mutableStateOf(TrendMetric.STEPS) }
    var range by rememberSaveable { mutableStateOf(TrendRange.WEEK) }

    val locale = LocalConfiguration.current.locales[0]
    val zone = remember { ZoneId.systemDefault() }
    val from = remember(range) {
        val days = when (range) {
            TrendRange.TODAY -> 0
            TrendRange.WEEK -> 6
            TrendRange.MONTH -> 29
        }
        LocalDate.now(zone)
            .minusDays(days.toLong())
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()
    }

    val sportFlow = remember(from) { vm.sportSince(from) }
    val sport by sportFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val hrFlow = remember(from) { vm.heartRateSince(from) }
    val heartRate by hrFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val stressFlow = remember(from) { vm.stressSince(from) }
    val stress by stressFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val spo2Flow = remember(from) { vm.spo2Since(from) }
    val spo2 by spo2Flow.collectAsStateWithLifecycle(initialValue = emptyList())

    val spec = remember(metric, range, sport, heartRate, stress, spo2, locale) {
        when (metric) {
            TrendMetric.STEPS -> stepsSpec(sport, range, zone, locale)
            TrendMetric.HEART_RATE -> heartRateSpec(heartRate, zone, locale)
            TrendMetric.SPO2 -> spo2Spec(spo2, zone, locale)
            TrendMetric.STRESS -> stressSpec(stress, zone, locale)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 20.dp,
            bottom = 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(
                text = stringResource(R.string.trends_title),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        item {
            ChoiceChips(
                options = TrendRange.entries,
                selected = range,
                label = {
                    when (it) {
                        TrendRange.TODAY -> stringResource(R.string.range_today)
                        TrendRange.WEEK -> stringResource(R.string.range_week)
                        TrendRange.MONTH -> stringResource(R.string.range_month)
                    }
                },
                onSelect = { range = it },
            )
        }
        item {
            ChoiceChips(
                options = TrendMetric.entries,
                selected = metric,
                label = {
                    when (it) {
                        TrendMetric.STEPS -> stringResource(R.string.steps)
                        TrendMetric.HEART_RATE -> stringResource(R.string.heart_rate)
                        TrendMetric.SPO2 -> stringResource(R.string.spo2)
                        TrendMetric.STRESS -> stringResource(R.string.stress)
                    }
                },
                onSelect = { metric = it },
            )
        }
        item {
            ChartCard(
                title = when (metric) {
                    TrendMetric.STEPS -> stringResource(R.string.steps)
                    TrendMetric.HEART_RATE -> stringResource(R.string.heart_rate)
                    TrendMetric.SPO2 -> stringResource(R.string.spo2)
                    TrendMetric.STRESS -> stringResource(R.string.stress)
                },
                spec = spec,
            )
        }
    }
}

@Composable
private fun ChartCard(title: String, spec: ChartSpec) {
    val locale = LocalConfiguration.current.locales[0]
    val numberFormat = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val headline = spec.headline?.let { value ->
        when {
            spec.percent -> stringResource(R.string.spo2_unit, value.toInt())
            spec.suffix != null -> "${numberFormat.format(value)} ${spec.suffix}"
            else -> numberFormat.format(value)
        }
    } ?: "—"
    val stats = buildList {
        spec.total?.let { add(stringResource(R.string.total) to numberFormat.format(it)) }
        spec.average?.let { add(stringResource(R.string.average) to numberFormat.format(it)) }
        spec.minimum?.let { add(stringResource(R.string.minimum) to numberFormat.format(it)) }
        spec.maximum?.let { add(stringResource(R.string.maximum) to numberFormat.format(it)) }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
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
            Spacer(Modifier.height(6.dp))
            Text(
                text = headline,
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(16.dp))
            if (spec.points.size < 2) {
                Spacer(Modifier.height(40.dp))
                Text(
                    text = stringResource(R.string.no_data_yet),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(40.dp))
            } else {
                MetricChart(
                    points = spec.points,
                    labels = spec.labels,
                    color = spec.color,
                    bars = spec.bars,
                )
            }
            if (stats.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    stats.forEach { (label, value) ->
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
                }
            }
        }
    }
}

private fun stepsSpec(
    records: List<SportRecordEntity>,
    range: TrendRange,
    zone: ZoneId,
    locale: Locale,
): ChartSpec {
    val stepRecords = records.filter { it.steps > 0 }
    val total = stepRecords.sumOf { it.steps }.toFloat()
    val color = Color(0xFFF2B84B)
    if (stepRecords.isEmpty()) {
        return ChartSpec(emptyList(), emptyList(), color, true)
    }
    return if (range == TrendRange.TODAY) {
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
        val days = if (range == TrendRange.WEEK) 7 else 30
        val today = LocalDate.now(zone)
        val dates = (0 until days).map { today.minusDays((days - 1 - it).toLong()) }
        val byDate = stepRecords.groupBy {
            Instant.ofEpochSecond(it.timeSeconds).atZone(zone).toLocalDate()
        }
        val pattern = if (range == TrendRange.WEEK) "EEE" else "d MMM"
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

private fun heartRateSpec(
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

private fun spo2Spec(
    records: List<Spo2Entity>,
    zone: ZoneId,
    locale: Locale,
): ChartSpec {
    val samples = records.filter { it.spo2 > 0 }
    if (samples.isEmpty()) {
        return ChartSpec(emptyList(), emptyList(), SolarTeal, false)
    }
    val downsampled = samples.downsample(80)
    val values = downsampled.map { it.spo2.toFloat() }
    return ChartSpec(
        points = values,
        labels = downsampled.map { timeLabel(it.timeSeconds, zone, locale) },
        color = SolarTeal,
        bars = false,
        headline = values.last(),
        percent = true,
        average = values.average().toFloat(),
        minimum = values.min(),
        maximum = values.max(),
    )
}

private fun stressSpec(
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

private fun timeLabel(seconds: Long, zone: ZoneId, locale: Locale): String =
    Instant.ofEpochSecond(seconds)
        .atZone(zone)
        .format(DateTimeFormatter.ofPattern("d MMM HH:mm", locale))

private fun <T> List<T>.downsample(max: Int): List<T> {
    if (size <= max) return this
    val step = size.toFloat() / max
    return (0 until max).map { this[(it * step).toInt().coerceAtMost(lastIndex)] }
}
