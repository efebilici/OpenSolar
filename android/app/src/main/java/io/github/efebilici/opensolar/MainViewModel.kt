package io.github.efebilici.opensolar

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.companion.CompanionController
import io.github.efebilici.opensolar.companion.LauncherApp
import io.github.efebilici.opensolar.data.CompanionSettings
import io.github.efebilici.opensolar.data.ExportManager
import io.github.efebilici.opensolar.data.WatchRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

enum class ExportState { IDLE, WORKING, DONE, FAILED }

data class TodayUiState(
    val battery: Int? = null,
    val steps: Int? = null,
    val stepsGoal: Int = 8000,
    val calories: Int? = null,
    val distanceMeters: Int? = null,
    val heartRate: Int? = null,
    val heartRateLive: Boolean = false,
    val stress: Int? = null,
    val spo2: Int? = null,
    val sleepMinutes: Int? = null,
    val lastUpdatedMillis: Long = 0L,
)

data class CompanionUiState(
    val notificationAccess: Boolean = false,
    val phonePermission: Boolean = false,
    val answerPermission: Boolean = false,
    val notificationPermission: Boolean = false,
    val watchBonded: Boolean = false,
    val installedApps: List<LauncherApp> = emptyList(),
)

class MainViewModel(
    private val repository: WatchRepository,
    private val exporter: ExportManager,
    private val companion: CompanionController,
) : ViewModel() {

    private var cachedApps: List<LauncherApp>? = null

    private val _companionState = MutableStateFlow(CompanionUiState())
    val companionState: StateFlow<CompanionUiState> = _companionState.asStateFlow()

    val companionSettings: StateFlow<CompanionSettings> = companion.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        CompanionSettings(),
    )

    val callSetup = companion.callSetup

    init {
        companion.ensureBackgroundService()
        viewModelScope.launch {
            repository.status
                .map { it.state }
                .distinctUntilChanged()
                .collect { state ->
                    if (state == WatchSession.State.READY) {
                        repository.syncNow()
                    }
                }
        }
        refreshCompanionState()
    }

    val status = repository.status
    val metrics = repository.metrics
    val scanResults = repository.scanResults
    val device = repository.device
    val logs = repository.logs
    val sync = repository.sync

    private val _export = MutableStateFlow(ExportState.IDLE)
    val export: StateFlow<ExportState> = _export.asStateFlow()

    val theme = repository.theme.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        io.github.efebilici.opensolar.data.ThemeMode.SYSTEM,
    )

    val lastSync = repository.lastSync.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        null,
    )

    private val todayStart = LocalDate.now()
        .atStartOfDay(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()

    private val todaySport = repository.sportSince(todayStart).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList(),
    )

    private val latestHeartRate = repository.latestHeartRate().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        null,
    )

    private val latestStress = repository.latestStress().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        null,
    )

    private val latestSpo2 = repository.latestSpo2().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        null,
    )

    private val sleepRecords = repository.sleepSince(
        LocalDate.now()
            .minusDays(14)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli(),
    ).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList(),
    )

    val sleepSessions: StateFlow<List<io.github.efebilici.opensolar.domain.SleepSession>> =
        sleepRecords
            .map { io.github.efebilici.opensolar.domain.aggregateSleep(it) }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                emptyList(),
            )

    private data class HistorySnapshot(
        val dbSteps: Int?,
        val dbCalories: Int?,
        val dbDistance: Int?,
        val latestHeartRate: Int?,
        val stress: Int?,
        val spo2: Int?,
        val sleepMinutes: Int?,
    )

    private val history = combine(
        todaySport,
        latestHeartRate,
        latestStress,
        latestSpo2,
        sleepSessions,
    ) { sport, heartRate, stress, spo2, sessions ->
        val hasSport = sport.isNotEmpty()
        HistorySnapshot(
            dbSteps = if (hasSport) sport.sumOf { it.steps }.toInt() else null,
            dbCalories = if (hasSport) sport.sumOf { it.calories }.toInt() else null,
            dbDistance = if (hasSport) sport.sumOf { it.distanceMeters }.toInt() else null,
            latestHeartRate = heartRate?.bpm,
            stress = stress?.stress,
            spo2 = spo2?.spo2,
            sleepMinutes = sessions.maxByOrNull { it.endSeconds }
                ?.let { (it.asleepSeconds / 60).toInt() },
        )
    }

    val today: StateFlow<TodayUiState> = combine(
        repository.metrics,
        history,
    ) { metrics, stored ->
        TodayUiState(
            battery = metrics.batteryPercent,
            steps = metrics.steps ?: stored.dbSteps,
            calories = metrics.calories ?: stored.dbCalories,
            distanceMeters = metrics.distanceMeters ?: stored.dbDistance,
            heartRate = metrics.heartRate ?: stored.latestHeartRate,
            heartRateLive = metrics.heartRate != null,
            stress = stored.stress,
            spo2 = stored.spo2,
            sleepMinutes = stored.sleepMinutes,
            lastUpdatedMillis = metrics.lastUpdatedMillis,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        TodayUiState(),
    )

    fun hasPermissions(): Boolean = repository.hasPermissions()

    fun isBluetoothEnabled(): Boolean = repository.isBluetoothEnabled()

    fun startScan() = repository.startScan()

    fun stopScan() = repository.stopScan()

    fun connect(address: String) = repository.connect(address)

    fun disconnect() = companion.disconnect()

    fun hasSavedDevice(): Boolean = companion.hasSavedDevice()

    fun syncNow() = repository.syncNow()

    fun fullSync() = repository.syncNow(forceFull = true)

    fun exportJson(uri: Uri) = runExport { exporter.exportJson(uri) }

    fun exportCsv(uri: Uri) = runExport { exporter.exportCsvZip(uri) }

    private fun runExport(block: suspend () -> Result<Unit>) {
        if (_export.value == ExportState.WORKING) return
        viewModelScope.launch {
            _export.value = ExportState.WORKING
            _export.value = if (block().isSuccess) {
                ExportState.DONE
            } else {
                ExportState.FAILED
            }
        }
    }

    fun refresh() = repository.refresh()

    fun setTheme(mode: io.github.efebilici.opensolar.data.ThemeMode) = repository.setTheme(mode)

    fun setLanguage(tag: String?) = repository.setLanguage(tag)

    fun currentLanguageTag(): String? = repository.currentLanguageTag()

    fun deleteAllData() = repository.deleteAllData()

    fun sportSince(from: Long) = repository.sportSince(from)

    fun heartRateSince(from: Long) = repository.heartRateSince(from)

    fun sleepSince(from: Long) = repository.sleepSince(from)

    fun stressSince(from: Long) = repository.stressSince(from)

    fun spo2Since(from: Long) = repository.spo2Since(from)

    fun workouts() = repository.workouts()

    fun workout(startTimeMillis: Long) = repository.workout(startTimeMillis)

    fun workoutPoints(startTimeMillis: Long) = repository.workoutPoints(startTimeMillis)

    fun setBackgroundEnabled(enabled: Boolean) = companion.setBackgroundEnabled(enabled)

    fun setNotificationsEnabled(enabled: Boolean) = companion.setNotificationsEnabled(enabled)

    fun setOtpFilter(enabled: Boolean) = companion.setOtpFilter(enabled)

    fun setCallsEnabled(enabled: Boolean) = companion.setCallsEnabled(enabled)

    fun setMusicEnabled(enabled: Boolean) = companion.setMusicEnabled(enabled)

    fun setAppAllowed(packageName: String, allowed: Boolean) =
        companion.setAppAllowed(packageName, allowed)

    fun openNotificationAccess() = companion.openNotificationAccess()

    fun refreshCallRelay() = companion.refreshCallRelay()

    fun setWatchCallMode(enabled: Boolean) = companion.setWatchCallMode(enabled)

    fun openBluetoothSettings() = companion.openBluetoothSettings()

    fun readWatchSettings() = companion.readWatchSettings()

    fun readWorkoutHistory() = companion.readWorkoutHistory()

    fun sendTestNotification() = companion.sendTestNotification()

    fun sendTestCall() = companion.sendTestCall()

    fun sendTestMusic() = companion.sendTestMusic()

    fun clearMusicDisplay() = companion.clearMusicDisplay()

    fun refreshCompanionState() {
        viewModelScope.launch {
            val apps = cachedApps ?: withContext(Dispatchers.IO) {
                companion.installedLauncherApps()
            }.also { cachedApps = it }
            val notificationAccess = companion.hasNotificationAccess()
            if (notificationAccess) companion.requestNotificationRebind()
            _companionState.value = CompanionUiState(
                notificationAccess = notificationAccess,
                phonePermission = companion.hasPhonePermission(),
                answerPermission = companion.hasAnswerPermission(),
                notificationPermission = companion.hasNotificationPermission(),
                watchBonded = companion.isWatchBonded(),
                installedApps = apps,
            )
        }
    }

    companion object {
        fun factory(
            repository: WatchRepository,
            exporter: ExportManager,
            companion: CompanionController,
        ) = viewModelFactory {
            initializer { MainViewModel(repository, exporter, companion) }
        }
    }
}
