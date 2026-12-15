package io.github.efebilici.opensolar.domain

import java.time.Instant
import java.time.ZoneId

data class SyncWindow(val startMillis: Long, val endMillis: Long)

private const val DAY_MILLIS = 24L * 60 * 60 * 1000

/**
 * Plans the range used for recorded workout sessions, split into contiguous
 * [chunkDays] chunks so long imports stay small on the watch.
 *
 * - First sync: [initialDays] days (vendor-safe).
 * - Forced full import: [maxDays] days.
 * - Incremental: from the previous cursor minus [overlapMillis], capped at
 *   [maxDays], so sessions that started near the cursor are not missed.
 */
fun planWorkoutWindows(
    lastSyncedAt: Long?,
    nowMillis: Long,
    forceFull: Boolean = false,
    initialDays: Int = 7,
    maxDays: Int = 30,
    chunkDays: Int = 7,
    overlapMillis: Long = DAY_MILLIS,
): List<SyncWindow> {
    if (nowMillis <= 0L || initialDays <= 0 || maxDays <= 0 || chunkDays <= 0) return emptyList()
    val earliest = nowMillis - maxDays * DAY_MILLIS
    val initialStart = nowMillis - initialDays * DAY_MILLIS
    val start = when {
        forceFull -> earliest
        lastSyncedAt == null || lastSyncedAt > nowMillis -> initialStart
        else -> maxOf(lastSyncedAt - overlapMillis, earliest)
    }.coerceAtLeast(earliest)
    if (start >= nowMillis) return emptyList()
    val chunkMillis = chunkDays * DAY_MILLIS
    val windows = ArrayList<SyncWindow>()
    var cursor = start
    while (cursor < nowMillis) {
        val end = minOf(cursor + chunkMillis, nowMillis)
        windows.add(SyncWindow(cursor, end))
        cursor = end
    }
    return windows
}

/**
 * Plans date-aligned sync windows.
 *
 * - No cursor (or [forceFull]) imports [initialDays] calendar days, including today.
 * - Otherwise it starts at the cursor's calendar day, so the current day is
 *   always re-fetched (the watch updates today's buckets as the day goes on).
 * - The range is capped at [initialDays] days and never starts before today's
 *   window boundary.
 */
fun planSyncWindows(
    lastSyncedAt: Long?,
    nowMillis: Long,
    zone: ZoneId,
    forceFull: Boolean = false,
    initialDays: Int = 30,
): List<SyncWindow> {
    if (initialDays <= 0) return emptyList()
    val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
    val today = now.toLocalDate()
    val earliest = today.minusDays((initialDays - 1).toLong())

    val startDate = when {
        forceFull || lastSyncedAt == null -> earliest
        else -> {
            val lastDate = Instant.ofEpochMilli(lastSyncedAt).atZone(zone).toLocalDate()
            when {
                lastDate.isBefore(earliest) -> earliest
                lastDate.isAfter(today) -> today
                else -> lastDate
            }
        }
    }

    val windows = ArrayList<SyncWindow>()
    var date = startDate
    while (!date.isAfter(today)) {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val next = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = minOf(next, nowMillis)
        if (start < end) windows.add(SyncWindow(start, end))
        date = date.plusDays(1)
    }
    return windows
}
