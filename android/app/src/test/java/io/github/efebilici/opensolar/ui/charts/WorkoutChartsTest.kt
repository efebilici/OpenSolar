package io.github.efebilici.opensolar.ui.charts

import io.github.efebilici.opensolar.data.WorkoutPointEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

class WorkoutChartsTest {

    private val zone = ZoneId.of("UTC")
    private val locale = Locale.US
    private val workoutStart = 1_797_291_648_000L

    private fun point(
        timeMillis: Long,
        bpm: Int = 0,
        pace: Int = 0,
        speed: Int = 0,
    ) = WorkoutPointEntity(
        workoutStartTimeMillis = workoutStart,
        timeMillis = timeMillis,
        steps = 0,
        calories = 0,
        distance = 0,
        duration = 0,
        bpm = bpm,
        pace = pace,
        speed = speed,
        actionPosture = 0,
        currentSwolf = 0,
        actionCount = 0,
        currentDuration = 0,
        avgActionRate = 0,
        maxActionRate = 0,
        currentAvgPace = 0,
        consecutiveActionCount = 0,
    )

    @Test
    fun chartSeriesFilterNoSampleAndSentinelValues() {
        val points = listOf(
            point(10_000, bpm = 0, pace = 627, speed = 100),
            point(20_000, bpm = 68, pace = 0, speed = 0),
            point(30_000, bpm = 255, pace = 3597, speed = 0),
            point(40_000, bpm = 114, pace = 0, speed = 50),
        )

        val hr = workoutHeartRateSeries(points, zone, locale)
        assertEquals(listOf(68f, 114f), hr.values)
        assertEquals(listOf("00:00:20", "00:00:40"), hr.labels)

        val pace = workoutPaceSeries(points, zone, locale)
        assertEquals(listOf(627f, 3597f), pace.values)
        assertEquals(listOf("00:00:10", "00:00:30"), pace.labels)

        val speed = workoutSpeedSeries(points, zone, locale)
        assertEquals(listOf(1.0f, 0.5f), speed.values)
        assertEquals(listOf("00:00:10", "00:00:40"), speed.labels)
    }

    @Test
    fun chartSeriesDownsampleToMaxPoints() {
        val points = (0 until 10).map { index ->
            point(1_000L * index, bpm = 60 + index)
        }
        val series = workoutHeartRateSeries(points, zone, locale, maxPoints = 3)
        assertEquals(3, series.values.size)
        assertEquals(3, series.labels.size)
        assertEquals(60f, series.values.first())
        assertEquals(69f, series.values.last())
    }

    @Test
    fun chartSeriesEmptyWhenAllSamplesMissing() {
        val points = listOf(point(10_000, bpm = 0, pace = 0, speed = 0), point(20_000, bpm = 255))
        assertEquals(emptyList<Float>(), workoutHeartRateSeries(points, zone, locale).values)
        assertEquals(emptyList<Float>(), workoutPaceSeries(points, zone, locale).values)
        assertEquals(emptyList<Float>(), workoutSpeedSeries(points, zone, locale).values)
    }
}
