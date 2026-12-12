package io.github.efebilici.opensolar.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efebilici.opensolar.MainViewModel
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.domain.SleepSession
import io.github.efebilici.opensolar.domain.SleepStage
import io.github.efebilici.opensolar.ui.components.formatDuration
import io.github.efebilici.opensolar.ui.charts.intervalIndexAt
import io.github.efebilici.opensolar.ui.components.DetailHeader
import io.github.efebilici.opensolar.ui.components.PinnedTooltip
import io.github.efebilici.opensolar.ui.components.SectionTitle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DeepColor = Color(0xFF6C7CFF)
private val LightColor = Color(0xFF2EC4B6)
private val RemColor = Color(0xFF8B7CF6)
private val AwakeColor = Color(0xFFFFC24B)
private val OtherColor = Color(0xFF64748B)

@Composable
fun SleepScreen(vm: MainViewModel, onBack: () -> Unit) {
    val sessions by vm.sleepSessions.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val zone = remember { ZoneId.systemDefault() }
    val ordered = remember(sessions) { sessions.sortedByDescending { it.endSeconds } }
    val latest = ordered.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 12.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            DetailHeader(title = stringResource(R.string.sleep), onBack = onBack)
        }
        if (latest == null) {
            item {
                EmptySleepCard(modifier = Modifier.padding(horizontal = 8.dp))
            }
        } else {
            item {
                LatestSleepCard(
                    session = latest,
                    locale = locale,
                    zone = zone,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            val earlier = ordered.drop(1)
            if (earlier.isNotEmpty()) {
                item {
                    SectionTitle(
                        text = stringResource(R.string.recent_nights),
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                items(earlier, key = { it.startSeconds }) { session ->
                    SleepSessionCard(
                        session = session,
                        locale = locale,
                        zone = zone,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LatestSleepCard(
    session: SleepSession,
    locale: Locale,
    zone: ZoneId,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = stringResource(R.string.last_night),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = sessionRange(session, zone, locale),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = formatDuration(session.asleepSeconds / 60f),
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            val inBedText = stringResource(R.string.time_in_bed) + " " +
                formatDuration(session.inBedSeconds / 60f)
            Text(
                text = stringResource(
                    R.string.sleep_summary,
                    stringResource(R.string.asleep),
                    inBedText,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(18.dp))
            StageTimeline(
                session = session,
                height = 28.dp,
                zone = zone,
                locale = locale,
                interactive = true,
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = sessionTime(session.startSeconds, zone, locale),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = sessionTime(session.endSeconds, zone, locale),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.sleep_stages),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            StageRow(R.string.deep_sleep, session.deepSeconds, DeepColor)
            StageRow(R.string.light_sleep, session.lightSeconds, LightColor)
            StageRow(R.string.rem_sleep, session.remSeconds, RemColor)
            StageRow(R.string.awake, session.awakeSeconds, AwakeColor)
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.awake_count, session.awakeCount),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SleepSessionCard(
    session: SleepSession,
    locale: Locale,
    zone: ZoneId,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sessionDate(session.endSeconds, zone, locale),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = sessionRange(session, zone, locale),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = formatDuration(session.asleepSeconds / 60f),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(10.dp))
            StageTimeline(
                session = session,
                height = 12.dp,
                zone = zone,
                locale = locale,
            )
        }
    }
}

@Composable
private fun StageTimeline(
    session: SleepSession,
    height: Dp,
    zone: ZoneId,
    locale: Locale,
    modifier: Modifier = Modifier,
    interactive: Boolean = false,
) {
    if (!interactive) {
        StageBar(session = session, height = height, modifier = modifier)
        return
    }

    var selectedIndex by remember(session) { mutableStateOf<Int?>(null) }
    val haptics = LocalHapticFeedback.current
    val outline = MaterialTheme.colorScheme.onSurface
    val intervals = session.intervals

    fun select(index: Int) {
        if (selectedIndex != index) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            selectedIndex = index
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(height / 2))
                .pointerInput(intervals) {
                    detectTapGestures { position ->
                        val index = intervalIndexAt(
                            position.x,
                            size.width.toFloat(),
                            intervals,
                        ) ?: return@detectTapGestures
                        if (selectedIndex == index) {
                            selectedIndex = null
                        } else {
                            select(index)
                        }
                    }
                }
                .pointerInput(intervals) {
                    detectHorizontalDragGestures(
                        onDragStart = { position ->
                            intervalIndexAt(
                                position.x,
                                size.width.toFloat(),
                                intervals,
                            )?.let(::select)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            intervalIndexAt(
                                change.position.x,
                                size.width.toFloat(),
                                intervals,
                            )?.let(::select)
                        },
                    )
                },
        ) {
            drawStageBar(
                session = session,
                selectedIndex = selectedIndex,
                outline = outline,
            )
        }

        val selected = selectedIndex
        val interval = selected?.let { intervals.getOrNull(it) }
        if (interval != null) {
            Spacer(Modifier.height(8.dp))
            PinnedTooltip(
                title = stageLabel(interval.stage),
                value = formatDuration(
                    (interval.endSeconds - interval.startSeconds) / 60f,
                ),
                subtitle = stringResource(
                    R.string.dash_range,
                    sessionTime(interval.startSeconds, zone, locale),
                    sessionTime(interval.endSeconds, zone, locale),
                ),
                accent = stageColor(interval.stage),
                onDismiss = { selectedIndex = null },
            )
        }
    }
}

@Composable
private fun StageBar(
    session: SleepSession,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val outline = MaterialTheme.colorScheme.onSurface
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(height / 2)),
    ) {
        drawStageBar(session = session, selectedIndex = null, outline = outline)
    }
}

private fun DrawScope.drawStageBar(
    session: SleepSession,
    selectedIndex: Int?,
    outline: Color,
) {
    drawRect(OtherColor.copy(alpha = 0.25f))
    val total = (session.endSeconds - session.startSeconds).coerceAtLeast(1)
    var x = 0f
    session.intervals.forEachIndexed { index, interval ->
        val width = (interval.endSeconds - interval.startSeconds).toFloat() / total * size.width
        if (width <= 0f) return@forEachIndexed
        drawRect(
            color = stageColor(interval.stage),
            topLeft = Offset(x, 0f),
            size = Size(width, size.height),
        )
        if (index == selectedIndex) {
            drawRect(
                color = outline.copy(alpha = 0.85f),
                topLeft = Offset(x, 0f),
                size = Size(width, size.height),
                style = Stroke(width = 2.dp.toPx()),
            )
        }
        x += width
    }
}

@Composable
private fun stageLabel(stage: SleepStage): String = when (stage) {
    SleepStage.DEEP -> stringResource(R.string.deep_sleep)
    SleepStage.LIGHT -> stringResource(R.string.light_sleep)
    SleepStage.REM -> stringResource(R.string.rem_sleep)
    SleepStage.AWAKE -> stringResource(R.string.awake)
    SleepStage.OTHER -> stringResource(R.string.unknown)
}

@Composable
private fun StageRow(labelRes: Int, seconds: Long, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = formatDuration(seconds / 60f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptySleepCard(modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.Bedtime,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.sleep_empty_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.sleep_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun stageColor(stage: SleepStage): Color = when (stage) {
    SleepStage.DEEP -> DeepColor
    SleepStage.LIGHT -> LightColor
    SleepStage.REM -> RemColor
    SleepStage.AWAKE -> AwakeColor
    SleepStage.OTHER -> OtherColor
}

private fun sessionTime(seconds: Long, zone: ZoneId, locale: Locale): String =
    Instant.ofEpochSecond(seconds)
        .atZone(zone)
        .format(DateTimeFormatter.ofPattern("HH:mm", locale))

private fun sessionDate(seconds: Long, zone: ZoneId, locale: Locale): String =
    Instant.ofEpochSecond(seconds)
        .atZone(zone)
        .format(DateTimeFormatter.ofPattern("EEE, d MMM", locale))

@Composable
private fun sessionRange(session: SleepSession, zone: ZoneId, locale: Locale): String {
    val start = Instant.ofEpochSecond(session.startSeconds).atZone(zone)
    val end = Instant.ofEpochSecond(session.endSeconds).atZone(zone)
    val pattern = DateTimeFormatter.ofPattern("d MMM HH:mm", locale)
    return stringResource(R.string.dash_range, start.format(pattern), end.format(pattern))
}