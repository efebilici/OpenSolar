package io.github.efebilici.opensolar.ui.screens

import android.Manifest
import android.os.Build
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efebilici.opensolar.BuildConfig
import io.github.efebilici.opensolar.ExportState
import io.github.efebilici.opensolar.MainViewModel
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.companion.LauncherApp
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
    val companionSettings by vm.companionSettings.collectAsStateWithLifecycle()
    val companionState by vm.companionState.collectAsStateWithLifecycle()
    val callSetup by vm.callSetup.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.refreshCompanionState()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        vm.setBackgroundEnabled(true)
        vm.refreshCompanionState()
    }
    val callPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        vm.refreshCallRelay()
        if (result[Manifest.permission.READ_PHONE_STATE] == true) {
            vm.setCallsEnabled(true)
        }
        vm.refreshCompanionState()
    }

    val dateStamp = remember { java.time.LocalDate.now().toString() }
    val jsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(vm::exportJson) }
    val zipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> uri?.let(vm::exportCsv) }

    var showDelete by rememberSaveable { mutableStateOf(false) }
    var showLogs by rememberSaveable { mutableStateOf(false) }
    var showAppPicker by rememberSaveable { mutableStateOf(false) }
    var showCallSetupConfirm by rememberSaveable { mutableStateOf(false) }
    var callSetupEnable by rememberSaveable { mutableStateOf(true) }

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
            SectionTitle(text = stringResource(R.string.companion_title))
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                ToggleRow(
                    title = stringResource(R.string.background_connection),
                    body = stringResource(R.string.background_connection_body),
                    checked = companionSettings.backgroundEnabled,
                    onCheckedChange = { enabled ->
                        if (
                            enabled &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !companionState.notificationPermission
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            vm.setBackgroundEnabled(enabled)
                        }
                    },
                    enabled = device.address != null,
                )
                if (device.address == null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.background_connection_requires_watch),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (
                    companionSettings.backgroundEnabled &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !companionState.notificationPermission
                ) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.permission_notifications_missing),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.companion_miui_hint),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SettingsCard {
                ToggleRow(
                    title = stringResource(R.string.notifications_title),
                    body = stringResource(R.string.notifications_body),
                    checked = companionSettings.notificationsEnabled,
                    onCheckedChange = vm::setNotificationsEnabled,
                )
                if (!companionSettings.backgroundEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.notifications_need_background),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                PermissionRow(
                    label = stringResource(R.string.notifications_access),
                    granted = companionState.notificationAccess,
                    actionLabel = stringResource(R.string.notifications_open_settings),
                    onAction = vm::openNotificationAccess,
                )
                if (!companionState.notificationAccess) {
                    Text(
                        text = stringResource(R.string.notification_access_required),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        R.string.notifications_allowlist,
                    ) + ": " + stringResource(
                        R.string.allowed_apps_count,
                        companionSettings.allowedPackages.size,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { showAppPicker = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.notifications_choose_apps))
                }
                if (companionSettings.allowedPackages.isEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.notifications_allowlist_empty),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                ToggleRow(
                    title = stringResource(R.string.otp_filter),
                    body = stringResource(R.string.otp_filter_body),
                    checked = companionSettings.otpFilter,
                    onCheckedChange = vm::setOtpFilter,
                )
            }
        }

        item {
            SettingsCard {
                ToggleRow(
                    title = stringResource(R.string.calls_title),
                    body = stringResource(R.string.calls_body),
                    checked = companionSettings.callsEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !companionState.phonePermission) {
                            callPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.READ_PHONE_STATE,
                                    Manifest.permission.ANSWER_PHONE_CALLS,
                                ),
                            )
                        } else {
                            vm.setCallsEnabled(enabled)
                        }
                    },
                )
                if (!companionSettings.backgroundEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.calls_need_background),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                PermissionRow(
                    label = stringResource(R.string.phone_permission_label),
                    granted = companionState.phonePermission,
                    actionLabel = stringResource(R.string.calls_grant_permission),
                    onAction = {
                        callPermissionLauncher.launch(arrayOf(Manifest.permission.READ_PHONE_STATE))
                    },
                )
                if (companionSettings.callsEnabled && !companionState.answerPermission) {
                    PermissionRow(
                        label = stringResource(R.string.answer_permission_label),
                        granted = false,
                        actionLabel = stringResource(R.string.calls_grant_permission),
                        onAction = {
                            callPermissionLauncher.launch(
                                arrayOf(Manifest.permission.ANSWER_PHONE_CALLS),
                            )
                        },
                    )
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.watch_call_mode_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(
                            if (companionSettings.watchCallMode) {
                                R.string.watch_call_mode_on
                            } else {
                                R.string.watch_call_mode_off
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (companionSettings.watchCallMode) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (companionSettings.watchCallMode) {
                    Text(
                        text = stringResource(R.string.watch_call_pair_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(
                            if (companionState.watchBonded) {
                                R.string.watch_call_bonded
                            } else {
                                R.string.watch_call_not_bonded
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = vm::openBluetoothSettings,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.watch_call_open_settings))
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            callSetupEnable = false
                            showCallSetupConfirm = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.watch_call_disable_button))
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            callSetupEnable = true
                            showCallSetupConfirm = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.watch_call_setup_button))
                    }
                }
                if (callSetup.working) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.watch_call_write_working),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (callSetup.lastResult == false) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.watch_call_write_failed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.calls_reject_note),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SettingsCard {
                ToggleRow(
                    title = stringResource(R.string.music_title),
                    body = stringResource(R.string.music_body),
                    checked = companionSettings.musicEnabled,
                    onCheckedChange = vm::setMusicEnabled,
                )
                if (!companionSettings.backgroundEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.music_need_background),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!companionState.notificationAccess) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.notification_access_required),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            SettingsCard {
                Text(
                    text = stringResource(R.string.protocol_tests_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.protocol_tests_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                val connected = status.state == WatchSession.State.READY
                OutlinedButton(
                    onClick = vm::readWatchSettings,
                    enabled = connected,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.test_read_settings))
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = vm::readWorkoutHistory,
                    enabled = connected,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.test_read_workouts))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.test_read_workouts_note),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = vm::sendTestNotification,
                    enabled = connected,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.test_notification))
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = vm::sendTestCall,
                    enabled = connected,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.test_call))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.test_call_note),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = vm::sendTestMusic,
                        enabled = connected,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.test_music))
                    }
                    OutlinedButton(
                        onClick = vm::clearMusicDisplay,
                        enabled = connected,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.test_clear_music))
                    }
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

    if (showAppPicker) {
        AppPickerDialog(
            apps = companionState.installedApps,
            allowed = companionSettings.allowedPackages,
            onToggle = vm::setAppAllowed,
            onDismiss = { showAppPicker = false },
        )
    }

    if (showCallSetupConfirm) {
        AlertDialog(
            onDismissRequest = { showCallSetupConfirm = false },
            title = {
                Text(
                    stringResource(
                        if (callSetupEnable) {
                            R.string.watch_call_setup_title
                        } else {
                            R.string.watch_call_disable_title
                        },
                    ),
                )
            },
            text = {
                Text(
                    stringResource(
                        if (callSetupEnable) {
                            R.string.watch_call_setup_body
                        } else {
                            R.string.watch_call_disable_body
                        },
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCallSetupConfirm = false
                        vm.setWatchCallMode(callSetupEnable)
                    },
                ) {
                    Text(
                        stringResource(
                            if (callSetupEnable) {
                                R.string.watch_call_setup_confirm
                            } else {
                                R.string.watch_call_disable_confirm
                            },
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showCallSetupConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    body: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(
                if (granted) {
                    R.string.notifications_access_granted
                } else {
                    R.string.notifications_access_missing
                },
            ),
            style = MaterialTheme.typography.labelMedium,
            color = if (granted) {
                MaterialTheme.colorScheme.secondary
            } else {
                MaterialTheme.colorScheme.error
            },
        )
        if (!granted) {
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun AppPickerDialog(
    apps: List<LauncherApp>,
    allowed: Set<String>,
    onToggle: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(apps, query) {
        if (query.isBlank()) {
            apps
        } else {
            val needle = query.trim().lowercase()
            apps.filter {
                it.label.lowercase().contains(needle) ||
                    it.packageName.lowercase().contains(needle)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.app_allowlist_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.app_allowlist_search)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                        )
                    },
                )
                Spacer(Modifier.height(10.dp))
                if (filtered.isEmpty()) {
                    Text(
                        text = stringResource(R.string.app_allowlist_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                        items(filtered, key = { it.packageName }) { app ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = app.packageName in allowed,
                                    onCheckedChange = { checked ->
                                        onToggle(app.packageName, checked)
                                    },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    Text(
                                        text = app.packageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.app_allowlist_done))
            }
        },
    )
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
