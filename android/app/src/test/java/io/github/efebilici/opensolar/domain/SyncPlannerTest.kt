package io.github.efebilici.opensolar.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class SyncPlannerTest {

    private val zone = ZoneId.of("Europe/Istanbul")

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    @Test
    fun noCursorImportsThirtyDays() {
        val now = at(2026, 12, 13, 18, 0)
        val windows = planSyncWindows(null, now, zone)
        assertEquals(30, windows.size)
        assertEquals(at(2026, 11, 14, 0, 0), windows.first().startMillis)
        assertEquals(now, windows.last().endMillis)
    }

    @Test
    fun cursorTodayRefetchesTodayOnly() {
        val now = at(2026, 12, 13, 18, 0)
        val cursor = at(2026, 12, 13, 10, 0)
        val windows = planSyncWindows(cursor, now, zone)
        assertEquals(1, windows.size)
        assertEquals(at(2026, 12, 13, 0, 0), windows.first().startMillis)
        assertEquals(now, windows.first().endMillis)
    }

    @Test
    fun cursorYesterdayRefetchesYesterdayAndToday() {
        val now = at(2026, 12, 13, 18, 0)
        val cursor = at(2026, 12, 12, 10, 0)
        val windows = planSyncWindows(cursor, now, zone)
        assertEquals(2, windows.size)
        assertEquals(at(2026, 12, 12, 0, 0), windows.first().startMillis)
        assertEquals(at(2026, 12, 13, 0, 0), windows.last().startMillis)
    }

    @Test
    fun oldCursorIsCappedAtThirtyDays() {
        val now = at(2026, 12, 13, 18, 0)
        val cursor = at(2026, 10, 1, 12, 0)
        val windows = planSyncWindows(cursor, now, zone)
        assertEquals(30, windows.size)
        assertEquals(at(2026, 11, 14, 0, 0), windows.first().startMillis)
    }

    @Test
    fun forceFullIgnoresCursor() {
        val now = at(2026, 12, 13, 18, 0)
        val cursor = at(2026, 12, 13, 10, 0)
        val windows = planSyncWindows(cursor, now, zone, forceFull = true)
        assertEquals(30, windows.size)
    }

    @Test
    fun futureCursorIsClampedToToday() {
        val now = at(2026, 12, 13, 18, 0)
        val cursor = at(2026, 12, 14, 10, 0)
        val windows = planSyncWindows(cursor, now, zone)
        assertEquals(1, windows.size)
        assertEquals(at(2026, 12, 13, 0, 0), windows.first().startMillis)
    }

    @Test
    fun workoutFirstSyncUsesSevenDaysAsOneChunk() {
        val now = at(2026, 12, 15, 18, 0)
        val windows = planWorkoutWindows(lastSyncedAt = null, nowMillis = now)
        val day = 24L * 60 * 60 * 1000
        assertEquals(1, windows.size)
        assertEquals(now - 7 * day, windows.single().startMillis)
        assertEquals(now, windows.single().endMillis)
    }

    @Test
    fun workoutFullImportIsChunkedIntoSevenDayWindows() {
        val now = at(2026, 12, 15, 18, 0)
        val cursor = at(2026, 12, 15, 10, 0)
        val day = 24L * 60 * 60 * 1000
        val windows = planWorkoutWindows(cursor, now, forceFull = true)
        assertEquals(5, windows.size)
        assertEquals(now - 30 * day, windows.first().startMillis)
        assertEquals(now, windows.last().endMillis)
        windows.zipWithNext().forEach { (current, next) ->
            assertEquals(current.endMillis, next.startMillis)
        }
        windows.forEach { window ->
            assertEquals(true, window.endMillis - window.startMillis <= 7 * day)
        }
    }

    @Test
    fun workoutIncrementalUsesOneDayOverlap() {
        val now = at(2026, 12, 15, 18, 0)
        val cursor = at(2026, 12, 15, 10, 0)
        val day = 24L * 60 * 60 * 1000
        val windows = planWorkoutWindows(cursor, now)
        assertEquals(1, windows.size)
        assertEquals(cursor - day, windows.single().startMillis)
        assertEquals(now, windows.single().endMillis)
    }

    @Test
    fun workoutOldCursorIsCappedAtThirtyDaysAndChunked() {
        val now = at(2026, 12, 15, 18, 0)
        val cursor = at(2026, 10, 1, 12, 0)
        val day = 24L * 60 * 60 * 1000
        val windows = planWorkoutWindows(cursor, now)
        assertEquals(5, windows.size)
        assertEquals(now - 30 * day, windows.first().startMillis)
        assertEquals(now, windows.last().endMillis)
    }

    @Test
    fun workoutFutureCursorFallsBackToInitialWindow() {
        val now = at(2026, 12, 15, 18, 0)
        val cursor = at(2026, 12, 16, 10, 0)
        val day = 24L * 60 * 60 * 1000
        val windows = planWorkoutWindows(cursor, now)
        assertEquals(1, windows.size)
        assertEquals(now - 7 * day, windows.single().startMillis)
    }
}
