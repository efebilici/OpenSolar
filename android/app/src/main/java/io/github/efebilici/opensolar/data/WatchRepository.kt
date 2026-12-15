package io.github.efebilici.opensolar.data

import io.github.efebilici.opensolar.ble.RawProtocol
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.domain.attachWorkoutPoints
import io.github.efebilici.opensolar.domain.planSyncWindows
import io.github.efebilici.opensolar.domain.planWorkoutWindows
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

enum class SyncPhase { IDLE, STEPS, HEART_RATE, SLEEP, STRESS, SPO2, WORKOUTS, DONE }

data class SyncStatus(
    val active: Boolean = false,
    val phase: SyncPhase = SyncPhase.IDLE,
    val progress: Float = 0f,
    val failed: Boolean = false,
    val fullImport: Boolean = false,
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

    fun workouts(): Flow<List<WorkoutEntity>> = dao.workouts()

    fun workout(startTimeMillis: Long): Flow<WorkoutEntity?> = dao.workout(startTimeMillis)

    fun workoutPoints(startTimeMillis: Long): Flow<List<WorkoutPointEntity>> =
        dao.workoutPoints(startTimeMillis)

    /**
     * Incremental sync by default: each dataset resumes at its cursor's
     * calendar day, so today's records are refreshed. Pass [forceFull] to
     * re-import the full 30-day window.
     */
    fun syncNow(forceFull: Boolean = false) {
        if (_sync.value.active) return
        scope.launch(Dispatchers.Default) { runSync(forceFull) }
    }

    fun deleteAllData() {
        scope.launch(Dispatchers.IO) {
            dao.clearSport()
            dao.clearHeartRate()
            dao.clearSleep()
            dao.clearStress()
            dao.clearSpo2()
            dao.clearWorkoutPoints()
            dao.clearWorkouts()
            dao.clearSyncState()
            _sync.value = SyncStatus()
        }
    }

    private suspend fun runSync(forceFull: Boolean) {
        if (session.status.value.state != WatchSession.State.READY) {
            _sync.value = SyncStatus(failed = true)
            return
        }

        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val cursors = dao.syncStates().associate { it.metric to it.lastSyncedAt }
        val windowsByMetric = SyncMetric.entries.associateWith { metric ->
            val lastSyncedAt = if (forceFull) null else cursors[metric.key]
            if (metric == SyncMetric.WORKOUTS) {
                planWorkoutWindows(
                    lastSyncedAt = lastSyncedAt,
                    nowMillis = now,
                    forceFull = forceFull,
                    initialDays = INITIAL_WORKOUT_DAYS,
                    maxDays = MAX_WORKOUT_DAYS,
                    chunkDays = WORKOUT_CHUNK_DAYS,
                )
            } else {
                planSyncWindows(
                    lastSyncedAt = lastSyncedAt,
                    nowMillis = now,
                    zone = zone,
                    forceFull = forceFull,
                    initialDays = INITIAL_SYNC_DAYS,
                )
            }
        }
        val total = windowsByMetric.values.sumOf { it.size }
        val fullImport = forceFull ||
            SyncMetric.entries.any { it != SyncMetric.WORKOUTS && cursors[it.key] == null }

        _sync.value = SyncStatus(
            active = true,
            phase = SyncPhase.STEPS,
            progress = 0f,
            fullImport = fullImport,
        )
        withContext(Dispatchers.Main.immediate) { session.setSyncing(true) }

        var done = 0
        var failed = false
        try {
            for (metric in SyncMetric.entries) {
                _sync.value = _sync.value.copy(phase = metric.phase)
                try {
                    for (window in windowsByMetric[metric].orEmpty()) {
                        syncMetric(metric, window.startMillis, window.endMillis)
                        done++
                        _sync.value = _sync.value.copy(
                            progress = if (total == 0) {
                                1f
                            } else {
                                done.toFloat() / total
                            },
                        )
                    }
                    dao.upsertSyncState(SyncStateEntity(metric.key, now))
                } catch (exception: Exception) {
                    failed = true
                }
            }
            if (!failed) {
                dao.upsertSyncState(SyncStateEntity("all", now))
            }
            _sync.value = SyncStatus(
                active = false,
                phase = SyncPhase.DONE,
                progress = 1f,
                failed = failed,
                fullImport = fullImport,
            )
        } finally {
            withContext(Dispatchers.Main.immediate) { session.setSyncing(false) }
        }
    }

    private suspend fun syncMetric(metric: SyncMetric, start: Long, end: Long) {
        when (metric) {
            SyncMetric.STEPS -> syncSteps(start, end)
            SyncMetric.HEART_RATE -> syncHeartRate(start, end)
            SyncMetric.SLEEP -> syncSleep(start, end)
            SyncMetric.STRESS -> syncStress(start, end)
            SyncMetric.SPO2 -> syncSpo2(start, end)
            SyncMetric.WORKOUTS -> syncWorkouts(start, end)
        }
    }

    private suspend fun syncSteps(start: Long, end: Long) {
        val records = session.queryHistory(1, start, end)
            .flatMap { RawProtocol.parseSportPoints(it) }
            .filter { it.timeSeconds.isPlausibleTimestamp() }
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
            .filter { it.timeSeconds.isPlausibleTimestamp() && it.bpm > 0 }
            .distinctBy { it.timeSeconds }
            .map { HeartRateEntity(it.timeSeconds, it.bpm, it.resting) }
        if (records.isNotEmpty()) dao.upsertHeartRate(records)
    }

    private suspend fun syncSleep(start: Long, end: Long) {
        val records = session.queryHistory(3, start, end)
            .flatMap { RawProtocol.parseSleep(it) }
            .filter { it.timeSeconds.isPlausibleTimestamp() }
            .distinctBy { it.timeSeconds }
            .map { SleepRecordEntity(it.timeSeconds, it.state) }
        if (records.isNotEmpty()) dao.upsertSleep(records)
    }

    private suspend fun syncStress(start: Long, end: Long) {
        val records = session.queryHistory(5, start, end)
            .flatMap { RawProtocol.parseStress(it) }
            .filter { it.timeSeconds.isPlausibleTimestamp() && it.stress >= 0 }
            .distinctBy { it.timeSeconds }
            .map { StressEntity(it.timeSeconds, it.stress) }
        if (records.isNotEmpty()) dao.upsertStress(records)
    }

    private suspend fun syncSpo2(start: Long, end: Long) {
        val records = session.queryHistory(6, start, end)
            .flatMap { RawProtocol.parseSpo2(it) }
            .filter { it.timeSeconds.isPlausibleTimestamp() && it.spo2 > 0 }
            .distinctBy { it.timeSeconds }
            .map { Spo2Entity(it.timeSeconds, it.spo2) }
        if (records.isNotEmpty()) dao.upsertSpo2(records)
    }

    private suspend fun syncWorkouts(start: Long, end: Long) {
        val history = session.queryWorkoutHistory(start, end)
            ?: error("Workout count query timed out")
        if (!history.complete) error("Workout history incomplete")
        val syncedAt = System.currentTimeMillis()
        val snapshots = attachWorkoutPoints(
            sessions = history.sessions,
            rawPoints = history.points.filter { it.timeMillis.isPlausibleTimestampMillis() },
        ).filter { it.session.startTimeMillis.isPlausibleTimestampMillis() }
        for (snapshot in snapshots) {
            val entity = snapshot.session.toWorkoutEntity(syncedAt)
            val points = snapshot.points.map {
                it.toWorkoutPointEntity(snapshot.session.startTimeMillis)
            }
            dao.replaceWorkout(entity, points)
        }
    }

    private fun Long.isPlausibleTimestamp(): Boolean =
        this > 1_600_000_000L &&
            this < System.currentTimeMillis() / 1000 + 2 * 24 * 60 * 60

    private fun Long.isPlausibleTimestampMillis(): Boolean =
        this > 1_600_000_000_000L &&
            this < System.currentTimeMillis() + 2L * 24 * 60 * 60 * 1000

    private enum class SyncMetric(val key: String, val phase: SyncPhase) {
        STEPS("steps", SyncPhase.STEPS),
        HEART_RATE("heart_rate", SyncPhase.HEART_RATE),
        SLEEP("sleep", SyncPhase.SLEEP),
        STRESS("stress", SyncPhase.STRESS),
        SPO2("spo2", SyncPhase.SPO2),
        WORKOUTS("workouts", SyncPhase.WORKOUTS),
    }

    companion object {
        private const val INITIAL_SYNC_DAYS = 30
        private const val INITIAL_WORKOUT_DAYS = 7
        private const val MAX_WORKOUT_DAYS = 30
        private const val WORKOUT_CHUNK_DAYS = 7
    }
}
