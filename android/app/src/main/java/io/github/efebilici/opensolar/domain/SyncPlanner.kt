package io.github.efebilici.opensolar.domain

import java.time.Instant
import java.time.ZoneId

data class SyncWindow(val startMillis: Long, val endMillis: Long)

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
