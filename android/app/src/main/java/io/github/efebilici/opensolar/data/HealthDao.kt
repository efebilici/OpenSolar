package io.github.efebilici.opensolar.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface HealthDao {

    @Upsert
    suspend fun upsertSport(records: List<SportRecordEntity>)

    @Upsert
    suspend fun upsertHeartRate(records: List<HeartRateEntity>)

    @Upsert
    suspend fun upsertSleep(records: List<SleepRecordEntity>)

    @Upsert
    suspend fun upsertStress(records: List<StressEntity>)

    @Upsert
    suspend fun upsertSpo2(records: List<Spo2Entity>)

    @Upsert
    suspend fun upsertSyncState(state: SyncStateEntity)

    @Query("SELECT * FROM sport_records WHERE timeSeconds >= :from ORDER BY timeSeconds")
    fun sportSince(from: Long): Flow<List<SportRecordEntity>>

    @Query("SELECT * FROM heart_rate_records WHERE timeSeconds >= :from ORDER BY timeSeconds")
    fun heartRateSince(from: Long): Flow<List<HeartRateEntity>>

    @Query("SELECT * FROM sleep_records WHERE timeSeconds >= :from ORDER BY timeSeconds")
    fun sleepSince(from: Long): Flow<List<SleepRecordEntity>>

    @Query("SELECT * FROM stress_records WHERE timeSeconds >= :from ORDER BY timeSeconds")
    fun stressSince(from: Long): Flow<List<StressEntity>>

    @Query("SELECT * FROM spo2_records WHERE timeSeconds >= :from ORDER BY timeSeconds")
    fun spo2Since(from: Long): Flow<List<Spo2Entity>>

    @Query("SELECT * FROM heart_rate_records ORDER BY timeSeconds DESC LIMIT 1")
    fun latestHeartRate(): Flow<HeartRateEntity?>

    @Query("SELECT * FROM stress_records ORDER BY timeSeconds DESC LIMIT 1")
    fun latestStress(): Flow<StressEntity?>

    @Query("SELECT * FROM spo2_records ORDER BY timeSeconds DESC LIMIT 1")
    fun latestSpo2(): Flow<Spo2Entity?>

    @Query("SELECT lastSyncedAt FROM sync_state WHERE metric = 'all'")
    fun lastSync(): Flow<Long?>

    @Query("SELECT * FROM sync_state")
    suspend fun syncStates(): List<SyncStateEntity>

    @Query("SELECT * FROM sport_records ORDER BY timeSeconds")
    suspend fun allSport(): List<SportRecordEntity>

    @Query("SELECT * FROM heart_rate_records ORDER BY timeSeconds")
    suspend fun allHeartRate(): List<HeartRateEntity>

    @Query("SELECT * FROM sleep_records ORDER BY timeSeconds")
    suspend fun allSleep(): List<SleepRecordEntity>

    @Query("SELECT * FROM stress_records ORDER BY timeSeconds")
    suspend fun allStress(): List<StressEntity>

    @Query("SELECT * FROM spo2_records ORDER BY timeSeconds")
    suspend fun allSpo2(): List<Spo2Entity>

    @Query("DELETE FROM sport_records")
    suspend fun clearSport()

    @Query("DELETE FROM heart_rate_records")
    suspend fun clearHeartRate()

    @Query("DELETE FROM sleep_records")
    suspend fun clearSleep()

    @Query("DELETE FROM stress_records")
    suspend fun clearStress()

    @Query("DELETE FROM spo2_records")
    suspend fun clearSpo2()

    @Query("DELETE FROM sync_state")
    suspend fun clearSyncState()
}
