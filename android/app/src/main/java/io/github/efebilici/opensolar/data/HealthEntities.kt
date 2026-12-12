package io.github.efebilici.opensolar.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sport_records",
    indices = [Index(value = ["timeSeconds"], unique = true)],
)
data class SportRecordEntity(
    @PrimaryKey val timeSeconds: Long,
    val steps: Long,
    val calories: Long,
    val distanceMeters: Long,
    val durationSeconds: Long,
)

@Entity(
    tableName = "heart_rate_records",
    indices = [Index(value = ["timeSeconds"], unique = true)],
)
data class HeartRateEntity(
    @PrimaryKey val timeSeconds: Long,
    val bpm: Int,
    val resting: Boolean,
)

@Entity(
    tableName = "sleep_records",
    indices = [Index(value = ["timeSeconds"], unique = true)],
)
data class SleepRecordEntity(
    @PrimaryKey val timeSeconds: Long,
    val state: Int,
)

@Entity(
    tableName = "stress_records",
    indices = [Index(value = ["timeSeconds"], unique = true)],
)
data class StressEntity(
    @PrimaryKey val timeSeconds: Long,
    val stress: Int,
)

@Entity(
    tableName = "spo2_records",
    indices = [Index(value = ["timeSeconds"], unique = true)],
)
data class Spo2Entity(
    @PrimaryKey val timeSeconds: Long,
    val spo2: Int,
)

@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val metric: String,
    val lastSyncedAt: Long,
)
