package io.github.efebilici.opensolar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efebilici.opensolar.MainViewModel
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.ui.charts.ChartMetric
import io.github.efebilici.opensolar.ui.charts.ChartRange
import io.github.efebilici.opensolar.ui.charts.heartRateSpec
import io.github.efebilici.opensolar.ui.charts.sleepSpec
import io.github.efebilici.opensolar.ui.charts.spo2Spec
import io.github.efebilici.opensolar.ui.charts.startMillis
import io.github.efebilici.opensolar.ui.charts.stepsSpec
import io.github.efebilici.opensolar.ui.charts.stressSpec
import io.github.efebilici.opensolar.ui.components.ChartCard
import io.github.efebilici.opensolar.ui.components.ChoiceChips
import java.time.ZoneId

@Composable
fun TrendsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    var metric by rememberSaveable { mutableStateOf(ChartMetric.STEPS) }
    var range by rememberSaveable { mutableStateOf(ChartRange.WEEK) }

    val locale = LocalConfiguration.current.locales[0]
    val zone = remember { ZoneId.systemDefault() }
    val from = remember(range) { range.startMillis(zone) }

    val sport by remember(from) { vm.sportSince(from) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val heartRate by remember(from) { vm.heartRateSince(from) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val stress by remember(from) { vm.stressSince(from) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val spo2 by remember(from) { vm.spo2Since(from) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val sleep by remember(from) { vm.sleepSince(from) }
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val spec = remember(metric, range, sport, heartRate, stress, spo2, sleep, locale) {
        when (metric) {
            ChartMetric.STEPS -> stepsSpec(sport, range, zone, locale)
            ChartMetric.HEART_RATE -> heartRateSpec(heartRate, zone, locale)
            ChartMetric.SPO2 -> spo2Spec(spo2, zone, locale)
            ChartMetric.SLEEP -> sleepSpec(sleep, range, zone, locale)
            ChartMetric.STRESS -> stressSpec(stress, zone, locale)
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
                options = ChartRange.entries,
                selected = range,
                label = {
                    when (it) {
                        ChartRange.TODAY -> stringResource(R.string.range_today)
                        ChartRange.WEEK -> stringResource(R.string.range_week)
                        ChartRange.MONTH -> stringResource(R.string.range_month)
                    }
                },
                onSelect = { range = it },
            )
        }
        item {
            ChoiceChips(
                options = ChartMetric.entries,
                selected = metric,
                label = {
                    when (it) {
                        ChartMetric.STEPS -> stringResource(R.string.steps)
                        ChartMetric.HEART_RATE -> stringResource(R.string.heart_rate)
                        ChartMetric.SPO2 -> stringResource(R.string.spo2)
                        ChartMetric.SLEEP -> stringResource(R.string.sleep)
                        ChartMetric.STRESS -> stringResource(R.string.stress)
                    }
                },
                onSelect = { metric = it },
            )
        }
        item {
            ChartCard(
                title = when (metric) {
                    ChartMetric.STEPS -> stringResource(R.string.steps)
                    ChartMetric.HEART_RATE -> stringResource(R.string.heart_rate)
                    ChartMetric.SPO2 -> stringResource(R.string.spo2)
                    ChartMetric.SLEEP -> stringResource(R.string.sleep)
                    ChartMetric.STRESS -> stringResource(R.string.stress)
                },
                spec = spec,
            )
        }
    }
}
