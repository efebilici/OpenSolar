package io.github.efebilici.opensolar.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efebilici.opensolar.BuildConfig
import io.github.efebilici.opensolar.ExportState
import io.github.efebilici.opensolar.MainViewModel
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.data.ThemeMode
import io.github.efebilici.opensolar.ui.components.ChoiceChips
import io.github.efebilici.opensolar.ui.components.SectionTitle
import io.github.efebilici.opensolar.ui.components.StatusPill
import io.github.efebilici.opensolar.ui.theme.SolarTeal

private data class LanguageOption(val tag: String?, val labelRes: Int)

private val LanguageOptions = listOf(
    LanguageOption(null, R.string.language_system),
    LanguageOption("en", R.string.language_english),
    LanguageOption("tr", R.string.language_turkish),
)

@Composable
fun DeviceScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val status by vm.status.collectAsStateWithLifecycle()
    val device by vm.device.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val theme by vm.theme.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()
    val logs by vm.logs.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val exportState by vm.export.collectAsStateWithLifecycle()

    val dateStamp = remember { java.time.LocalDate.now().toString() }
    val jsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(vm::exportJson) }
    val zipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> uri?.let(vm::exportCsv) }

    var showDelete by rememberSaveable { mutableStateOf(false) }
    var showLogs by rememberSaveable { mutableStateOf(false) }

    val currentLanguage = vm.currentLanguageTag()
    val selectedLanguage = LanguageOptions.firstOrNull { option ->
        if (option.tag == null) {
            currentLanguage == null
        } else {
            currentLanguage?.startsWith(option.tag) == true
        }
    } ?: LanguageOptions.first()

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.device_title),
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(
                    text = if (status.state == WatchSession.State.READY) {
                        stringResource(R.string.connected)
                    } else {
                        stringResource(R.string.disconnected)
                    },
                    color = if (status.state == WatchSession.State.READY) {
                        SolarTeal
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }

        item {
            SettingsCard {
                Text(
                    text = device.name ?: stringResource(R.string.unknown),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(12.dp))
                InfoRow(stringResource(R.string.device_address), device.address ?: "—")
                InfoRow(stringResource(R.string.firmware), device.firmware ?: "—")
                InfoRow(
                    stringResource(R.string.battery),
                    today.battery?.let { "$it%" } ?: "—",
                )
                InfoRow(
                    stringResource(R.string.last_sync),
                    lastSync?.let {
                        java.text.DateFormat.getDateTimeInstance(
                            java.text.DateFormat.MEDIUM,
                            java.text.DateFormat.SHORT,
                        ).format(java.util.Date(it))
                    } ?: stringResource(R.string.never),
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = vm::syncNow,
                        enabled = status.state == WatchSession.State.READY && !sync.active,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(text = stringResource(R.string.sync_now))
                    }
                    OutlinedButton(
                        onClick = vm::disconnect,
                        enabled = status.state == WatchSession.State.READY,
                    ) {
                        Text(stringResource(R.string.disconnect))
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = vm::fullSync,
                    enabled = status.state == WatchSession.State.READY && !sync.active,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.import_30_days))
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
                } else if (sync.failed) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.sync_failed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        item {
            SectionTitle(text = stringResource(R.string.language))
            Spacer(Modifier.height(8.dp))
            ChoiceChips(
                options = LanguageOptions,
                selected = selectedLanguage,
                label = { stringResource(it.labelRes) },
                onSelect = { option -> vm.setLanguage(option.tag) },
            )
        }

        item {
            SectionTitle(text = stringResource(R.string.appearance))
            Spacer(Modifier.height(8.dp))
            ChoiceChips(
                options = ThemeMode.entries,
                selected = theme,
                label = {
                    when (it) {
                        ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                        ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                        ThemeMode.DARK -> stringResource(R.string.theme_dark)
                    }
                },
                onSelect = vm::setTheme,
            )
        }

        item {
            SectionTitle(text = stringResource(R.string.data))
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                Text(
                    text = stringResource(R.string.export_data_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.export_data_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            jsonLauncher.launch("opensolar-export-$dateStamp.json")
                        },
                        enabled = exportState != ExportState.WORKING,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.export_json))
                    }
                    OutlinedButton(
                        onClick = {
                            zipLauncher.launch("opensolar-export-$dateStamp.zip")
                        },
                        enabled = exportState != ExportState.WORKING,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.export_csv))
                    }
                }
                when (exportState) {
                    ExportState.WORKING -> {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.exporting),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    ExportState.DONE -> {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.export_saved),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }

                    ExportState.FAILED -> {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.export_failed),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    else -> Unit
                }
            }
        }

        item {
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                    )
                    Text(
                        text = stringResource(R.string.privacy_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.privacy_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { showDelete = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = null,
                    )
                    Text(
                        text = stringResource(R.string.delete_data),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }

        item {
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.about_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.about_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.version_name, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.not_medical),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            OutlinedButton(
                onClick = { showLogs = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.BugReport,
                    contentDescription = null,
                )
                Text(
                    text = stringResource(R.string.debug_log),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(stringResource(R.string.delete_confirm_title)) },
            text = { Text(stringResource(R.string.delete_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteAllData()
                        showDelete = false
                    },
                ) {
                    Text(
                        text = stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showLogs) {
        AlertDialog(
            onDismissRequest = { showLogs = false },
            title = { Text(stringResource(R.string.debug_log)) },
            text = {
                SelectionContainer {
                    Text(
                        text = logs.takeLast(200).joinToString("\n"),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLogs = false }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            content = content,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
