package io.github.efebilici.opensolar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.efebilici.opensolar.data.HeartRateEntity
import io.github.efebilici.opensolar.data.Spo2Entity
import io.github.efebilici.opensolar.data.StressEntity
import io.github.efebilici.opensolar.data.WatchRepository
import io.github.efebilici.opensolar.ble.WatchSession
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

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

class MainViewModel(private val repository: WatchRepository) : ViewModel() {

    init {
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
    }

    val status = repository.status
    val metrics = repository.metrics
    val scanResults = repository.scanResults
    val device = repository.device
    val logs = repository.logs
    val sync = repository.sync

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

    val today: StateFlow<TodayUiState> = combine(
        repository.metrics,
        todaySport,
        latestHeartRate,
        latestStress,
        latestSpo2,
    ) { metrics, sport, heartRate, stress, spo2 ->
        val hasSport = sport.isNotEmpty()
        TodayUiState(
            battery = metrics.batteryPercent,
            steps = metrics.steps ?: if (hasSport) sport.sumOf { it.steps }.toInt() else null,
            calories = metrics.calories
                ?: if (hasSport) sport.sumOf { it.calories }.toInt() else null,
            distanceMeters = metrics.distanceMeters
                ?: if (hasSport) sport.sumOf { it.distanceMeters }.toInt() else null,
            heartRate = metrics.heartRate ?: heartRate?.bpm,
            heartRateLive = metrics.heartRate != null,
            stress = stress?.stress,
            spo2 = spo2?.spo2,
            sleepMinutes = null,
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

    fun disconnect() = repository.disconnect()

    fun syncNow() = repository.syncNow()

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

    companion object {
        fun factory(repository: WatchRepository) = viewModelFactory {
            initializer { MainViewModel(repository) }
        }
    }
}
