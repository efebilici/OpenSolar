package io.github.efebilici.opensolar.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efebilici.opensolar.MainViewModel
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.TodayUiState
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.data.SyncPhase
import io.github.efebilici.opensolar.data.SyncStatus
import io.github.efebilici.opensolar.ui.components.MetricCard
import io.github.efebilici.opensolar.ui.components.SectionTitle
import io.github.efebilici.opensolar.ui.components.StatusPill
import io.github.efebilici.opensolar.ui.components.StepsHeroCard
import io.github.efebilici.opensolar.ui.charts.ChartMetric
import io.github.efebilici.opensolar.ui.theme.SolarAmber
import io.github.efebilici.opensolar.ui.theme.SolarTeal
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
fun TodayScreen(
    vm: MainViewModel,
    onOpenMetric: (ChartMetric) -> Unit,
    onOpenSleep: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val status by vm.status.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val scanResults by vm.scanResults.collectAsStateWithLifecycle()
    val device by vm.device.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()

    val permissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.all { it }) vm.startScan()
    }
    val requestScan = {
        if (vm.hasPermissions()) vm.startScan() else launcher.launch(permissions)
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
        item { TodayHeader() }
        item {
            ConnectionCard(
                status = status,
                sync = sync,
                deviceName = device.name,
                battery = today.battery,
                scanResults = scanResults,
                hasLastDevice = device.address != null,
                onScan = requestScan,
                onStopScan = vm::stopScan,
                onConnect = vm::connect,
                onSync = vm::syncNow,
                onDisconnect = vm::disconnect,
            )
        }
        item {
            StepsHeroCard(
                steps = today.steps,
                goal = today.stepsGoal,
                calories = today.calories,
                distanceMeters = today.distanceMeters,
                onClick = { onOpenMetric(ChartMetric.STEPS) },
            )
        }
        item {
            TodayMetrics(
                today = today,
                onOpenMetric = onOpenMetric,
                onOpenSleep = onOpenSleep,
            )
        }
        item {
            SyncFooter(lastSync = lastSync, sync = sync)
        }
        item {
            Disclaimer()
        }
    }
}

@Composable
private fun TodayHeader() {
    val locale = LocalConfiguration.current.locales[0]
    val zone = remember { ZoneId.systemDefault() }
    val date = remember(locale) {
        LocalDate.now(zone).format(
            DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale),
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = date.replaceFirstChar { it.titlecase(locale) },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        StatusPill(
            text = stringResource(R.string.local_only),
            color = SolarTeal,
        )
    }
}

@Composable
private fun ConnectionCard(
    status: WatchSession.Status,
    sync: SyncStatus,
    deviceName: String?,
    battery: Int?,
    scanResults: List<WatchSession.ScanDevice>,
    hasLastDevice: Boolean,
    onScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnect: (String) -> Unit,
    onSync: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val name = deviceName ?: stringResource(R.string.app_name)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            StatusPill(
                text = when (status.state) {
                    WatchSession.State.READY -> stringResource(R.string.connected)
                    WatchSession.State.SCANNING -> stringResource(R.string.scanning)
                    WatchSession.State.CONNECTING,
                    WatchSession.State.DISCOVERING,
                    -> stringResource(R.string.connecting)
                    WatchSession.State.ERROR -> stringResource(R.string.error)
                    else -> stringResource(R.string.disconnected)
                },
                color = when (status.state) {
                    WatchSession.State.READY -> SolarTeal
                    WatchSession.State.SCANNING,
                    WatchSession.State.CONNECTING,
                    WatchSession.State.DISCOVERING,
                    -> SolarAmber
                    WatchSession.State.ERROR -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(Modifier.height(14.dp))

            when (status.state) {
                WatchSession.State.READY -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = battery?.let { "$it%" } ?: stringResource(R.string.unknown),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(onClick = onDisconnect) {
                            Text(stringResource(R.string.disconnect))
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(
                        onClick = onSync,
                        enabled = !sync.active,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.sync_now))
                    }
                    if (sync.active) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { sync.progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (sync.fullImport) {
                                stringResource(R.string.importing_history)
                            } else {
                                stringResource(syncPhaseText(sync.phase))
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                WatchSession.State.SCANNING -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.scanning),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onStopScan) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                }

                WatchSession.State.CONNECTING,
                WatchSession.State.DISCOVERING,
                -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.connecting),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }

                else -> {
                    Text(
                        text = stringResource(R.string.connect_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.connect_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (status.state == WatchSession.State.ERROR && status.message.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = status.message,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(
                        onClick = onScan,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BluetoothSearching,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.scan_button))
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.watch_busy_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (scanResults.isNotEmpty() && status.state != WatchSession.State.READY) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.scan_hint),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                scanResults.forEach { result ->
                    DeviceRow(result = result, onClick = { onConnect(result.address) })
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(result: WatchSession.ScanDevice, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.name ?: result.address,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = result.address,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "${result.rssi} dBm",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TodayMetrics(
    today: TodayUiState,
    onOpenMetric: (ChartMetric) -> Unit,
    onOpenSleep: () -> Unit,
) {
    val hr = today.heartRate
    val spo2 = today.spo2
    val stress = today.stress
    val sleepMinutes = today.sleepMinutes

    SectionTitle(text = stringResource(R.string.live))
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCard(
            title = stringResource(R.string.heart_rate),
            value = hr?.toString() ?: "—",
            unit = if (hr != null) "bpm" else null,
            icon = Icons.Rounded.Favorite,
            accent = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1f),
            subtitle = when {
                today.heartRateLive -> stringResource(R.string.live)
                hr != null -> stringResource(R.string.latest)
                else -> stringResource(R.string.no_data_yet)
            },
            onClick = { onOpenMetric(ChartMetric.HEART_RATE) },
        )
        MetricCard(
            title = stringResource(R.string.spo2),
            value = spo2?.let { stringResource(R.string.spo2_unit, it) } ?: "—",
            unit = null,
            icon = Icons.Rounded.WaterDrop,
            accent = SolarTeal,
            modifier = Modifier.weight(1f),
            subtitle = if (spo2 != null) {
                stringResource(R.string.latest)
            } else {
                stringResource(R.string.no_data_yet)
            },
            onClick = { onOpenMetric(ChartMetric.SPO2) },
        )
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCard(
            title = stringResource(R.string.sleep),
            value = sleepMinutes?.let {
                stringResource(R.string.sleep_duration, it / 60, it % 60)
            } ?: "—",
            unit = null,
            icon = Icons.Rounded.Bedtime,
            accent = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
            subtitle = if (sleepMinutes != null) {
                stringResource(R.string.latest)
            } else {
                stringResource(R.string.no_data_yet)
            },
            onClick = onOpenSleep,
        )
        MetricCard(
            title = stringResource(R.string.stress),
            value = stress?.toString() ?: "—",
            unit = null,
            icon = Icons.Rounded.Spa,
            accent = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f),
            subtitle = if (stress != null) {
                stringResource(R.string.latest)
            } else {
                stringResource(R.string.no_data_yet)
            },
            onClick = { onOpenMetric(ChartMetric.STRESS) },
        )
    }
}

@Composable
private fun SyncFooter(lastSync: Long?, sync: SyncStatus) {
    val locale = LocalConfiguration.current.locales[0]
    val lastText = if (lastSync == null) {
        stringResource(R.string.never)
    } else {
        Instant.ofEpochMilli(lastSync)
            .atZone(ZoneId.systemDefault())
            .format(
                DateTimeFormatter
                    .ofLocalizedDateTime(FormatStyle.SHORT)
                    .withLocale(locale),
            )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${stringResource(R.string.last_sync)}: $lastText",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (sync.failed) {
            Text(
                text = stringResource(R.string.sync_failed),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun Disclaimer() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Shield,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.not_medical),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun syncPhaseText(phase: SyncPhase): Int = when (phase) {
    SyncPhase.STEPS -> R.string.sync_steps
    SyncPhase.HEART_RATE -> R.string.sync_heart_rate
    SyncPhase.SLEEP -> R.string.sync_sleep
    SyncPhase.STRESS -> R.string.sync_stress
    SyncPhase.SPO2 -> R.string.sync_spo2
    SyncPhase.WORKOUTS -> R.string.sync_workouts
    else -> R.string.syncing
}
