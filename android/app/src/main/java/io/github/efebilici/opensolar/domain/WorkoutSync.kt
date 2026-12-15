package io.github.efebilici.opensolar.domain

import io.github.efebilici.opensolar.ble.WorkoutProtocol

data class WorkoutSessionPoints(
    val session: WorkoutProtocol.WorkoutRecord,
    val points: List<WorkoutProtocol.WorkoutPointRecord>,
)

/**
 * Merges split HR/pace points by timestamp, drops points with no usable
 * sample, and attaches each point to every session whose time window contains
 * it. Points outside every session (orphans from older workouts) are ignored.
 */
fun attachWorkoutPoints(
    sessions: List<WorkoutProtocol.WorkoutRecord>,
    rawPoints: List<WorkoutProtocol.WorkoutPointRecord>,
): List<WorkoutSessionPoints> {
    val orderedSessions = sessions
        .distinctBy { it.startTimeMillis }
        .sortedBy { it.startTimeMillis }
    val pointsBySession = orderedSessions.associate { session ->
        session.startTimeMillis to ArrayList<WorkoutProtocol.WorkoutPointRecord>()
    }
    val merged = WorkoutProtocol.mergePointsByTime(rawPoints)
        .filter { it.hasUsableSample() }
        .sortedBy { it.timeMillis }
    for (point in merged) {
        for (session in orderedSessions) {
            if (point.timeMillis in session.startTimeMillis..session.effectiveEndTimeMillis()) {
                pointsBySession.getValue(session.startTimeMillis).add(point)
            }
        }
    }
    return orderedSessions.map { session ->
        WorkoutSessionPoints(session, pointsBySession.getValue(session.startTimeMillis))
    }
}

/** The watch's 255 BPM / negative values are sentinels or no-sample markers. */
internal fun WorkoutProtocol.WorkoutPointRecord.hasUsableSample(): Boolean =
    bpm in 1..254 ||
        pace > 0 ||
        speed > 0 ||
        steps > 0 ||
        calories > 0 ||
        distance > 0 ||
        duration > 0 ||
        actionPosture > 0 ||
        currentSwolf > 0 ||
        actionCount > 0 ||
        currentDuration > 0 ||
        avgActionRate > 0 ||
        maxActionRate > 0 ||
        currentAvgPace > 0 ||
        consecutiveActionCount > 0

internal fun WorkoutProtocol.WorkoutRecord.effectiveEndTimeMillis(): Long = when {
    endTimeMillis > startTimeMillis -> endTimeMillis
    durationSeconds > 0 -> startTimeMillis + durationSeconds * 1000L
    else -> startTimeMillis
}
