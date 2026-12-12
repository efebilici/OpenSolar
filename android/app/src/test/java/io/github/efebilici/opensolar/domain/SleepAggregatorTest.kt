package io.github.efebilici.opensolar.domain

import io.github.efebilici.opensolar.data.SleepRecordEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepAggregatorTest {

    private fun point(time: Long, state: Int) = SleepRecordEntity(time, state)

    @Test
    fun singleSessionDurations() {
        val records = listOf(
            point(0, 16), // Enter
            point(100, 1), // Light
            point(200, 0), // Deep
            point(300, 2), // Awake
            point(400, 5), // REM
            point(500, 17), // Exit
        )
        val sessions = aggregateSleep(records)
        assertEquals(1, sessions.size)
        val session = sessions.first()
        assertEquals(100L, session.lightSeconds)
        assertEquals(100L, session.deepSeconds)
        assertEquals(100L, session.remSeconds)
        assertEquals(100L, session.awakeSeconds)
        assertEquals(300L, session.asleepSeconds)
        assertEquals(500L, session.inBedSeconds)
        assertEquals(1, session.awakeCount)
        assertTrue(session.intervals.isNotEmpty())
    }

    @Test
    fun sessionsAreSplitByMarkers() {
        val records = listOf(
            point(0, 16),
            point(60, 1),
            point(120, 17),
            point(600, 16),
            point(660, 1),
            point(720, 17),
        )
        val sessions = aggregateSleep(records)
        assertEquals(2, sessions.size)
        assertEquals(0L, sessions[0].startSeconds)
        assertEquals(120L, sessions[0].endSeconds)
        assertEquals(600L, sessions[1].startSeconds)
        assertEquals(720L, sessions[1].endSeconds)
    }

    @Test
    fun fallbackWithoutMarkers() {
        val records = listOf(
            point(0, 1),
            point(100, 0),
            point(300, 2),
            point(400, 1),
        )
        val sessions = aggregateSleep(records)
        assertEquals(1, sessions.size)
        assertEquals(100L, sessions.first().lightSeconds)
        assertEquals(200L, sessions.first().deepSeconds)
        assertEquals(100L, sessions.first().awakeSeconds)
        assertEquals(0L, sessions.first().startSeconds)
        assertEquals(400L, sessions.first().endSeconds)
    }

    @Test
    fun tooFewRecords() {
        assertTrue(aggregateSleep(emptyList()).isEmpty())
        assertTrue(aggregateSleep(listOf(point(0, 16))).isEmpty())
    }
}
