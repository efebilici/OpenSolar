package io.github.efebilici.opensolar.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.efebilici.opensolar.R

@Composable
fun formatDuration(minutes: Float): String {
    val total = minutes.toInt().coerceAtLeast(0)
    val hours = total / 60
    val remainder = total % 60
    return if (hours > 0) {
        stringResource(R.string.sleep_duration, hours, remainder)
    } else {
        stringResource(R.string.duration_minutes, remainder)
    }
}
