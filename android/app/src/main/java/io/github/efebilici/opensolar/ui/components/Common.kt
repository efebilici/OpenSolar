package io.github.efebilici.opensolar.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.ui.charts.nearestPointIndex
import io.github.efebilici.opensolar.ui.charts.pointX
import kotlin.math.roundToInt

@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
        )
    }
}

@Composable
fun MetricCard(
    title: String,
    value: String,
    unit: String?,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val shape = MaterialTheme.shapes.medium
    Card(
        modifier = modifier.then(
            if (onClick != null) {
                Modifier
                    .clip(shape)
                    .clickable(onClick = onClick)
            } else {
                Modifier
            },
        ),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f),
                    shape = shape,
                )
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (onClick != null) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                if (!unit.isNullOrBlank()) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = unit,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun StepsHeroCard(
    steps: Int?,
    goal: Int,
    calories: Int?,
    distanceMeters: Int?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val progress = if (steps == null || goal <= 0) 0f else (steps.toFloat() / goal).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 900),
        label = "stepsProgress",
    )
    val accent = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val shape = MaterialTheme.shapes.large

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                },
            )
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = 0.20f),
                        MaterialTheme.colorScheme.surface,
                    ),
                ),
            )
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f),
                shape = shape,
            )
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(148.dp)
                    .padding(4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = 12.dp.toPx()
                    drawArc(
                        color = track,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = accent,
                        startAngle = -90f,
                        sweepAngle = 360f * animatedProgress,
                        useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = steps?.toString() ?: "—",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(20.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.steps),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (steps == null) {
                        "—"
                    } else {
                        stringResource(R.string.steps_progress, steps, goal)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(14.dp))
                HeroStat(
                    label = stringResource(R.string.calories),
                    value = calories?.toString() ?: "—",
                )
                Spacer(Modifier.height(8.dp))
                HeroStat(
                    label = stringResource(R.string.distance),
                    value = distanceMeters?.let { "%.1f km".format(it / 1000f) } ?: "—",
                )
            }
        }
    }
}

@Composable
private fun HeroStat(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceChips(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
            )
        }
    }
}

@Composable
fun MetricChart(
    points: List<Float>,
    labels: List<String>,
    color: Color,
    modifier: Modifier = Modifier,
    bars: Boolean = false,
    tooltipTitle: String? = null,
    valueFormatter: @Composable (Float) -> String = { it.toString() },
) {
    if (points.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(150.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "—",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val min = points.min()
    val max = points.max()
    val range = (max - min).takeIf { it > 0.0001f } ?: 1f
    var selectedIndex by remember(points, labels) { mutableStateOf<Int?>(null) }
    var chartSize by remember { mutableStateOf(IntSize.Zero) }
    var tooltipSize by remember { mutableStateOf(IntSize.Zero) }
    val haptics = LocalHapticFeedback.current
    val onSurface = MaterialTheme.colorScheme.onSurface

    fun select(index: Int) {
        if (selectedIndex != index) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            selectedIndex = index
        }
    }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .onSizeChanged { chartSize = it },
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(points, bars) {
                        detectTapGestures { position ->
                            if (points.isEmpty()) return@detectTapGestures
                            val index = nearestPointIndex(
                                position.x,
                                size.width.toFloat(),
                                points.size,
                                bars,
                            )
                            if (selectedIndex == index) {
                                selectedIndex = null
                            } else {
                                select(index)
                            }
                        }
                    }
                    .pointerInput(points, bars) {
                        detectHorizontalDragGestures(
                            onDragStart = { position ->
                                if (points.isNotEmpty()) {
                                    select(
                                        nearestPointIndex(
                                            position.x,
                                            size.width.toFloat(),
                                            points.size,
                                            bars,
                                        ),
                                    )
                                }
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                if (points.isNotEmpty()) {
                                    select(
                                        nearestPointIndex(
                                            change.position.x,
                                            size.width.toFloat(),
                                            points.size,
                                            bars,
                                        ),
                                    )
                                }
                            },
                        )
                    },
            ) {
                val topPad = 10.dp.toPx()
                val bottomPad = 10.dp.toPx()
                val usable = size.height - topPad - bottomPad
                val count = points.size

                repeat(3) { gridIndex ->
                    val y = topPad + usable * (gridIndex + 1) / 4f
                    drawLine(
                        color = Color.Gray.copy(alpha = 0.18f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                val coordinates = points.mapIndexed { index, value ->
                    val normalized = ((value - min) / range).coerceIn(0f, 1f)
                    Offset(
                        x = pointX(index, count, size.width, bars),
                        y = topPad + usable * (1f - normalized),
                    )
                }

                selectedIndex?.let { selected ->
                    if (selected in coordinates.indices) {
                        val point = coordinates[selected]
                        drawLine(
                            color = color.copy(alpha = 0.35f),
                            start = Offset(point.x, topPad),
                            end = Offset(point.x, size.height - bottomPad),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                }

                if (bars) {
                    val slotWidth = size.width / count
                    val barWidth = slotWidth * 0.55f
                    val radius = androidx.compose.ui.geometry.CornerRadius(
                        x = barWidth / 2f,
                        y = barWidth / 2f,
                    )
                    coordinates.forEachIndexed { index, point ->
                        drawRoundRect(
                            color = if (index == selectedIndex) {
                                color
                            } else {
                                color.copy(alpha = 0.55f)
                            },
                            topLeft = Offset(point.x - barWidth / 2f, point.y),
                            size = androidx.compose.ui.geometry.Size(
                                width = barWidth,
                                height = (size.height - bottomPad) - point.y,
                            ),
                            cornerRadius = radius,
                        )
                    }
                } else if (coordinates.size == 1) {
                    drawCircle(
                        color = color,
                        radius = 5.dp.toPx(),
                        center = coordinates.first(),
                    )
                } else {
                    val line = Path().apply {
                        moveTo(coordinates.first().x, coordinates.first().y)
                        for (index in 1 until coordinates.size) {
                            val previous = coordinates[index - 1]
                            val current = coordinates[index]
                            val midX = (previous.x + current.x) / 2f
                            cubicTo(
                                midX,
                                previous.y,
                                midX,
                                current.y,
                                current.x,
                                current.y,
                            )
                        }
                    }
                    val fill = Path().apply {
                        addPath(line)
                        lineTo(coordinates.last().x, size.height - bottomPad)
                        lineTo(coordinates.first().x, size.height - bottomPad)
                        close()
                    }
                    drawPath(
                        path = fill,
                        brush = Brush.verticalGradient(
                            listOf(
                                color.copy(alpha = 0.30f),
                                color.copy(alpha = 0.02f),
                            ),
                        ),
                    )
                    drawPath(
                        path = line,
                        color = color,
                        style = Stroke(
                            width = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                    if (coordinates.size <= 24) {
                        coordinates.forEach { point ->
                            drawCircle(
                                color = color,
                                radius = 3.dp.toPx(),
                                center = point,
                            )
                        }
                    }
                }

                selectedIndex?.let { selected ->
                    if (selected in coordinates.indices) {
                        val point = coordinates[selected]
                        drawCircle(
                            color = onSurface,
                            radius = 6.dp.toPx(),
                            center = point,
                        )
                        drawCircle(
                            color = color,
                            radius = 4.dp.toPx(),
                            center = point,
                        )
                    }
                }
            }

            val selected = selectedIndex
            if (selected != null && selected in points.indices) {
                PinnedTooltip(
                    title = tooltipTitle,
                    value = valueFormatter(points[selected]),
                    subtitle = labels.getOrNull(selected) ?: labels.lastOrNull().orEmpty(),
                    accent = color,
                    onDismiss = { selectedIndex = null },
                    modifier = Modifier
                        .offset {
                            val chartWidth = chartSize.width.toFloat()
                            val chartHeight = chartSize.height.toFloat()
                            val topPad = 10.dp.toPx()
                            val bottomPad = 10.dp.toPx()
                            val normalized = ((points[selected] - min) / range)
                                .coerceIn(0f, 1f)
                            val pointX = pointX(
                                selected,
                                points.size,
                                chartWidth,
                                bars,
                            )
                            val pointY = topPad +
                                (chartHeight - topPad - bottomPad) * (1f - normalized)
                            val x = (pointX - tooltipSize.width / 2f).coerceIn(
                                0f,
                                (chartWidth - tooltipSize.width).coerceAtLeast(0f),
                            )
                            val above = pointY - tooltipSize.height - 12.dp.toPx()
                            val y = if (above >= 0f) {
                                above
                            } else {
                                (pointY + 12.dp.toPx()).coerceAtMost(
                                    (chartHeight - tooltipSize.height)
                                        .coerceAtLeast(0f),
                                )
                            }
                            IntOffset(x.roundToInt(), y.roundToInt())
                        }
                        .onSizeChanged { tooltipSize = it },
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val shown = when {
                labels.isEmpty() -> emptyList()
                labels.size <= 3 -> labels
                else -> listOf(
                    labels.first(),
                    labels[labels.size / 2],
                    labels.last(),
                )
            }
            shown.forEach { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}