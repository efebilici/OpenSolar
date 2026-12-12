package io.github.efebilici.opensolar.data

import io.github.efebilici.opensolar.ble.RawProtocol
import io.github.efebilici.opensolar.ble.WatchSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

enum class SyncPhase { IDLE, STEPS, HEART_RATE, SLEEP, STRESS, SPO2, DONE }

data class SyncStatus(
    val active: Boolean = false,
    val phase: SyncPhase = SyncPhase.IDLE,
    val progress: Float = 0f,
    val failed: Boolean = false,
)

class WatchRepository(
    private val session: WatchSession,
    private val dao: HealthDao,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    val status = session.status
    val metrics = session.metrics
    val scanResults = session.scanResults
    val device = session.device
    val logs = session.logs
    val theme = settings.theme
    val lastSync: Flow<Long?> = dao.lastSync()

    private val _sync = MutableStateFlow(SyncStatus())
    val sync: StateFlow<SyncStatus> = _sync.asStateFlow()

    fun hasPermissions(): Boolean = session.hasPermissions()

    fun isBluetoothEnabled(): Boolean = session.isBluetoothEnabled()

    fun startScan() = session.startScan()

    fun stopScan() = session.stopScan()

    fun connect(address: String) = session.connect(address)

    fun disconnect() = session.disconnect()

    fun refresh() = session.refreshMetrics()

    fun setTheme(mode: ThemeMode) {
        scope.launch { settings.setTheme(mode) }
    }

    fun setLanguage(tag: String?) = settings.setLanguage(tag)

    fun currentLanguageTag(): String? = settings.currentLanguageTag()

    fun sportSince(from: Long): Flow<List<SportRecordEntity>> = dao.sportSince(from / 1000)

    fun heartRateSince(from: Long): Flow<List<HeartRateEntity>> = dao.heartRateSince(from / 1000)

    fun sleepSince(from: Long): Flow<List<SleepRecordEntity>> = dao.sleepSince(from / 1000)

    fun stressSince(from: Long): Flow<List<StressEntity>> = dao.stressSince(from / 1000)

    fun spo2Since(from: Long): Flow<List<Spo2Entity>> = dao.spo2Since(from / 1000)

    fun latestHeartRate(): Flow<HeartRateEntity?> = dao.latestHeartRate()

    fun latestStress(): Flow<StressEntity?> = dao.latestStress()

    fun latestSpo2(): Flow<Spo2Entity?> = dao.latestSpo2()

    fun syncNow() {
        if (_sync.value.active) return
        scope.launch(Dispatchers.Default) { runSync() }
    }

    fun deleteAllData() {
        scope.launch(Dispatchers.IO) {
            dao.clearSport()
            dao.clearHeartRate()
            dao.clearSleep()
            dao.clearStress()
            dao.clearSpo2()
            dao.clearSyncState()
            _sync.value = SyncStatus()
        }
    }

    private suspend fun runSync() {
        if (session.status.value.state != WatchSession.State.READY) {
            _sync.value = SyncStatus(failed = true)
            return
        }
        _sync.value = SyncStatus(active = true, phase = SyncPhase.STEPS)
        withContext(Dispatchers.Main.immediate) { session.setSyncing(true) }

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val now = System.currentTimeMillis()
        val days = (0 until SYNC_DAYS).mapNotNull { offset ->
            val date = today.minusDays(offset.toLong())
            val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = minOf(
                date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                now,
            )
            if (start < end) start to end else null
        }

        val phases = listOf(
            SyncPhase.STEPS,
            SyncPhase.HEART_RATE,
            SyncPhase.SLEEP,
            SyncPhase.STRESS,
            SyncPhase.SPO2,
        )
        val total = phases.size * days.size
        var done = 0

        try {
            for (phase in phases) {
                _sync.value = _sync.value.copy(phase = phase)
                for ((start, end) in days) {
                    when (phase) {
                        SyncPhase.STEPS -> syncSteps(start, end)
                        SyncPhase.HEART_RATE -> syncHeartRate(start, end)
                        SyncPhase.SLEEP -> syncSleep(start, end)
                        SyncPhase.STRESS -> syncStress(start, end)
                        SyncPhase.SPO2 -> syncSpo2(start, end)
                        else -> Unit
                    }
                    done++
                    _sync.value = _sync.value.copy(
                        progress = if (total == 0) 1f else done.toFloat() / total,
                    )
                }
            }
            dao.upsertSyncState(SyncStateEntity("all", System.currentTimeMillis()))
            _sync.value = SyncStatus(active = false, phase = SyncPhase.DONE, progress = 1f)
        } catch (exception: Exception) {
            _sync.value = SyncStatus(active = false, failed = true)
        } finally {
            withContext(Dispatchers.Main.immediate) { session.setSyncing(false) }
        }
    }

    private suspend fun syncSteps(start: Long, end: Long) {
        val records = session.queryHistory(1, start, end)
            .flatMap { RawProtocol.parseSportPoints(it) }
            .distinctBy { it.timeSeconds }
            .map {
                SportRecordEntity(
                    timeSeconds = it.timeSeconds,
                    steps = it.steps,
                    calories = it.calories / 1000,
                    distanceMeters = it.distanceMeters,
                    durationSeconds = it.durationSeconds,
                )
            }
        if (records.isNotEmpty()) dao.upsertSport(records)
    }

    private suspend fun syncHeartRate(start: Long, end: Long) {
        val records = session.queryHistory(4, start, end)
            .flatMap { RawProtocol.parseHeartRates(it) }
            .filter { it.bpm > 0 }
            .distinctBy { it.timeSeconds }
            .map { HeartRateEntity(it.timeSeconds, it.bpm, it.resting) }
        if (records.isNotEmpty()) dao.upsertHeartRate(records)
    }

    private suspend fun syncSleep(start: Long, end: Long) {
        val records = session.queryHistory(3, start, end)
            .flatMap { RawProtocol.parseSleep(it) }
            .distinctBy { it.timeSeconds }
            .map { SleepRecordEntity(it.timeSeconds, it.state) }
        if (records.isNotEmpty()) dao.upsertSleep(records)
    }

    private suspend fun syncStress(start: Long, end: Long) {
        val records = session.queryHistory(5, start, end)
            .flatMap { RawProtocol.parseStress(it) }
            .filter { it.stress >= 0 }
            .distinctBy { it.timeSeconds }
            .map { StressEntity(it.timeSeconds, it.stress) }
        if (records.isNotEmpty()) dao.upsertStress(records)
    }

    private suspend fun syncSpo2(start: Long, end: Long) {
        val records = session.queryHistory(6, start, end)
            .flatMap { RawProtocol.parseSpo2(it) }
            .filter { it.spo2 > 0 }
            .distinctBy { it.timeSeconds }
            .map { Spo2Entity(it.timeSeconds, it.spo2) }
        if (records.isNotEmpty()) dao.upsertSpo2(records)
    }

    companion object {
        private const val SYNC_DAYS = 7
    }
}
