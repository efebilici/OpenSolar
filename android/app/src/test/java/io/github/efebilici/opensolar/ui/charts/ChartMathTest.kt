package io.github.efebilici.opensolar.ui.charts

import io.github.efebilici.opensolar.domain.SleepInterval
import io.github.efebilici.opensolar.domain.SleepStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChartMathTest {

    @Test
    fun linePointPositions() {
        assertEquals(0f, pointX(0, 5, 100f, bars = false), 0.01f)
        assertEquals(25f, pointX(1, 5, 100f, bars = false), 0.01f)
        assertEquals(50f, pointX(2, 5, 100f, bars = false), 0.01f)
        assertEquals(100f, pointX(4, 5, 100f, bars = false), 0.01f)
    }

    @Test
    fun barPointPositions() {
        assertEquals(12.5f, pointX(0, 4, 100f, bars = true), 0.01f)
        assertEquals(62.5f, pointX(2, 4, 100f, bars = true), 0.01f)
        assertEquals(87.5f, pointX(3, 4, 100f, bars = true), 0.01f)
    }

    @Test
    fun singlePointIsCentered() {
        assertEquals(50f, pointX(0, 1, 100f, bars = false), 0.01f)
        assertEquals(0, nearestPointIndex(10f, 100f, 1, bars = true))
    }

    @Test
    fun nearestLineIndex() {
        assertEquals(0, nearestPointIndex(0f, 100f, 5, bars = false))
        assertEquals(1, nearestPointIndex(25f, 100f, 5, bars = false))
        assertEquals(2, nearestPointIndex(50f, 100f, 5, bars = false))
        assertEquals(4, nearestPointIndex(100f, 100f, 5, bars = false))
        assertEquals(4, nearestPointIndex(200f, 100f, 5, bars = false))
        assertEquals(0, nearestPointIndex(-20f, 100f, 5, bars = false))
    }

    @Test
    fun nearestBarIndex() {
        assertEquals(0, nearestPointIndex(10f, 100f, 5, bars = true))
        assertEquals(1, nearestPointIndex(25f, 100f, 5, bars = true))
        assertEquals(4, nearestPointIndex(95f, 100f, 5, bars = true))
    }

    @Test
    fun intervalHitTestingUsesDurations() {
        val intervals = listOf(
            SleepInterval(0, 100, SleepStage.DEEP),
            SleepInterval(100, 200, SleepStage.LIGHT),
            SleepInterval(200, 500, SleepStage.REM),
        )
        assertEquals(0, intervalIndexAt(10f, 100f, intervals))
        assertEquals(1, intervalIndexAt(30f, 100f, intervals))
        assertEquals(2, intervalIndexAt(70f, 100f, intervals))
        assertEquals(2, intervalIndexAt(100f, 100f, intervals))
        assertNull(intervalIndexAt(10f, 100f, emptyList()))
    }

    @Test
    fun intervalCenters() {
        val intervals = listOf(
            SleepInterval(0, 100, SleepStage.DEEP),
            SleepInterval(100, 200, SleepStage.LIGHT),
            SleepInterval(200, 500, SleepStage.REM),
        )
        assertEquals(0.1f, intervalCenterFraction(intervals, 0), 0.01f)
        assertEquals(0.3f, intervalCenterFraction(intervals, 1), 0.01f)
        assertEquals(0.7f, intervalCenterFraction(intervals, 2), 0.01f)
    }
}
