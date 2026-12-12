package com.cse317.haylou.model

data class WatchMetrics(
    val batteryPercent: Int? = null,
    val steps: Int? = null,
    val calories: Int? = null,
    val distanceMeters: Int? = null,
    val activeMinutes: Int? = null,
    val heartRate: Int? = null,
    val heartRateMin: Int? = null,
    val heartRateMax: Int? = null,
    val lastUpdatedMillis: Long = 0L,
)
