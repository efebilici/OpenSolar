package io.github.efebilici.opensolar.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.ui.charts.ChartSpec
import java.text.NumberFormat

@Composable
fun ChartCard(title: String, spec: ChartSpec, modifier: Modifier = Modifier) {
    val locale = LocalConfiguration.current.locales[0]
    val numberFormat = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val format: @Composable (Float) -> String = { value ->
        if (spec.duration) formatDuration(value) else numberFormat.format(value)
    }
    val tooltipValue: @Composable (Float) -> String = { value ->
        when {
            spec.duration -> formatDuration(value)
            spec.percent -> stringResource(R.string.spo2_unit, value.toInt())
            spec.suffix != null -> "${format(value)} ${spec.suffix}"
            else -> format(value)
        }
    }
    val headline = spec.headline?.let { tooltipValue(it) } ?: "—"

    val totalLabel = stringResource(R.string.total)
    val averageLabel = stringResource(R.string.average)
    val minimumLabel = stringResource(R.string.minimum)
    val maximumLabel = stringResource(R.string.maximum)
    val stats = ArrayList<Pair<String, String>>(4)
    spec.total?.let { stats.add(totalLabel to format(it)) }
    spec.average?.let { stats.add(averageLabel to format(it)) }
    spec.minimum?.let { stats.add(minimumLabel to format(it)) }
    spec.maximum?.let { stats.add(maximumLabel to format(it)) }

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
                    tooltipTitle = title,
                    valueFormatter = tooltipValue,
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
