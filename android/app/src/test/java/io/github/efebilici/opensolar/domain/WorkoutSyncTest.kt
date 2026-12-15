package io.github.efebilici.opensolar.domain

import io.github.efebilici.opensolar.ble.WorkoutProtocol.WorkoutPointRecord
import io.github.efebilici.opensolar.ble.WorkoutProtocol.WorkoutRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutSyncTest {

    private val start = 1_797_291_648_000L
    private val end = 1_797_291_909_000L
    private val session = WorkoutRecord(
        startTimeMillis = start,
        endTimeMillis = end,
        typeCode = 13,
        durationSeconds = 259,
    )

    @Test
    fun pointsMergeByTimeAttachByWindowAndDropOrphansAndZeroSamples() {
        val raw = listOf(
            WorkoutPointRecord(timeMillis = start + 10_000, bpm = 68),
            WorkoutPointRecord(timeMillis = start + 10_000, pace = 627),
            WorkoutPointRecord(timeMillis = end, bpm = 100, pace = 0),
            WorkoutPointRecord(timeMillis = end + 1_000, bpm = 120),
            WorkoutPointRecord(timeMillis = start - 1_000, bpm = 120),
            WorkoutPointRecord(timeMillis = start + 20_000, bpm = 0, pace = 0, speed = 0),
        )
        val attached = attachWorkoutPoints(listOf(session), raw)
        assertEquals(1, attached.size)
        val points = attached.single().points
        assertEquals(2, points.size)

        val merged = points[0]
        assertEquals(start + 10_000, merged.timeMillis)
        assertEquals(68, merged.bpm)
        assertEquals(627, merged.pace)

        val last = points[1]
        assertEquals(end, last.timeMillis)
        assertEquals(100, last.bpm)
    }

    @Test
    fun missingEndFallsBackToDurationAndDedupesSessionsByStart() {
        val noEnd = WorkoutRecord(
            startTimeMillis = start,
            endTimeMillis = 0L,
            durationSeconds = 60,
        )
        val raw = listOf(
            WorkoutPointRecord(timeMillis = start + 30_000, bpm = 90),
            WorkoutPointRecord(timeMillis = start + 61_000, bpm = 99),
            WorkoutPointRecord(timeMillis = start + 10_000, bpm = 255),
        )
        val attached = attachWorkoutPoints(listOf(noEnd, noEnd), raw)
        assertEquals(1, attached.size)
        assertEquals(1, attached.single().points.size)
        assertEquals(90, attached.single().points.single().bpm)
    }

    @Test
    fun usableSampleRejectsSentinelsAndNoSamples() {
        assertFalse(WorkoutPointRecord(timeMillis = start).hasUsableSample())
        assertFalse(WorkoutPointRecord(timeMillis = start, bpm = 0, pace = 0).hasUsableSample())
        assertFalse(WorkoutPointRecord(timeMillis = start, bpm = 255).hasUsableSample())
        assertTrue(WorkoutPointRecord(timeMillis = start, bpm = 254).hasUsableSample())
        assertTrue(WorkoutPointRecord(timeMillis = start, steps = 5).hasUsableSample())
        assertTrue(WorkoutPointRecord(timeMillis = start, pace = 1).hasUsableSample())
    }

    @Test
    fun workoutTypeMapsCanonicalCodesAndHasNoDuplicates() {
        assertEquals(WorkoutType.INDOOR_WALKING, WorkoutType.fromCode(13))
        assertEquals(WorkoutType.INDOOR_WALKING, WorkoutType.fromCode(273))
        assertEquals(WorkoutType.OUTDOOR_RUNNING, WorkoutType.fromCode(2))
        assertEquals(WorkoutType.STEPPER, WorkoutType.fromCode(18))
        assertEquals(WorkoutType.OTHER, WorkoutType.fromCode(999))
        assertEquals(WorkoutType.OTHER, WorkoutType.fromCode(null))

        val allCodes = WorkoutType.entries.flatMap { it.codes }
        assertEquals(allCodes.size, allCodes.toSet().size)
        WorkoutType.entries.forEach { type ->
            type.codes.forEach { code ->
                assertEquals(type, WorkoutType.fromCode(code))
            }
        }
    }
}
