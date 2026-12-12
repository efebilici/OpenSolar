package io.github.efebilici.opensolar.domain

import io.github.efebilici.opensolar.data.SleepRecordEntity

enum class SleepStage { DEEP, LIGHT, REM, AWAKE, OTHER }

data class SleepInterval(
    val startSeconds: Long,
    val endSeconds: Long,
    val stage: SleepStage,
)

data class SleepSession(
    val startSeconds: Long,
    val endSeconds: Long,
    val deepSeconds: Long,
    val lightSeconds: Long,
    val remSeconds: Long,
    val awakeSeconds: Long,
    val awakeCount: Int,
    val intervals: List<SleepInterval>,
) {
    val asleepSeconds: Long get() = deepSeconds + lightSeconds + remSeconds
    val inBedSeconds: Long get() = (endSeconds - startSeconds).coerceAtLeast(0)
}

private const val STATE_DEEP = 0
private const val STATE_LIGHT = 1
private const val STATE_AWAKE = 2
private const val STATE_REM = 5
private const val MARKER_ENTER = 16
private const val MARKER_EXIT = 17

/**
 * Mirrors the official SDK's Sleep.addUp: sessions start at Enter markers and
 * end at Exit markers. If the watch does not send markers, the whole range is
 * treated as one session.
 */
fun aggregateSleep(records: List<SleepRecordEntity>): List<SleepSession> {
    if (records.size < 2) return emptyList()
    val sorted = records.sortedBy { it.timeSeconds }
    val hasMarkers = sorted.any { it.state == MARKER_ENTER || it.state == MARKER_EXIT }

    if (!hasMarkers) {
        return listOfNotNull(
            buildSession(sorted.first().timeSeconds, sorted.last().timeSeconds, sorted),
        )
    }

    val sessions = ArrayList<SleepSession>()
    var start: Long? = null
    var points = ArrayList<SleepRecordEntity>()

    for (record in sorted) {
        when (record.state) {
            MARKER_ENTER -> {
                if (start != null && points.size >= 2) {
                    buildSession(start!!, points.last().timeSeconds, points)?.let(sessions::add)
                }
                start = record.timeSeconds
                points = arrayListOf(record)
            }

            MARKER_EXIT -> {
                if (start != null) {
                    points.add(record)
                    buildSession(start!!, record.timeSeconds, points)?.let(sessions::add)
                    start = null
                    points = ArrayList()
                }
            }

            else -> if (start != null) points.add(record)
        }
    }
    if (start != null && points.size >= 2) {
        buildSession(start!!, points.last().timeSeconds, points)?.let(sessions::add)
    }
    return sessions
}

private fun buildSession(
    startSeconds: Long,
    endSeconds: Long,
    points: List<SleepRecordEntity>,
): SleepSession? {
    if (endSeconds <= startSeconds) return null
    var deep = 0L
    var light = 0L
    var rem = 0L
    var awake = 0L
    val intervals = ArrayList<SleepInterval>()

    for (index in 0 until points.size - 1) {
        val current = points[index]
        val next = points[index + 1]
        val delta = next.timeSeconds - current.timeSeconds
        if (delta <= 0) continue
        val stage = stageFor(current.state)
        intervals.add(SleepInterval(current.timeSeconds, next.timeSeconds, stage))
        when (stage) {
            SleepStage.DEEP -> deep += delta
            SleepStage.LIGHT -> light += delta
            SleepStage.REM -> rem += delta
            SleepStage.AWAKE -> awake += delta
            SleepStage.OTHER -> Unit
        }
    }

    return SleepSession(
        startSeconds = startSeconds,
        endSeconds = endSeconds,
        deepSeconds = deep,
        lightSeconds = light,
        remSeconds = rem,
        awakeSeconds = awake,
        awakeCount = intervals.count { it.stage == SleepStage.AWAKE },
        intervals = intervals,
    )
}

fun stageFor(state: Int): SleepStage = when (state) {
    STATE_DEEP -> SleepStage.DEEP
    STATE_LIGHT -> SleepStage.LIGHT
    STATE_REM -> SleepStage.REM
    STATE_AWAKE -> SleepStage.AWAKE
    else -> SleepStage.OTHER
}
