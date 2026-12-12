package io.github.efebilici.opensolar.ui.charts

import io.github.efebilici.opensolar.domain.SleepInterval
import kotlin.math.roundToInt

fun pointX(index: Int, count: Int, width: Float, bars: Boolean): Float {
    if (count <= 1) return width / 2f
    return if (bars) {
        (index + 0.5f) * width / count
    } else {
        width * index / (count - 1)
    }
}

fun nearestPointIndex(x: Float, width: Float, count: Int, bars: Boolean): Int {
    if (count <= 1 || width <= 0f) return 0
    val fraction = (x / width).coerceIn(0f, 1f)
    return if (bars) {
        (fraction * count).toInt().coerceIn(0, count - 1)
    } else {
        (fraction * (count - 1)).roundToInt().coerceIn(0, count - 1)
    }
}

fun intervalIndexAt(x: Float, width: Float, intervals: List<SleepInterval>): Int? {
    if (intervals.isEmpty() || width <= 0f) return null
    val total = intervals.sumOf { (it.endSeconds - it.startSeconds).coerceAtLeast(0) }
    if (total <= 0) return intervals.lastIndex
    val target = (x / width).coerceIn(0f, 1f) * total
    var accumulated = 0L
    intervals.forEachIndexed { index, interval ->
        accumulated += (interval.endSeconds - interval.startSeconds).coerceAtLeast(0)
        if (target <= accumulated) return index
    }
    return intervals.lastIndex
}

fun intervalCenterFraction(intervals: List<SleepInterval>, index: Int): Float {
    if (index !in intervals.indices) return 0f
    val total = intervals.sumOf { (it.endSeconds - it.startSeconds).coerceAtLeast(0) }
    if (total <= 0) return 0f
    var accumulated = 0L
    for (i in 0 until index) {
        accumulated += (intervals[i].endSeconds - intervals[i].startSeconds).coerceAtLeast(0)
    }
    val current = (intervals[index].endSeconds - intervals[index].startSeconds).coerceAtLeast(0)
    return ((accumulated + current / 2f) / total.toFloat()).coerceIn(0f, 1f)
}
