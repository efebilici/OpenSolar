package io.github.efebilici.opensolar.data

import io.github.efebilici.opensolar.ble.WorkoutProtocol.WorkoutPointRecord
import io.github.efebilici.opensolar.ble.WorkoutProtocol.WorkoutRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutDataTest {

    @Test
    fun entityMappingsCopySummaryAndPointFields() {
        val record = WorkoutRecord(
            startTimeMillis = 1_797_291_648_000L,
            endTimeMillis = 1_797_291_909_000L,
            typeCode = 13,
            steps = 58,
            caloriesMilliKcal = 25_000,
            distanceMeters = 72,
            durationSeconds = 259,
            avgBpm = 99,
            cadence = 13,
            paceRaw = 3597,
            speedRaw = 100,
            warmupDuration = 16,
            restingDuration = 8,
            maxBpm = 114,
            minBpm = 68,
            laps = 2,
            aerobicTrainingEffect = 3,
            recoveryTime = 600,
            vo2maxRaw = 4500,
            supportedNav = true,
        )
        val entity = record.toWorkoutEntity(syncedAtMillis = 1234L)
        assertEquals(record.startTimeMillis, entity.startTimeMillis)
        assertEquals(record.endTimeMillis, entity.endTimeMillis)
        assertEquals(13, entity.typeCode)
        assertEquals(58L, entity.steps)
        assertEquals(25_000L, entity.caloriesMilliKcal)
        assertEquals(72L, entity.distanceMeters)
        assertEquals(259L, entity.durationSeconds)
        assertEquals(99, entity.avgBpm)
        assertEquals(13, entity.cadence)
        assertEquals(3597L, entity.paceRaw)
        assertEquals(100L, entity.speedRaw)
        assertEquals(16L, entity.warmupDuration)
        assertEquals(8L, entity.restingDuration)
        assertEquals(114, entity.maxBpm)
        assertEquals(68, entity.minBpm)
        assertEquals(2, entity.laps)
        assertEquals(3, entity.aerobicTrainingEffect)
        assertEquals(600, entity.recoveryTime)
        assertEquals(4500, entity.vo2maxRaw)
        assertTrue(entity.supportedNav)
        assertEquals(1234L, entity.syncedAtMillis)

        val point = WorkoutPointRecord(
            timeMillis = 1_797_291_658_000L,
            steps = 1,
            calories = 500,
            distance = 2,
            duration = 10,
            bpm = 68,
            pace = 627,
            speed = 80,
            actionPosture = 1,
            currentSwolf = 20,
            actionCount = 3,
            currentDuration = 10,
            avgActionRate = 4,
            maxActionRate = 5,
            currentAvgPace = 630,
            consecutiveActionCount = 2,
        )
        val pointEntity = point.toWorkoutPointEntity(record.startTimeMillis)
        assertEquals(record.startTimeMillis, pointEntity.workoutStartTimeMillis)
        assertEquals(point.timeMillis, pointEntity.timeMillis)
        assertEquals(1L, pointEntity.steps)
        assertEquals(500L, pointEntity.calories)
        assertEquals(2L, pointEntity.distance)
        assertEquals(10L, pointEntity.duration)
        assertEquals(68, pointEntity.bpm)
        assertEquals(627, pointEntity.pace)
        assertEquals(80, pointEntity.speed)
        assertEquals(1, pointEntity.actionPosture)
        assertEquals(20, pointEntity.currentSwolf)
        assertEquals(3, pointEntity.actionCount)
        assertEquals(10, pointEntity.currentDuration)
        assertEquals(4, pointEntity.avgActionRate)
        assertEquals(5, pointEntity.maxActionRate)
        assertEquals(630, pointEntity.currentAvgPace)
        assertEquals(2, pointEntity.consecutiveActionCount)
    }
}
